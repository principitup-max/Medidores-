package ec.gob.cnel.medidores.prologa

import android.util.Base64
import org.json.JSONObject
import org.json.JSONArray
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.security.SecureRandom
import java.security.cert.X509Certificate

data class MeterRow(
    val source: String, val mru: String, val account: String, val serial: String,
    val brand: String, val model: String, val customer: String, val address: String,
    val latitude: String, val longitude: String, val previous: String, val maximum: String,
    val status: String, val rawId: String = ""
)

data class RouteSummary(val source: String, val mru: String, val total: Int, val pending: Int, val read: Int)

object IntegrationClients {
    private fun request(url: String, method: String = "GET", body: String? = null,
                        headers: Map<String, String> = emptyMap(), timeout: Int = 45000, allowLegacyPrologaCertificate: Boolean = false): String {
        val c = URL(url).openConnection() as HttpURLConnection
        // El visor oficial trae DISABLE_SERVERCERTIFICATE_CHECK=true en config.ini.
        // Aplicamos esa misma compatibilidad únicamente a las conexiones Prologa,
        // sin modificar la validación TLS de ISU ni del resto de la aplicación.
        if (c is HttpsURLConnection && url.contains("/sap/opu/odata/sap/ZMOB_GW_SRV", ignoreCase = true)) {
            val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
            })
            val ssl = SSLContext.getInstance("TLS")
            ssl.init(null, trustAll, SecureRandom())
            c.sslSocketFactory = ssl.socketFactory
            c.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
        }
        c.requestMethod = method
        c.connectTimeout = timeout
        c.readTimeout = timeout
        c.instanceFollowRedirects = true
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null) {
            c.doOutput = true
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        c.disconnect()
        if (code !in 200..299) throw IllegalStateException("HTTP $code: " + text.take(350))
        return text
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun downloadIsu(host: String, port: String, reader: String, company: String): Pair<List<RouteSummary>, List<MeterRow>> {
        require(host.isNotBlank() && port.toIntOrNull() != null && reader.isNotBlank()) {
            "Completa IP/servidor, puerto y código de lector ISU."
        }
        val trama = "@AN@LEF|$reader|$company|@NOT|$reader|$company|1.41"
        val escaped = trama.replace("&", "&amp;").replace("@", "&#64;")
        val soap = """<v:Envelope xmlns:i="http://www.w3.org/2001/XMLSchema-instance" xmlns:d="http://www.w3.org/2001/XMLSchema" xmlns:c="http://schemas.xmlsoap.org/soap/encoding/" xmlns:v="http://schemas.xmlsoap.org/soap/envelope/"><v:Header /><v:Body><n0:envioDatos id="o0" c:root="1" xmlns:n0="http://webservice/"><trama i:type="d:string">$escaped</trama></n0:envioDatos></v:Body></v:Envelope>"""
        val url = "http://${host.trim()}:$port/TransmisionLecturasCentrosur/ServicioWS"
        val xml = request(url, "POST", soap, mapOf(
            "User-Agent" to "kSOAP/2.0", "SOAPAction" to "", "Content-Type" to "text/xml",
            "Connection" to "close", "Accept-Encoding" to "gzip"
        ))
        val ret = Regex("<return>(.*?)</return>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)
            ?: throw IllegalStateException("ISU no devolvió el bloque <return>.")
        val data = ret.replace("&amp;", "&").replace("&#64;", "@").replace("&lt;", "<").replace("&gt;", ">")
        val routes = mutableListOf<RouteSummary>()
        val routeBlock = Regex("@RUT@(.*?)@FINRUT@", RegexOption.DOT_MATCHES_ALL).find(data)?.groupValues?.get(1)
        routeBlock?.split("@|")?.map { it.trim('|', ' ', '\n', '\r') }?.filter { it.isNotBlank() }?.forEach {
            val p = it.split("|")
            if (p.size >= 4) {
                val mru = p[0] + p[1] + p[2] + p[3]
                routes.add(RouteSummary("ISU", mru, 0, 0, 0))
            }
        }
        val fields = listOf("empresa","dia","ruta","tipoCliente","secuencia","direccion","poblacion","referencia","material","marca","nombre","cuenta","identificador","cifra","enteros","decimales","idDocumento","lecturaMaxima","lecturaAnterior","anio","mes","longitud","latitud","flag1","tarifa","flagNovedad","flag2")
        val meters = mutableListOf<MeterRow>()
        val medBlock = Regex("@MED@(.*?)@FINMED@", RegexOption.DOT_MATCHES_ALL).find(data)?.groupValues?.get(1)
        medBlock?.split("@|")?.map { it.trim('|', ' ', '\n', '\r') }?.filter { it.isNotBlank() }?.forEach { row ->
            val p = row.split("|")
            fun v(name: String): String = fields.indexOf(name).let { if (it >= 0 && it < p.size) p[it] else "" }
            val mru = v("empresa") + v("dia") + v("tipoCliente") + v("ruta")
            meters.add(MeterRow("ISU", mru, v("cuenta"), v("referencia"), v("marca"), v("material"),
                v("nombre"), v("direccion"), v("latitud"), v("longitud"), v("lecturaAnterior"),
                v("lecturaMaxima"), "PENDIENTE", v("idDocumento")))
        }
        val counts = meters.groupBy { it.mru }.map { (mru, list) ->
            RouteSummary("ISU", mru, list.size, list.size, 0)
        }.sortedBy { it.mru }
        return Pair(counts, meters)
    }

    fun downloadProloga(baseUrl: String, sapClient: String, username: String, password: String): Pair<List<RouteSummary>, List<MeterRow>> {
        require(baseUrl.startsWith("https://") || baseUrl.startsWith("http://")) { "Ingresa URL OData de Prologa." }
        require(username.isNotBlank() && password.isNotBlank()) { "Ingresa usuario y contraseña de Prologa." }
        val base = baseUrl.trim().trimEnd('/')
        val auth = "Basic " + Base64.encodeToString("$username:$password".toByteArray(), Base64.NO_WRAP)
        val headers = mapOf("Authorization" to auth, "Accept" to "application/json")
        val q = "?sap-client=${enc(sapClient)}&\$format=json"
        val loginCandidates = listOf("$base/Login$q", "$base/MeterReaders/Login$q", "$base/MeterReaders('${enc(username)}')/Login$q")
        var login: JSONObject? = null
        var lastError = "No se pudo autenticar con Prologa."
        for (u in loginCandidates) {
            try {
                val obj = JSONObject(request(u, headers = headers, allowLegacyPrologaCertificate = true))
                var d = obj.optJSONObject("d") ?: obj
                if (!d.has("MeterReaderID") && d.has("Login")) d = d.optJSONObject("Login") ?: d
                if (d.has("MeterReaderID")) { login = d; break }
                lastError = "Prologa respondió sin MeterReaderID."
            } catch (e: Exception) { lastError = e.message ?: lastError }
        }
        val loginData = login ?: throw IllegalStateException(lastError)
        val readerId = loginData.get("MeterReaderID").toString()
        val toursUrl = "$base/MeterReaders('${enc(readerId)}')/ActiveTours$q"
        val toursJson = JSONObject(request(toursUrl, headers = headers, allowLegacyPrologaCertificate = true))
        val tours = rows(toursJson)
        val meters = mutableListOf<MeterRow>()
        val summaries = mutableListOf<RouteSummary>()
        for (tour in tours) {
            val tourId = tour.optString("TourID")
            if (tourId.isBlank()) continue
            val mru = tour.optString("MRUnit", tour.optString("TourName", tourId))
            val date = tour.optString("TourDate")
            val ordersUrl = "$base/Tours('${enc(tourId)}')/Orders?\$expand=Items,Invoices,Address,Notes&sap-client=${enc(sapClient)}&\$format=json"
            val orders = rows(JSONObject(request(ordersUrl, headers = headers, allowLegacyPrologaCertificate = true)))
            val routeMeters = mutableListOf<MeterRow>()
            for (order in orders) {
                val addressObj = order.optJSONObject("Address") ?: JSONObject()
                val items = order.optJSONObject("Items")?.optJSONArray("results") ?: JSONArray()
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    val stamp = item.optString("ReadingStamp")
                    val isRead = (stamp.isNotBlank() && stamp != "null") || item.optInt("IsRead", 0) == 1
                    routeMeters.add(MeterRow("PROLOGA", mru,
                        order.optString("Installation", item.optString("AccountNumber")),
                        item.optString("SerialNumber", item.optString("MeterSerialNumber")),
                        item.optString("Brand"),
                        item.optString("Model"),
                        (addressObj.optString("NameFirst") + " " + addressObj.optString("NameLast")).trim(),
                        (addressObj.optString("Street") + " " + addressObj.optString("HouseNum")).trim(),
                        addressObj.optString("Latitude", order.optString("Latitude")), addressObj.optString("Longitude", order.optString("Longitude")),
                        item.optString("ExpectedReading"), item.optString("UpperRange"),
                        if (isRead) "LEÍDO" else "PENDIENTE", item.optString("OrderItemID")))
                }
            }
            val read = routeMeters.count { it.status == "LEÍDO" }
            summaries.add(RouteSummary("PROLOGA", mru, routeMeters.size, routeMeters.size - read, read))
            meters.addAll(routeMeters)
        }
        return Pair(summaries.sortedBy { it.mru }, meters)
    }

    private fun rows(obj: JSONObject): List<JSONObject> {
        val d = obj.optJSONObject("d") ?: obj
        val arr = d.optJSONArray("results") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }
}
