package ec.gob.cnel.medidores.domain

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Salida de la descarga: sólo medidor, marca y kWh total (registro 1.8.0).
 * Formato: medidor;marca;kwh_total;fecha  (separador ';', igual que el resto del proyecto).
 */
data class DownloadRow(
    val medidor: String,
    val marca: String,
    val kwhTotal: String,
    val fechaMs: Long,
)

object DownloadCsv {
    const val HEADER = "medidor;marca;kwh_total;fecha"

    /** Convierte el valor crudo del medidor (p.ej. 00045821) a entero; si no es numérico, lo deja tal cual. */
    fun normalizeKwh(raw: String): String {
        val digits = raw.trim()
        return if (digits.isNotEmpty() && digits.all { it.isDigit() }) {
            digits.trimStart('0').ifEmpty { "0" }
        } else {
            digits
        }
    }

    fun build(rows: List<DownloadRow>): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        return buildString {
            append(HEADER).append('\n')
            rows.forEach { r ->
                append(r.medidor).append(';')
                append(r.marca).append(';')
                append(normalizeKwh(r.kwhTotal)).append(';')
                append(fmt.format(Date(r.fechaMs))).append('\n')
            }
        }
    }
}


data class JornadaCsvRow(
    val fecha: String,
    val cuenta: String,
    val mru: String,
    val medidor: String,
    val marca: String,
    val lecturaKwh: String,
    val fechaHora: Long,
)

object JornadaCsv {
    private fun cell(value: String): String {
        val clean = value.replace("\r", " ").replace("\n", " ")
        return if (clean.contains(';') || clean.contains('"')) "\"" + clean.replace("\"", "\"\"") + "\"" else clean
    }

    fun build(rows: List<JornadaCsvRow>): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        return buildString {
            append("jornada;cuenta;MRU;medidor;marca;lectura_kWh;fecha_hora\\n")
            rows.forEach { r ->
                val values = listOf(r.fecha, r.cuenta, r.mru, r.medidor, r.marca, DownloadCsv.normalizeKwh(r.lecturaKwh), fmt.format(Date(r.fechaHora)))
                append(values.joinToString(";") { cell(it) })
                append('\\n')
            }
        }
    }
}
