package ec.gob.cnel.medidores.domain

import ec.gob.cnel.medidores.data.MedidorEntity
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPInputStream

/** Implementación Android de recibeDatos documentada por el visor ISU. */
object IsuUploadClient {
    private const val HOST = "191.100.20.150"
    private const val PORT = 11243
    private const val CONTRACTOR = "ES1"
    private const val ENDPOINT = "/TransmisionLecturasCentrosur/ServicioWS"

    data class UploadResult(val response: String)

    fun uploadReading(meter: MedidorEntity, rawReading: String, readerCode: String): UploadResult {
        require(meter.origen == "ISU") { "El envío directo requiere un medidor descargado desde ISU." }
        require(readerCode.isNotBlank()) { "No está configurado el código del lector ISU." }
        require(meter.isuEmpresa.isNotBlank() && meter.isuIdDocumento.isNotBlank() &&
            meter.isuCifra.isNotBlank() && meter.isuRuta.isNotBlank()
        ) { "Faltan datos originales @MED para ${meter.numeroSerie}; vuelve a descargar la asignación ISU." }

        val reading = normalizeNumber(rawReading)
        require(reading.isNotBlank()) { "La lectura de ${meter.numeroSerie} está vacía." }
        val previous = meter.isuLecturaAnterior.toDecimalOrZero()
        val maximum = meter.isuLecturaMaxima.toDecimalOrNull()
        val value = reading.toBigDecimal()
        val consumption = value.subtract(previous).stripTrailingZeros().toPlainString()

        val (f4, f5) = when {
            value < previous -> "1" to "2"
            maximum != null && value > maximum -> "2" to "2"
            value.compareTo(previous) == 0 || (maximum != null && value.compareTo(maximum) == 0) -> "3" to "1"
            else -> "0" to "1"
        }

        val now = Date()
        val fecha = SimpleDateFormat("dd/MM/yyyy", Locale.US).format(now)
        val horaPc = SimpleDateFormat("HH:mm", Locale.US).format(now)
        val horaPd = SimpleDateFormat("HH:mm:ss", Locale.US).format(now)
        val anio = SimpleDateFormat("yyyy", Locale.US).format(now)
        val mes = SimpleDateFormat("MM", Locale.US).format(now)
        val lat = meter.latitud?.toString() ?: "0.0"
        val lon = meter.longitud?.toString() ?: "0.0"
        val foto = "${meter.cuenta}_${meter.numeroSerie}_${meter.isuCifra}.jpg"

        val pd = listOf(
            meter.isuEmpresa, meter.isuDia, meter.isuRuta, meter.isuIdDocumento,
            meter.isuCifra, meter.numeroSerie, reading, consumption, fecha, horaPd,
            "0", "", "", f4, f5, lat, lon, anio, mes, "M", foto, lat, lon,
        ).joinToString("|")
        val cadena = "@PC|1|$fecha|$horaPc|${readerCode.trim()}|1|$CONTRACTOR|@PD|$pd|NO|"
        val escaped = cadena.replace("&", "&amp;").replace("@", "&#64;")
        val soap = """<v:Envelope xmlns:i="http://www.w3.org/2001/XMLSchema-instance" xmlns:d="http://www.w3.org/2001/XMLSchema" xmlns:c="http://schemas.xmlsoap.org/soap/encoding/" xmlns:v="http://schemas.xmlsoap.org/soap/envelope/"><v:Header /><v:Body><n0:recibeDatos id="o0" c:root="1" xmlns:n0="http://webservice/"><cadena i:type="d:string">$escaped</cadena></n0:recibeDatos></v:Body></v:Envelope>"""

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
            val stream = if (connection.contentEncoding.equals("gzip", true) && rawStream != null) GZIPInputStream(rawStream) else rawStream
            val xml = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IllegalStateException("ISU respondió HTTP $status: ${xml.take(250)}")
            val response = Regex("<return>(.*?)</return>", RegexOption.DOT_MATCHES_ALL)
                .find(xml)?.groupValues?.get(1)
                ?.replace("&amp;", "&")?.replace("&#64;", "@")
                ?.replace("&lt;", "<")?.replace("&gt;", ">")
                ?: throw IllegalStateException("ISU no devolvió el bloque <return>.")
            return when {
                response.contains("@EG", ignoreCase = true) -> throw IllegalStateException("ISU rechazó la lectura: $response")
                response.contains("@NT", ignoreCase = true) -> UploadResult(response)
                else -> throw IllegalStateException("Respuesta ISU no reconocida: $response")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun normalizeNumber(raw: String): String {
        // El lector IEC puede devolver el valor OBIS acompañado por la unidad,
        // por ejemplo "005527.13*kWh" o "002531.22+kVWh".
        // ISU recibe únicamente el componente numérico.
        val match = Regex(
            """^\\s*([+-]?\\d+(?:[.,]\\d+)?)\\s*(?:[+*]?\\s*k?V?Wh)?\\s*$""",
            RegexOption.IGNORE_CASE,
        ).matchEntire(raw)
            ?: throw IllegalArgumentException("La lectura '$raw' no tiene un formato numérico reconocido.")
        val parsed = match.groupValues[1].replace(",", ".").toBigDecimalOrNull()
            ?: throw IllegalArgumentException("La lectura '$raw' no es numérica.")
        // ISU debe recibir la lectura entera: descartar decimales sin redondear.
        return parsed.toBigInteger().toString()
    }

    private fun String.toDecimalOrNull(): BigDecimal? =
        trim().replace(",", ".").takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()

    private fun String.toDecimalOrZero(): BigDecimal = toDecimalOrNull() ?: BigDecimal.ZERO
}
