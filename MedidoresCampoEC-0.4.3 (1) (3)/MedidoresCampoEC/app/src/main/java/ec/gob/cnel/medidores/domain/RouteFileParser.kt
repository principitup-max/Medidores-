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
    fun parseUriBatches(
        context: Context,
        uri: Uri,
        displayName: String?,
        batchSize: Int = 400,
        onBatch: (List<MedidorEntity>) -> Unit,
    ): Int {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("No se pudo abrir el archivo seleccionado.")
        return stream.use { input ->
            val lower = (displayName ?: uri.toString()).lowercase()
            if (lower.endsWith(".xlsx")) parseXlsxBatches(input, batchSize, onBatch)
            else parseCsvBatches(input, batchSize, onBatch)
        }
    }

    private fun parseCsvBatches(
        input: InputStream,
        batchSize: Int,
        onBatch: (List<MedidorEntity>) -> Unit,
    ): Int {
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
        var header: List<String>? = null
        var headerSearchDone = false
        val pendingHeaderRows = mutableListOf<List<String>>()
        val batch = ArrayList<List<String>>(batchSize)
        var total = 0
        fun flush() {
            if (batch.isEmpty()) return
            val source = if (header != null) listOf(header!!) + batch else batch.toList()
            val entities = rowsToEntities(source)
            if (entities.isNotEmpty()) {
                onBatch(entities)
                total += entities.size
            }
            batch.clear()
        }
        reader.forEachLine { line ->
            if (line.isNotBlank()) {
                val sep = if (line.contains(';')) ';' else ','
                val row = line.split(sep).map { it.trim().trim('"') }
                if (header == null && !headerSearchDone) {
                    val normalized = row.map(::normalizeHeader)
                    val hasHeader = normalized.any { it.contains("medidor") || it.contains("serie") ||
                        it.contains("numero") || it == "mru" || it.contains("cuenta") }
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

    private fun parseXlsxBatches(
        input: InputStream,
        batchSize: Int,
        onBatch: (List<MedidorEntity>) -> Unit,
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

    private fun parseSheetRowsBatched(
        input: InputStream,
        sharedStrings: List<String>,
        batchSize: Int,
        onBatch: (List<MedidorEntity>) -> Unit,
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
        fun flush() {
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
                            val hasHeader = normalized.any { it.contains("medidor") || it.contains("serie") ||
                                it.contains("numero") || it == "mru" || it.contains("cuenta") }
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
        return stream.use { input ->
            val lower = (displayName ?: uri.toString()).lowercase()
            if (lower.endsWith(".xlsx")) {
                parseXlsx(input)
            } else {
                parseCsv(input)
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

        val brandIdx = if (hasHeader) column("marca", "fabricante", "brand", "manufacturer") else 1
        val accountIdx = if (hasHeader) column("cuenta", "cuentacontrato", "suministro", "contrato", "account") else -1
        val mruIdx = if (hasHeader) column("mru", "unidadlectura", "rutalectura", "ruta", "porcion") else -1
        val latIdx = if (hasHeader) column("latitud", "latitude", "lat") else 2
        val lonIdx = if (hasHeader) column("longitud", "longitude", "lon", "lng") else 3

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
            val rawBrand = cols.getOrNull(brandIdx).orEmpty().ifBlank { "AUTO" }
            val lat = cols.getOrNull(latIdx)?.replace(',', '.')?.toDoubleOrNull()
            val lon = cols.getOrNull(lonIdx)?.replace(',', '.')?.toDoubleOrNull()
            MedidorEntity(
                numeroSerie = rawId,
                marcaReferencia = normalizeBrand(rawBrand),
                cuenta = cols.getOrNull(accountIdx).orEmpty().trim(),
                mru = cols.getOrNull(mruIdx).orEmpty().trim(),
                latitud = lat,
                longitud = lon,
                estadoLectura = "PENDIENTE",
            )
        }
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
