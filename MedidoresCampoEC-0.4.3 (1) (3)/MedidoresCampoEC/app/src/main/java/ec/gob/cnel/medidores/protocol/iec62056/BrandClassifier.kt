package ec.gob.cnel.medidores.protocol.iec62056

/**
 * Clasificador de marca según análisis de NBJN AMR (Sección 2.3 y NBJN_AMR_seleccion_de_marca).
 * Clasifica respuestas IEC cuando están disponibles y admite marca explícita desde la columna Marca del Excel.
 */
object BrandClassifier {

    enum class Brand(
        val label: String,
        val internalCode: Int?,
        val evidence: VerificationStatus,
    ) {
        NINGBO("NINGBO", 1, VerificationStatus.CONFIRMED_CODE),
        XLE("X (XLE)", 2, VerificationStatus.CONFIRMED_TRACE),
        SUNRISE("SUNRISE", 3, VerificationStatus.CONFIRMED_CODE),
        WASION("WASION", 5, VerificationStatus.CONFIRMED_CODE),
        WASION34("WASION34", null, VerificationStatus.PENDING_HARDWARE),
        SANXING("SANXING", 7, VerificationStatus.PENDING_HARDWARE),
        JIANAN("JIANAN", 1, VerificationStatus.PENDING_HARDWARE),
        STAR("STAR", null, VerificationStatus.REVERSE_ENGINEERED),
        STAR34("STAR34", null, VerificationStatus.REVERSE_ENGINEERED),
        HEXING("HEXING", null, VerificationStatus.PENDING_HARDWARE),
        CONTELECA("CONTELECA", null, VerificationStatus.PENDING_HARDWARE),
        SONGHE("SONGHE", null, VerificationStatus.PENDING_HARDWARE),
        SENTAI("SENTAI", null, VerificationStatus.PENDING_HARDWARE),
        TRJ("TRJ", null, VerificationStatus.PENDING_HARDWARE),
        JH("JH", null, VerificationStatus.PENDING_HARDWARE),
        UNKNOWN("Desconocida", null, VerificationStatus.UNCLASSIFIED),
    }

    enum class VerificationStatus {
        CONFIRMED_TRACE,
        CONFIRMED_CODE,
        PENDING_HARDWARE,
        REVERSE_ENGINEERED,
        UNCLASSIFIED,
    }

    data class JnmSubtype(
        val rawSuffix: String,
        val code: Int,
        val probableModel: String,
    )

    data class BrandResult(
        val brand: Brand,
        val jnmSubtype: JnmSubtype? = null,
        val note: String = "",
    )

    fun fromReference(value: String): Brand? {
        val key = value.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
        return when (key) {
            "", "AUTO", "AUTOMATICO", "AUTOMATICA", "AUTODETECT" -> null
            "NINGBO", "NINGBOJNM", "NB", "JNM" -> Brand.NINGBO
            "XLE", "XILE", "X", "XXLE" -> Brand.XLE
            "SUNRISE", "SUN" -> Brand.SUNRISE
            "WASION", "WSE" -> Brand.WASION
            "WASION34" -> Brand.WASION34
            "SANXING", "AUX" -> Brand.SANXING
            "JIANAN", "JN", "JNZN" -> Brand.JIANAN
            "STAR" -> Brand.STAR
            "STAR34" -> Brand.STAR34
            "HEXING" -> Brand.HEXING
            "CONTELECA" -> Brand.CONTELECA
            "SONGHE" -> Brand.SONGHE
            "SENTAI" -> Brand.SENTAI
            "TRJ" -> Brand.TRJ
            "JH" -> Brand.JH
            else -> Brand.UNKNOWN
        }
    }

    fun classifyBytes(bytes: ByteArray): BrandResult {
        if (bytes.isEmpty()) {
            return BrandResult(Brand.UNKNOWN, note = "Respuesta vacía")
        }
        if (bytes[0] == Iec21.NAK) {
            // NAK is a negative-acknowledgement control byte, not a unique manufacturer ID.
            // JIANAN and NINGBO share an internal code in the legacy catalog, so this byte
            // alone must never be used to guess JIANAN.
            return BrandResult(
                brand = Brand.UNKNOWN,
                note = "Respuesta NAK (0x15): no identifica de forma única al fabricante.",
            )
        }
        val firstLine = bytes.toString(Charsets.US_ASCII)
            .lineSequence()
            .firstOrNull()
            ?.trim()
            ?: ""
        return classifyLine(firstLine)
    }

    fun classifyLine(firstLine: String): BrandResult {
        val line = firstLine.trim()
        return when {
            line.startsWith("/JNM", ignoreCase = true) -> {
                val isJiananJnm109 = line.contains("JN109", ignoreCase = true)
                BrandResult(
                    brand = if (isJiananJnm109) Brand.JIANAN else Brand.NINGBO,
                    jnmSubtype = parseJnmSubtype(line.substring(4)),
                    note = if (isJiananJnm109) {
                        "Familia JN109/JNZN observada en captura real; usa perfil JIANAN."
                    } else {
                        "Prefijo /JNM genérico; se conserva clasificación NINGBO."
                    },
                )
            }
            line.startsWith("/XLE", ignoreCase = true) -> BrandResult(
                brand = Brand.XLE,
                note = "Prefijo /XLE confirmado en código y traza real (/XLE5DDS311-7V4.1).",
            )
            line.startsWith("/SUN", ignoreCase = true) -> BrandResult(
                brand = Brand.SUNRISE,
                note = "Prefijo /SUN confirmado en código NBJN.",
            )
            line.startsWith("/WSE", ignoreCase = true) -> BrandResult(
                brand = Brand.WASION,
                note = "Prefijo /WSE confirmado en código NBJN.",
            )
            line.startsWith("/AUX", ignoreCase = true) -> BrandResult(
                brand = Brand.SANXING,
                note = "Prefijo /AUX [Indicio]: pendiente verificar con medidor SANXING físico.",
            )
            else -> BrandResult(
                brand = Brand.UNKNOWN,
                note = "Prefijo no reconocido en tabla NBJN.",
            )
        }
    }

    /**
     * Subtipo JNM tras /JNM [Indicio]:
     * B->3, C->4 (C2->9), D->5, F->6, BR->8, otro->2.
     */
    private fun parseJnmSubtype(suffix: String): JnmSubtype {
        val upper = suffix.uppercase()
        return when {
            upper.contains("C2") -> JnmSubtype(suffix, 9, "109C2 [Indicio]")
            upper.contains("BR") -> JnmSubtype(suffix, 8, "105BR [Indicio]")
            upper.contains("B") -> JnmSubtype(suffix, 3, "109B / 109D [Indicio]")
            upper.contains("C") -> JnmSubtype(suffix, 4, "109C1 / EEQ [Indicio]")
            upper.contains("D") -> JnmSubtype(suffix, 5, "109D [Indicio]")
            upper.contains("F") -> JnmSubtype(suffix, 6, "109F [Indicio]")
            else -> JnmSubtype(suffix, 2, "genérico [Indicio]")
        }
    }
}
