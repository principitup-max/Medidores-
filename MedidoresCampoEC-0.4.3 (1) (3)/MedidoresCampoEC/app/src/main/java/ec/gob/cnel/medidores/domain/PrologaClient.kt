package ec.gob.cnel.medidores.domain

import ec.gob.cnel.medidores.data.MedidorEntity
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import javax.net.ssl.HttpsURLConnection
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.net.URL
import java.net.URLEncoder
import java.util.Base64

/** Cliente independiente de SAP OData Prologa. No comparte protocolo ni estado con ISU. */
object PrologaClient {
    private const val BASE_URL = "https://201.219.23.39:8200/sap/opu/odata/sap/ZMOB_GW_SRV"
    private const val SAP_IP_HOST = "201.219.23.39"
    // Huella SHA-1 del certificado observado en el servidor Prologa; la cadena sigue validándose con el trust manager del sistema.
    private const val PROLOGA_CERT_SHA1 = "DyexQChiFVwduN5bg6BHFSVdLbo="
    private const val SAP_CLIENT = "310"
    private const val TIMEOUT_MS = 120_000

    fun download(readerCode: String, cedula: String, password: String): List<MedidorEntity> {
        require(readerCode.isNotBlank()) { "Ingresa el código del lector Prologa." }
        require(cedula.isNotBlank() && password.isNotBlank()) { "El usuario no tiene cédula o contraseña Prologa." }
        val login = authenticate(cedula, password)
        val readerId = login.optString("MeterReaderID")
        require(readerId.isNotBlank()) { "Prologa no devolvió el identificador interno del lector." }
        val tours = feedRows(get("MeterReaders('${odataKey(readerId)}')/ActiveTours", cedula, password))
        if (tours.length() == 0) throw IllegalStateException("El lector $readerCode no tiene rutas activas asignadas en Prologa.")
        val meters = linkedMapOf<String, MedidorEntity>()
        for (i in 0 until tours.length()) {
            val tour = tours.optJSONObject(i) ?: continue
            val tourId = tour.optString("TourID").ifBlank { tour.optString("ID") }
            if (tourId.isBlank()) continue
            val orders = feedRows(get(
                "Tours('${odataKey(tourId)}')/Orders", cedula, password,
                mapOf("\$expand" to "Items,Invoices,Address,Notes"),
            ))
            val mru = tour.optString("MRUnit").ifBlank { tour.optString("ID") }
            for (j in 0 until orders.length()) {
                val order = orders.optJSONObject(j) ?: continue
                val address = order.optJSONObject("Address") ?: JSONObject()
                val customerName = listOf(address.optString("NameFirst").trim(), address.optString("NameLast").trim())
                    .filter { it.isNotBlank() }.joinToString(" ")
                val street = listOf(
                    address.optString("Street"), address.optString("HouseNum"),
                    address.optString("StreetSuppl1"), address.optString("StreetSuppl3"),
                    address.optString("CityPart"), address.optString("City"),
                ).filter { it.isNotBlank() }.joinToString(" ")
                val lat = address.optDouble("Latitude").takeIf { address.has("Latitude") && it != 0.0 }
                    ?: order.optDouble("Latitude").takeIf { order.has("Latitude") && it != 0.0 }
                val lon = address.optDouble("Longitude").takeIf { address.has("Longitude") && it != 0.0 }
                    ?: order.optDouble("Longitude").takeIf { order.has("Longitude") && it != 0.0 }
                val items = navRows(order, "Items")
                for (k in 0 until items.length()) {
                    val item = items.optJSONObject(k) ?: continue
                    val rawSerial = item.optString("SerialNumber").trim()
                    val serial = rawSerial.trimStart('0').ifBlank { if (rawSerial.isNotBlank()) "0" else "" }
                    if (serial.isBlank()) continue
                    val isRead = item.optInt("IsRead", 0) == 1 || item.optString("IsRead").equals("true", true)
                    val reading = item.opt("ReadingValue")?.toString()?.takeIf { it != "null" && it != "-1" }.orEmpty()
                    meters[serial] = MedidorEntity(
                        numeroSerie = serial,
                        marcaReferencia = item.optString("Brand").ifBlank { item.optString("Model").ifBlank { "AUTO" } },
                        cuenta = order.optString("Installation"),
                        nombreCliente = customerName,
                        direccionServicio = street,
                        mru = mru,
                        porcion = "",
                        origen = "PROLOGA",
                        latitud = lat,
                        longitud = lon,
                        estadoLectura = if (isRead) "LEIDO" else "PENDIENTE",
                        ultimoValorPrincipal = if (isRead && reading.isNotBlank()) "1.8.0=$reading" else "",
                        ultimaLecturaMs = System.currentTimeMillis(),
                    )
                }
            }
        }
        if (meters.isEmpty()) throw IllegalStateException("Prologa respondió, pero las rutas no contienen medidores con número de serie.")
        return meters.values.toList()
    }

