package ec.gob.cnel.medidores.domain

import ec.gob.cnel.medidores.data.MedidorEntity
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/** Cliente de descarga de solo lectura ISU. La conexión CNEL permanece oculta en la interfaz. */
object IsuClient {
    private const val HOST = "191.100.20.150"
    private const val PORT = 11243
    private const val COMPANY = "ES1"
    private const val ENDPOINT = "/TransmisionLecturasCentrosur/ServicioWS"

    fun download(readerCode: String): List<MedidorEntity> {
        val reader = readerCode.trim()
        require(reader.isNotBlank()) { "Ingresa el código del lector." }
        require(reader.length <= 30 && reader.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
            "El código del lector no tiene un formato válido."
        }
        val trama = "@AN@LEF|$reader|$COMPANY|@NOT|$reader|$COMPANY|1.41"
        val escaped = trama.replace("&", "&amp;").replace("@", "&#64;")
        val soap = """<v:Envelope xmlns:i="http://www.w3.org/2001/XMLSchema-instance" xmlns:d="http://www.w3.org/2001/XMLSchema" xmlns:c="http://schemas.xmlsoap.org/soap/encoding/" xmlns:v="http://schemas.xmlsoap.org/soap/envelope/"><v:Header /><v:Body><n0:envioDatos id="o0" c:root="1" xmlns:n0="http://webservice/"><trama i:type="d:string">$escaped</trama></n0:envioDatos></v:Body></v:Envelope>"""
        val connection = URL("http://$HOST:$PORT$ENDPOINT").openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 45000
        connection.readTimeout = 45000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "kSOAP/2.0")
        connection.setRequestProperty("SOAPAction", "")
        connection.setRequestProperty("Content-Type", "text/xml")
        connection.setRequestProperty("Connection", "close")
        connection.setRequestProperty("Accept-Encoding", "gzip")
        connection.doOutput = true
        try {
            connection.outputStream.use { it.write(soap.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val rawStream = if (status in 200..299) connection.inputStream else connection.errorStream
            // HttpURLConnection no descomprime gzip automáticamente como requests en el visor de PC.
            val stream = if (connection.contentEncoding.equals("gzip", ignoreCase = true) && rawStream != null) {
                GZIPInputStream(rawStream)
            } else {
                rawStream
            }
            val xml = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IllegalStateException("ISU respondió HTTP $status: " + xml.take(250))
            val rawReturn = Regex("<return>(.*?)</return>", RegexOption.DOT_MATCHES_ALL)
                .find(xml)?.groupValues?.get(1)
                ?: throw IllegalStateException("ISU no devolvió el bloque <return>.")
            val data = rawReturn.replace("&amp;", "&").replace("&#64;", "@")
                .replace("&lt;", "<").replace("&gt;", ">")
            val fields = listOf(
                "empresa","dia","ruta","tipoCliente","secuencia","direccion","poblacion","referencia",
                "material","marca","nombre","cuenta","identificador","cifra","enteros","decimales",
                "idDocumento","lecturaMaxima","lecturaAnterior","anio","mes","longitud","latitud",
                "flag1","tarifa","flagNovedad","flag2"
            )
            val medBlock = Regex("@MED@(.*?)@FINMED@", RegexOption.DOT_MATCHES_ALL)
                .find(data)?.groupValues?.get(1)
                ?: throw IllegalStateException("ISU respondió, pero no incluyó el bloque de medidores.")
            val result = medBlock.split("@|")
                .map { it.trim('|', ' ', '\n', '\r') }
                .filter { it.isNotBlank() }
                .mapNotNull { row ->
                    val values = row.split("|")
                    fun value(name: String): String {
                        val index = fields.indexOf(name)
                        return if (index >= 0) values.getOrNull(index).orEmpty().trim() else ""
                    }
                    val serial = value("referencia")
                    if (serial.isBlank()) return@mapNotNull null
                    val mru = value("empresa") + value("dia") + value("tipoCliente") + value("ruta")
                    val lat = value("latitud").replace(',', '.').toDoubleOrNull()
                    val lon = value("longitud").replace(',', '.').toDoubleOrNull()
                    MedidorEntity(
                        numeroSerie = serial,
                        marcaReferencia = value("marca").ifBlank { "SIN DATO" },
                        cuenta = value("cuenta"),
                        nombreCliente = value("nombre"),
                        direccionServicio = value("direccion"),
                        mru = mru,
                        porcion = value("ruta"),
                        origen = "ISU",
                        latitud = lat,
                        longitud = lon,
                        estadoLectura = "PENDIENTE",
                        isuEmpresa = value("empresa"),
                        isuDia = value("dia"),
                        isuRuta = value("ruta"),
                        isuTipoCliente = value("tipoCliente"),
                        isuIdDocumento = value("idDocumento"),
                        isuCifra = value("cifra"),
                        isuLecturaMaxima = value("lecturaMaxima"),
                        isuLecturaAnterior = value("lecturaAnterior"),
                    )
                }.distinctBy { it.numeroSerie }
            if (result.isEmpty()) throw IllegalStateException("El código $reader no tiene medidores asignados en ISU.")
            return result
        } finally {
            connection.disconnect()
        }
    }
}
