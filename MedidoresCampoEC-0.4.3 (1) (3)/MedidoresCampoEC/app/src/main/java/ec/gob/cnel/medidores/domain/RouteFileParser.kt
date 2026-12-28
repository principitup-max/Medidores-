package ec.gob.cnel.medidores.domain

import android.content.Context
import android.net.Uri
import android.util.Xml
import ec.gob.cnel.medidores.data.MedidorEntity
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream
import kotlin.math.atan2
import kotlin.math.pow
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Lector nativo de rutas Excel (.xlsx) y CSV con columnas flexibles:
 * - Número de medidor (medidor / numero / serie / id)
 * - Marca de referencia (marca / brand) - opcional
 * - Coordenadas (lat / latitud, lon / lng / longitud) - opcionales
 */
object RouteFileParser {

    /**
     * Importación incremental: nunca construye una lista con todo el catastro.
     * Cada bloque se entrega al DAO y puede liberarse antes de leer el siguiente.
     */
    suspend fun parseUriBatches(
        context: Context,
        uri: Uri,
        displayName: String?,
        batchSize: Int = 400,
        onBatch: suspend (List<MedidorEntity>) -> Unit,
    ): Int {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("No se pudo abrir el archivo seleccionado.")
        return stream.use { raw ->
            // Android SAF puede devolver documentId/URI sin extensión .xlsx.
            // Detectamos el formato por la firma ZIP (PK), no por lastPathSegment.
            val buffered = java.io.PushbackInputStream(raw, 8)
            val signature = ByteArray(4)
            val read = buffered.read(signature)
            if (read > 0) buffered.unread(signature, 0, read)
            val isZipWorkbook = read == 4 &&
                signature[0] == 0x50.toByte() && signature[1] == 0x4B.toByte() &&
                signature[2] in byteArrayOf(0x03, 0x05, 0x07).map { it.toByte() } &&
                signature[3] in byteArrayOf(0x04, 0x06, 0x08).map { it.toByte() }
            val lower = (displayName ?: uri.toString()).lowercase()
            if (isZipWorkbook || lower.endsWith(".xlsx") || lower.endsWith(".xlsm")) {
                parseXlsxBatches(buffered, batchSize, onBatch)
            } else {
                parseCsvBatches(buffered, batchSize, onBatch)
            }
        }
    }