    private fun authenticate(cedula: String, password: String): JSONObject {
        val candidates = listOf("Login", "MeterReaders/Login", "MeterReaders('${odataKey(cedula)}')/Login")
        var lastError = "No se pudo autenticar en Prologa."
        for (path in candidates) {
            try {
                val payload = request(path, cedula, password)
                var data = payload.optJSONObject("d") ?: payload
                if (!data.has("MeterReaderID")) data = data.optJSONObject("Login") ?: data
                if (data.optString("MeterReaderID").isNotBlank()) return data
                lastError = "Prologa respondió al inicio de sesión sin identificar al lector."
            } catch (error: Exception) {
                if (error.message.orEmpty().contains("HTTP 401")) throw IllegalStateException("Cédula o contraseña Prologa incorrecta.")
                lastError = error.message ?: lastError
            }
        }
        throw IllegalStateException(lastError)
    }

    private fun get(path: String, cedula: String, password: String, extra: Map<String, String> = emptyMap()) =
        request(path, cedula, password, extra)

    private fun request(path: String, cedula: String, password: String, extra: Map<String, String> = emptyMap()): JSONObject {
        val query = linkedMapOf("sap-client" to SAP_CLIENT, "\$format" to "json").apply { putAll(extra) }
            .entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
        val connection = (URL("$BASE_URL/$path?$query").openConnection() as HttpsURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Basic " + Base64.getEncoder().encodeToString("$cedula:$password".toByteArray(Charsets.UTF_8)))
            setRequestProperty("Connection", "close")
            // El servidor atiende por IP, pero presenta un certificado emitido para *.redenergia.gob.ec.
            // Solo se permite esa discrepancia concreta y únicamente con la huella del certificado esperado.
            hostnameVerifier = javax.net.ssl.HostnameVerifier { hostname, session ->
                if (hostname != SAP_IP_HOST) {
                    false
                } else {
                    runCatching {
                        val certificate = session.peerCertificates.firstOrNull() as? X509Certificate
                            ?: return@HostnameVerifier false
                        val fingerprint = Base64.getEncoder().encodeToString(
                            MessageDigest.getInstance("SHA-1").digest(certificate.encoded)
                        )
                        val expectedDnsName = certificate.subjectAlternativeNames?.any { san ->
                            san.size >= 2 && san[0] == 2 &&
                                (san[1] == "*.redenergia.gob.ec" || san[1] == "redenergia.gob.ec")
                        } == true
                        fingerprint == PROLOGA_CERT_SHA1 && expectedDnsName
                    }.getOrDefault(false)
                }
            }
        }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                if (status == 401) throw IllegalStateException("Prologa respondió HTTP 401 (credenciales no válidas).")
                throw IllegalStateException("Prologa respondió HTTP $status.")
            }
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun feedRows(payload: JSONObject): JSONArray {
        val data = payload.optJSONObject("d") ?: payload
        return data.optJSONArray("results") ?: JSONArray()
    }

    private fun navRows(parent: JSONObject, name: String): JSONArray {
        val value = parent.optJSONObject(name) ?: return parent.optJSONArray(name) ?: JSONArray()
        return value.optJSONArray("results") ?: JSONArray()
    }

    private fun odataKey(value: String) = value.replace("'", "''")
    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
}
