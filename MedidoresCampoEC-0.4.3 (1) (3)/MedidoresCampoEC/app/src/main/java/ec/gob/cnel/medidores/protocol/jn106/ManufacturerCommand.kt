package ec.gob.cnel.medidores.protocol.jn106

import ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier
import java.nio.charset.StandardCharsets

/**
 * Recreates the desktop setMeterBrand() command.
 * The desktop hex-encodes the ASCII text "at+manufacturer=<brand>\r\n"
 * before writing it to the JN106 serial interface. Jn106Transport performs
 * that wire encoding, so this builder returns the original ASCII command.
 */
object ManufacturerCommand {
    private val supported = setOf(
        "NINGBO", "XILE", "SUNRISE", "WASION", "WASION34", "STAR", "STAR34", "SANXING", "TRJ", "JNZN",
    )

    fun build(brandReference: String): ByteArray {
        val normalized = normalize(brandReference)
            ?: throw IllegalArgumentException("Marca vacía o automática: no se configura fabricante.")
        require(normalized in supported) {
            "La marca '$normalized' no figura en la selección de fabricantes del programa NBJN."
        }
        // El monitor NBJN confirma que STAR responde al nombre en minúsculas.
        // Mantener intactos los nombres/casos de las demás familias.
        val wireName = when (normalized) {
            "STAR" -> "star"
            "STAR34" -> "star34"
            "WASION" -> "weisheng___"
            else -> normalized
        }
        return "at+manufacturer=$wireName\r\n".toByteArray(StandardCharsets.US_ASCII)
    }

    fun forBrand(
        brand: BrandClassifier.Brand,
        declaredReference: String? = null,
    ): ByteArray? {
        val candidate = declaredReference?.takeIf { it.isNotBlank() && normalize(it) != null }
            ?: when (brand) {
                BrandClassifier.Brand.NINGBO -> "NINGBO"
                BrandClassifier.Brand.XLE -> "XILE"
                BrandClassifier.Brand.SUNRISE -> "SUNRISE"
                BrandClassifier.Brand.WASION -> "WASION"
                BrandClassifier.Brand.WASION34 -> "WASION34"
                BrandClassifier.Brand.STAR -> "STAR"
                BrandClassifier.Brand.STAR34 -> "STAR34"
                BrandClassifier.Brand.SANXING -> "SANXING"
                BrandClassifier.Brand.JIANAN -> "JNZN"
                BrandClassifier.Brand.TRJ -> "TRJ"
                else -> null
            }
        val normalized = candidate?.let(::normalize) ?: return null
        if (normalized !in supported) return null
        return build(normalized)
    }

    private fun normalize(value: String): String? {
        val key = value.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
        if (key.isEmpty() || key in setOf("AUTO", "AUTOMATICO", "AUTOMATICA")) return null
        return when (key) {
            "XLE", "XXLE" -> "XILE"
            // El programa NBJN configura la familia NINGBO/JNM con el nombre JNZN.
            "NINGBO", "NB", "JNM", "JNM34", "NINGBOJNM", "JNMCNEL105BR", "JNMCNEL109F", "JNMCNEL149A", "JNMCNELCORP", "JNMCNELEOR" -> "JNZN"
            "WSE" -> "WASION"
            "SUN" -> "SUNRISE"
            "AUX" -> "SANXING"
            "JN", "JIANAN" -> "JNZN"
            else -> key
        }
    }
}