    private suspend fun parseCsvBatches(
        input: InputStream,
        batchSize: Int,
        onBatch: suspend (List<MedidorEntity>) -> Unit,
    ): Int {
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
        var header: List<String>? = null
        var headerSearchDone = false
        val pendingHeaderRows = mutableListOf<List<String>>()
        val batch = ArrayList<List<String>>(batchSize)
        var total = 0
        suspend fun flush() {
            if (batch.isEmpty()) return
            val source = if (header != null) listOf(header!!) + batch else batch.toList()
            val entities = rowsToEntities(source)
            if (entities.isNotEmpty()) {
                onBatch(entities)
                total += entities.size
            }
            batch.clear()
        }
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isNotBlank()) {
                val sep = if (line.contains(';')) ';' else ','
                val row = line.split(sep).map { it.trim().trim('"') }
                if (header == null && !headerSearchDone) {
                    val normalized = row.map(::normalizeHeader)
                    val hasHeader = normalized.contains("cuentacontrato") &&
                        normalized.contains("medidor") &&
                        normalized.contains("mru") &&
                        normalized.contains("marcamedidor")
                    if (hasHeader) {
                        header = row
                        pendingHeaderRows.clear()
                    } else {
                        pendingHeaderRows.add(row)
                        if (pendingHeaderRows.size >= 30) {
                            batch.addAll(pendingHeaderRows)
                            pendingHeaderRows.clear()
                            headerSearchDone = true
                        }
                    }
                } else batch.add(row)
                if (batch.size >= batchSize) flush()
            }
        }
        if (pendingHeaderRows.isNotEmpty()) batch.addAll(pendingHeaderRows)
        flush()
        return total
    }

    private suspend fun parseXlsxBatches(
        input: InputStream,
        batchSize: Int,
        onBatch: suspend (List<MedidorEntity>) -> Unit,
    ): Int {
        val sharedStrings = mutableListOf<String>()
        var total = 0
        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                when (entry.name) {
                    "xl/sharedStrings.xml" -> sharedStrings.addAll(parseSharedStringsStream(zis))
                    "xl/worksheets/sheet1.xml" -> {
                        total = parseSheetRowsBatched(zis, sharedStrings, batchSize, onBatch)
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        if (total == 0) throw IllegalArgumentException("No se encontraron medidores válidos en sheet1.xml.")
        return total
    }

    private fun parseSharedStringsStream(input: InputStream): List<String> {
        val result = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setInput(input, "UTF-8")
        var inSi = false
        val sb = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == "si") { inSi = true; sb.setLength(0) }
                    else if (inSi && parser.name == "t") sb.append(parser.nextText())
                }
                XmlPullParser.END_TAG -> if (parser.name == "si") {
                    result.add(sb.toString().trim())
                    inSi = false
                }
            }
            event = parser.next()
        }
        return result
    }

    private suspend fun parseSheetRowsBatched(
        input: InputStream,
        sharedStrings: List<String>,
        batchSize: Int,
        onBatch: suspend (List<MedidorEntity>) -> Unit,
    ): Int {
        val parser = Xml.newPullParser()
        parser.setInput(input, "UTF-8")
        var currentRow = mutableListOf<String>()
        var currentColIndex = 0
        var cellType: String? = null
        var inValue = false
        var cellValue = ""
        var header: List<String>? = null
        var headerSearchDone = false
        val pendingHeaderRows = mutableListOf<List<String>>()
        val batch = ArrayList<List<String>>(batchSize)
        var total = 0
        suspend fun flush() {
            if (batch.isEmpty()) return
            val source = if (header != null) listOf(header!!) + batch else batch.toList()
            val entities = rowsToEntities(source)
            if (entities.isNotEmpty()) {
                onBatch(entities)
                total += entities.size
            }
            batch.clear()
        }
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "row" -> { currentRow = mutableListOf(); currentColIndex = 0 }
                    "c" -> {
                        val ref = parser.getAttributeValue(null, "r") ?: ""
                        val targetCol = colRefToIndex(ref)
                        while (currentRow.size < targetCol) currentRow.add("")
                        currentColIndex = targetCol
                        cellType = parser.getAttributeValue(null, "t")
                        cellValue = ""
                    }
                    "v", "t" -> inValue = true
                }
                XmlPullParser.TEXT -> if (inValue) cellValue += parser.text
                XmlPullParser.END_TAG -> when (parser.name) {
                    "v", "t" -> inValue = false
                    "c" -> {
                        val resolved = if (cellType == "s") {
                            cellValue.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: ""
                        } else cellValue.trim()
                        while (currentRow.size <= currentColIndex) currentRow.add("")
                        currentRow[currentColIndex] = resolved
                    }
                    "row" -> if (currentRow.any { it.isNotBlank() }) {
                        if (header == null && !headerSearchDone) {
                            val normalized = currentRow.map(::normalizeHeader)
                            val hasHeader = normalized.contains("cuentacontrato") &&
                        normalized.contains("medidor") &&
                        normalized.contains("mru") &&
                        normalized.contains("marcamedidor")
                            if (hasHeader) {
                                header = currentRow.toList()
                                pendingHeaderRows.clear()
                            } else {
                                pendingHeaderRows.add(currentRow.toList())
                                if (pendingHeaderRows.size >= 30) {
                                    batch.addAll(pendingHeaderRows)
                                    pendingHeaderRows.clear()
                                    headerSearchDone = true
                                }
                            }
                        } else batch.add(currentRow.toList())
                        if (batch.size >= batchSize) flush()
                    }
                }
            }
            event = parser.next()
        }
        if (pendingHeaderRows.isNotEmpty()) batch.addAll(pendingHeaderRows)
        flush()
        return total
    }

    fun parseUri(context: Context, uri: Uri, displayName: String?): List<MedidorEntity> {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("No se pudo abrir el archivo seleccionado.")
        return stream.use { raw ->
            val buffered = java.io.PushbackInputStream(raw, 8)
            val signature = ByteArray(4)
            val read = buffered.read(signature)
            if (read > 0) buffered.unread(signature, 0, read)
            val isZipWorkbook = read == 4 &&
                signature[0] == 0x50.toByte() && signature[1] == 0x4B.toByte() &&
                signature[2] in byteArrayOf(0x03, 0x05, 0x07).map { it.toByte() } &&
                signature[3] in byteArrayOf(0x04, 0x06, 0x08).map { it.toByte() }
            val lower = (displayName ?: uri.toString()).lowercase()
            if (isZipWorkbook || lower.endsWith(".xlsx") || lower.endsWith(".xlsm")) {
                parseXlsx(buffered)
            } else {
                parseCsv(buffered)
            }
        }
    }

    fun parseCsv(input: InputStream): List<MedidorEntity> {
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
        val rows = reader.readLines()
            .filter { it.isNotBlank() }
            .map { line ->
                val sep = if (line.contains(';')) ';' else ','
                line.split(sep).map { it.trim().trim('"') }
            }
        return rowsToEntities(rows)
    }

    fun parseXlsx(input: InputStream): List<MedidorEntity> {
        val zipBytes = input.readBytes()
        val sharedStrings = mutableListOf<String>()
        var sheetXml: ByteArray? = null

        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                when (entry.name) {
                    "xl/sharedStrings.xml" -> sharedStrings.addAll(parseSharedStrings(zis.readBytes()))
                    "xl/worksheets/sheet1.xml" -> sheetXml = zis.readBytes()
                }
                entry = zis.nextEntry
            }
        }

        val xml = sheetXml ?: throw IllegalArgumentException("No se encontró sheet1.xml en el archivo Excel.")
        val rows = parseSheetRows(xml, sharedStrings)
        return rowsToEntities(rows)
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val result = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var inSi = false
        val sb = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == "si") {
                        inSi = true
                        sb.clear()
                    } else if (inSi && parser.name == "t") {
                        sb.append(parser.nextText())
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "si") {
                        result.add(sb.toString().trim())
                        inSi = false
                    }
                }
            }
            event = parser.next()
        }
        return result
    }

    private fun parseSheetRows(bytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")

        var currentRow = mutableListOf<String>()
        var currentColIndex = 0
        var cellType: String? = null
        var inValue = false
        var cellValue = ""

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "row" -> {
                        currentRow = mutableListOf()
                        currentColIndex = 0
                    }
                    "c" -> {
                        val ref = parser.getAttributeValue(null, "r") ?: ""
                        val targetCol = colRefToIndex(ref)
                        while (currentRow.size < targetCol) currentRow.add("")
                        currentColIndex = targetCol
                        cellType = parser.getAttributeValue(null, "t")
                        cellValue = ""
                    }
                    "v", "t" -> {
                        inValue = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inValue) cellValue += parser.text
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "v", "t" -> inValue = false
                    "c" -> {
                        val resolved = if (cellType == "s") {
                            cellValue.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: ""
                        } else {
                            cellValue.trim()
                        }
                        if (currentColIndex >= currentRow.size) {
                            currentRow.add(resolved)
                        } else {
                            currentRow[currentColIndex] = resolved
                        }
                    }
                    "row" -> {
                        if (currentRow.any { it.isNotBlank() }) rows.add(currentRow)
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }

    private fun colRefToIndex(ref: String): Int {
        var col = 0
        for (ch in ref) {
            if (ch.isLetter()) {
                col = col * 26 + (ch.uppercaseChar() - 'A' + 1)
            } else {
                break
            }
        }
        return (col - 1).coerceAtLeast(0)
    }

    private fun normalizeHeader(value: String): String =
        java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .replace(Regex("[^a-z0-9]"), "")

    private fun normalizeBrand(value: String): String {
        val key = normalizeHeader(value)
        return when (key) {
            "", "auto", "automatico", "automatica", "autodetect", "sinmarca", "desconocida" -> "AUTO"
            "ningbo", "nb", "jnm" -> "NINGBO"
            "xle", "xile", "x" -> "XLE"
            "sunrise", "sun" -> "SUNRISE"
            "wasion", "wse" -> "WASION"
            "sanxing", "sangxing", "aux" -> "SANXING"
            "jianan", "jn", "jnzn" -> "JIANAN"
            "star" -> "STAR"
            "star34" -> "STAR34"
            else -> value.trim().uppercase()
        }
    }

    private fun rowsToEntities(rows: List<List<String>>): List<MedidorEntity> {
        if (rows.isEmpty()) return emptyList()
        val headers = rows.first().map(::normalizeHeader)
        val hasHeader = headers.any { h ->
            h.contains("medidor") || h.contains("serie") || h.contains("numero") ||
                h == "id" || h.contains("marca") || h == "mru" || h.contains("cuenta")
        }

        fun column(vararg aliases: String): Int {
            val normalized = aliases.map(::normalizeHeader)
            // Primero exigir coincidencia exacta. Evita que el alias corto "id"
            // seleccione por error columnas como "unidad", "cantidad" o "identificador".
            val exact = headers.indexOfFirst { it in normalized }
            if (exact >= 0) return exact

            // Solo permitir coincidencias parciales con nombres descriptivos.
            // Los alias cortos (id, num, lat, lon) nunca deben buscarse por substring.
            return headers.indexOfFirst { header ->
                normalized.any { alias ->
                    alias.length >= 4 && (header.startsWith(alias) || header.endsWith(alias))
                }
            }
        }

        val idIdx = if (hasHeader) column(
            "numeromedidor", "nomedidor", "nummedidor", "medidor", "medidornumero",
            "numeroserie", "numerodeserie", "serie", "serial", "serialnumber",
            "meterid", "idmedidor", "numero", "num", "id"
        ) else 0
        require(idIdx >= 0) { "No se encontró la columna del número de medidor." }

        // Catastro CNEL: la marca sale EXCLUSIVAMENTE de la columna
        // cuyo encabezado normalizado es "marcamedidor" (Excel: columna BI).
        // No buscar "marca" por aproximación: podría seleccionar otra columna.
        val brandIdx = if (hasHeader) {
            headers.indexOf("marcamedidor").takeIf { it >= 0 }
                ?: column("marca", "fabricante", "brand", "manufacturer")
        } else 1
        require(brandIdx >= 0) { "No se encontró la columna 'Marca Medidor' en el catastro." }
        val accountIdx = if (hasHeader) column("cuentacontrato", "cuenta", "suministro", "contrato", "account") else -1
        val installationIdx = if (hasHeader) column("instalacion", "installation", "idinstalacion") else -1
        val nameIdx = if (hasHeader) column("nombre", "nombrecliente", "cliente", "razonsocial") else -1
        val addressIdx = if (hasHeader) column("direcciondelservicio", "direccionservicio", "direccion", "domicilio") else -1
        val mruIdx = if (hasHeader) column("mru", "unidadlectura", "rutalectura") else -1
        val porcionIdx = if (hasHeader) column("porcion", "porción") else -1
        val latIdx = if (hasHeader) column("latitud", "latitude", "lat") else 2
        val lonIdx = if (hasHeader) column("longitud", "longitude", "lon", "lng") else 3
        // El catastro CNEL utiliza coordenadas proyectadas UTM, no Latitud/Longitud.
        // En Esmeraldas corresponden a la zona 17; el norte suele venir con falso norte
        // de 10.000.000 m, que se elimina en la conversión.
        val utmXIdx = if (hasHeader) column("coordutmx", "utmx", "xutm", "easting") else -1
        val utmYIdx = if (hasHeader) column("coordutmy", "utmy", "yutm", "northing") else -1

        val dataRows = if (hasHeader) rows.drop(1) else rows
        return dataRows.mapNotNull { cols ->
            val cellId = cols.getOrNull(idIdx)?.trim().orEmpty()
            // Excel puede entregar números largos en notación científica o con ".0".
            val plainId = runCatching {
                if (cellId.contains('e', ignoreCase = true) || cellId.endsWith(".0")) {
                    java.math.BigDecimal(cellId.replace(",", ".")).stripTrailingZeros().toPlainString()
                } else cellId
            }.getOrDefault(cellId)
            val rawId = plainId
                .replace(Regex("[^a-zA-Z0-9]"), "")
                .trim()
            if (rawId.isEmpty() || rawId.all { !it.isLetterOrDigit() }) return@mapNotNull null
            // Conservar literalmente el fabricante del catastro. AUTO es un
            // modo de identificación, no un fabricante ni un reemplazo de celdas vacías.
            val rawBrand = cols.getOrNull(brandIdx).orEmpty().trim().ifBlank { "SIN DATO" }
            val directLat = cols.getOrNull(latIdx)?.replace(',', '.')?.toDoubleOrNull()
            val directLon = cols.getOrNull(lonIdx)?.replace(',', '.')?.toDoubleOrNull()
            val directValid = directLat != null && directLon != null &&
                directLat in -90.0..90.0 && directLon in -180.0..180.0
            val utmX = cols.getOrNull(utmXIdx)?.replace(',', '.')?.toDoubleOrNull()
            val utmY = cols.getOrNull(utmYIdx)?.replace(',', '.')?.toDoubleOrNull()
            val converted = if (!directValid && utmX != null && utmY != null) {
                utmToLatLon(utmX, utmY, zone = 17)
            } else null
            val lat = if (directValid) directLat else converted?.first
            val lon = if (directValid) directLon else converted?.second
            MedidorEntity(
                numeroSerie = rawId,
                marcaReferencia = rawBrand,
                cuenta = cols.getOrNull(accountIdx).orEmpty().trim(),
                instalacion = cols.getOrNull(installationIdx).orEmpty().trim().let { value ->
                    runCatching { java.math.BigDecimal(value.replace(",", ".")).stripTrailingZeros().toPlainString() }.getOrDefault(value)
                },
                nombreCliente = cols.getOrNull(nameIdx).orEmpty().trim(),
                direccionServicio = cols.getOrNull(addressIdx).orEmpty().trim(),
                mru = cols.getOrNull(mruIdx).orEmpty().trim(),
                porcion = cols.getOrNull(porcionIdx).orEmpty().trim(),
                latitud = lat,
                longitud = lon,
                estadoLectura = "PENDIENTE",
            )
        }
    }

    /**
     * Convierte UTM WGS84 zona 17 a coordenadas geográficas.
     * El catastro recibido almacena Y con falso norte (10.000.000 m);
     * al restarlo, los puntos de Esmeraldas quedan en su latitud real.
     */
    private fun utmToLatLon(easting: Double, northingInput: Double, zone: Int): Pair<Double, Double>? {
        if (easting !in 100000.0..900000.0 || northingInput !in 0.0..11000000.0) return null
        val a = 6378137.0
        val eccSquared = 0.00669438
        val k0 = 0.9996
        val x = easting - 500000.0
        val y = if (northingInput > 9000000.0) northingInput - 10000000.0 else northingInput
        val eccPrimeSquared = eccSquared / (1.0 - eccSquared)
        val m = y / k0
        val mu = m / (a * (1.0 - eccSquared / 4.0 - 3.0 * eccSquared * eccSquared / 64.0 -
            5.0 * eccSquared * eccSquared * eccSquared / 256.0))
        val e1 = (1.0 - kotlin.math.sqrt(1.0 - eccSquared)) /
            (1.0 + kotlin.math.sqrt(1.0 - eccSquared))
        val j1 = 3.0 * e1 / 2.0 - 27.0 * e1.pow(3) / 32.0
        val j2 = 21.0 * e1.pow(2) / 16.0 - 55.0 * e1.pow(4) / 32.0
        val j3 = 151.0 * e1.pow(3) / 96.0
        val j4 = 1097.0 * e1.pow(4) / 512.0
        val fp = mu + j1 * sin(2.0 * mu) + j2 * sin(4.0 * mu) +
            j3 * sin(6.0 * mu) + j4 * sin(8.0 * mu)
        val sinFp = sin(fp)
        val cosFp = cos(fp)
        val tanFp = kotlin.math.tan(fp)
        val c1 = eccPrimeSquared * cosFp * cosFp
        val t1 = tanFp * tanFp
        val n1 = a / kotlin.math.sqrt(1.0 - eccSquared * sinFp * sinFp)
        val r1 = a * (1.0 - eccSquared) /
            (1.0 - eccSquared * sinFp * sinFp).pow(1.5)
        val d = x / (n1 * k0)
        val q1 = n1 * tanFp / r1
        val q2 = d * d / 2.0
        val q3 = (5.0 + 3.0 * t1 + 10.0 * c1 - 4.0 * c1 * c1 -
            9.0 * eccPrimeSquared) * d.pow(4) / 24.0
        val q4 = (61.0 + 90.0 * t1 + 298.0 * c1 + 45.0 * t1 * t1 -
            252.0 * eccPrimeSquared - 3.0 * c1 * c1) * d.pow(6) / 720.0
        val lat = fp - q1 * (q2 - q3 + q4)
        val q5 = d
        val q6 = (1.0 + 2.0 * t1 + c1) * d.pow(3) / 6.0
        val q7 = (5.0 - 2.0 * c1 + 28.0 * t1 - 3.0 * c1 * c1 +
            8.0 * eccPrimeSquared + 24.0 * t1 * t1) * d.pow(5) / 120.0
        val lon0 = Math.toRadians(((zone - 1) * 6 - 180 + 3).toDouble())
        val lon = lon0 + (q5 - q6 + q7) / cosFp
        val latitude = Math.toDegrees(lat)
        val longitude = Math.toDegrees(lon)
        return if (latitude in -5.0..5.0 && longitude in -85.0..-70.0) {
            latitude to longitude
        } else null
    }

    /**
     * Distancia Haversine en metros entre la ubicación del operador y el medidor.
     */
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }
}
