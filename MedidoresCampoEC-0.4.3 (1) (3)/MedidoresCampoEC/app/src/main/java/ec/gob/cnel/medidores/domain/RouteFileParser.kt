package ec.gob.cnel.medidores.domain

import android.content.Context
import android.net.Uri
import android.util.Xml
import ec.gob.cnel.medidores.data.MedidorEntity
import jxl.Workbook
import java.text.Normalizer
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

    fun parseUri(context: Context, uri: Uri, displayName: String?): List<MedidorEntity> {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("No se pudo abrir el archivo seleccionado.")
        return stream.use { input ->
            val lower = (displayName ?: uri.toString()).lowercase()
            when {
                lower.endsWith(".xlsx") -> parseXlsx(input)
                lower.endsWith(".xls") -> parseXls(input)
                else -> parseCsv(input)
            }
        }
    }


    /** Lee libros Excel binarios .xls (BIFF) utilizados por el sistema de lecturas. */
    fun parseXls(input: InputStream): List<MedidorEntity> {
        val workbook = Workbook.getWorkbook(input)
        return try {
            val sheet = workbook.getSheet(0)
                ?: throw IllegalArgumentException("El archivo XLS no contiene hojas.")
            val rows = (0 until sheet.rows).map { row ->
                (0 until sheet.columns).map { col -> sheet.getCell(col, row).contents.orEmpty().trim() }
            }
            rowsToEntities(rows)
        } finally {
            workbook.close()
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
        Normalizer.normalize(value.trim().lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9]"), "")

    internal fun rowsToEntities(rows: List<List<String>>): List<MedidorEntity> {
        if (rows.isEmpty()) return emptyList()
        val headers = rows.first().map(::normalizeHeader)
        val hasHeader = headers.any { it in setOf("numeroserie", "numerodemedidor", "medidor", "serie", "marca", "brand", "empresa", "cuenta") }
        fun idx(vararg aliases: String) = headers.indexOfFirst { it in aliases }

        val idIdx = if (hasHeader) idx("numeroserie", "numerodemedidor", "medidor", "serie", "numero", "id") else 0
        val brandIdx = if (hasHeader) idx("marca", "brand") else 1
        // Se buscan encabezados exactos: nunca se toman latitudLec/longitudLec.
        val latIdx = if (hasHeader) idx("latitud", "latitude", "lat") else 2
        val lonIdx = if (hasHeader) idx("longitud", "longitude", "lon", "lng") else 3
        val accountIdx = if (hasHeader) idx("cuenta", "account") else -1
        val companyIdx = if (hasHeader) idx("empresa") else -1
        val dayIdx = if (hasHeader) idx("dia", "day") else -1
        val typeIdx = if (hasHeader) idx("tipocliente", "tipo") else -1
        val routeIdx = if (hasHeader) idx("ruta", "numeroruta") else -1

        return (if (hasHeader) rows.drop(1) else rows).mapNotNull { cols ->
            val serial = cols.getOrNull(idIdx)?.trim()?.replace(Regex("[^a-zA-Z0-9]"), "").orEmpty()
            if (serial.isBlank()) return@mapNotNull null
            val brand = cols.getOrNull(brandIdx)?.trim()?.takeIf { it.isNotBlank() } ?: "AUTO"
            val lat = cols.getOrNull(latIdx)?.replace(',', '.')?.toDoubleOrNull()
            val lon = cols.getOrNull(lonIdx)?.replace(',', '.')?.toDoubleOrNull()
            val validGps = lat != null && lon != null && lat.isFinite() && lon.isFinite() &&
                lat in -90.0..90.0 && lon in -180.0..180.0 && lat != 0.0 && lon != 0.0
            fun cell(i: Int) = cols.getOrNull(i)?.trim().orEmpty()
            val company = cell(companyIdx).toIntOrNull()?.toString()?.padStart(2, '0').orEmpty()
            val day = cell(dayIdx).toIntOrNull()?.toString()?.padStart(2, '0').orEmpty()
            val type = cell(typeIdx).uppercase()
            val route = cell(routeIdx).toIntOrNull()?.toString()?.padStart(3, '0').orEmpty()
            val mru = if (company.isNotBlank() && day.isNotBlank() && type.isNotBlank() && route.isNotBlank()) {
                "${company}${day}${type}${route}"
            } else ""
            MedidorEntity(
                numeroSerie = serial,
                marcaReferencia = brand,
                cuenta = cell(accountIdx),
                mru = mru,
                latitud = lat.takeIf { validGps },
                longitud = lon.takeIf { validGps },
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
