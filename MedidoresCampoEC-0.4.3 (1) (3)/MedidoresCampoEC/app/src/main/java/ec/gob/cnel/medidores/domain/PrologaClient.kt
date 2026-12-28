package ec.gob.cnel.medidores.domain

import ec.gob.cnel.medidores.data.MedidorEntity
import org.json.JSONArray
import org.json.JSONObject
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.net.URL
import java.net.URLEncoder
import java.util.Base64

/** Cliente independiente de SAP OData Prologa. No comparte protocolo ni estado con ISU. */
object PrologaClient {
    private const val BASE_URL = "https://201.219.23.39:8200/sap/opu/odata/sap/ZMOB_GW_SRV"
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
                        cuenta = "",
                        instalacion = order.optString("Installation").trim(),
                        marcaProloga = item.optString("Brand").ifBlank { item.optString("Model") },
                        estadoCruce = "PENDIENTE",
                        prologaFecha = tour.optString("TourDate").trim(),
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
            // Compatibilidad con el visor original: se omite la validación TLS solo para esta conexión Prologa.
            // No modificar ni reutilizar esta configuración en ISU ni en otros clientes.
            val trustAllForProloga = arrayOf<TrustManager>(object : X509TrustManager {
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            })
            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(null, trustAllForProloga, SecureRandom())
            sslSocketFactory = sslContext.socketFactory
            hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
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
