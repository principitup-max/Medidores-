package ec.gob.cnel.medidores.protocol.catalog

import ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand
import ec.gob.cnel.medidores.protocol.jn106.StarCatalog

/**
 * Perfil por marca según el Multimarcas NBJN AMR.
 * - totalKwhObis: registro de kWh total. En IEC 62056-21 Modo C es 1.8.0 en XLE, NINGBO, SUNRISE y WASION.
 * - needsModeAck: se envía ACK "0 6 1" tras la identificación. Confirmado en la traza Log de XLE y NINGBO.
 * STAR/STAR34 ya tienen sus registros primarios extraídos de database.mdb y el constructor STARRead.
 * El parser de respuesta y la validación física con JN106 siguen pendientes.
 */
data class BrandProfile(
    val brand: Brand,
    val totalKwhObis: String?,
    val needsModeAck: Boolean,
    val registerCount: Int,
)

object BrandProfiles {
    private val profiles: Map<Brand, BrandProfile> = mapOf(
        Brand.XLE to BrandProfile(Brand.XLE, "1.8.0", needsModeAck = true, registerCount = BrandCatalog.XLE.size),
        Brand.NINGBO to BrandProfile(Brand.NINGBO, "1.8.0", needsModeAck = true, registerCount = BrandCatalog.NINGBO.size),
        // JN109/JNZN recupera el perfil provisional que se usó antes del bloqueo.
        // Comparte la secuencia IEC/JNM y el registro 1.8.0 con NINGBO; queda pendiente confirmar físicamente el OBIS en cada firmware.
        Brand.JIANAN to BrandProfile(Brand.JIANAN, "1.8.0", needsModeAck = true, registerCount = BrandCatalog.NINGBO.size),
        Brand.SUNRISE to BrandProfile(Brand.SUNRISE, "1.8.0", needsModeAck = false, registerCount = BrandCatalog.SUNRISE.size),
        Brand.WASION to BrandProfile(Brand.WASION, "1.8.0", needsModeAck = true, registerCount = BrandCatalog.WASION.size),
        // SANXING/AUX usa identificación propia y OBIS codificado de energía activa.
        Brand.SANXING to BrandProfile(Brand.SANXING, "00030100010800FF02", needsModeAck = true, registerCount = 1),
        Brand.STAR to BrandProfile(Brand.STAR, "99.3.0", needsModeAck = false, registerCount = StarCatalog.STAR.size),
        Brand.STAR34 to BrandProfile(Brand.STAR34, "99.3.0", needsModeAck = false, registerCount = StarCatalog.STAR34.size),
    )

    fun of(brand: Brand): BrandProfile? = profiles[brand]

    /**
     * Traduce las selecciones funcionales del catálogo base XLE al código OBIS
     * que figura en el catálogo extraído del programa NBJN para cada fabricante.
     * Los registros sin equivalencia confirmada se omiten: no se debe inventar un OBIS.
     */
    private fun entriesForStar(brand: Brand, requested: List<ObisEntry>): List<ObisEntry> {
        val source = if (brand == Brand.STAR34) StarCatalog.STAR34 else StarCatalog.STAR
        val mapping = mapOf(
            "1.8.0" to "99.3.0",
            "00030000" to "3.8.0",
            "1.6.0*0" to "1.6.0",
            "02010100" to "32.7.0",
            "02020100" to "31.7.0",
            "02010200" to "52.7.0",
            "02020200" to "51.7.0",
            "02010300" to "72.7.0",
            "02020300" to "71.7.0",
        )
        val byObis = source.associateBy { it.obis }
        return requested.mapNotNull { selected ->
            val target = mapping[selected.obis] ?: return@mapNotNull null
            val register = byObis[target] ?: return@mapNotNull null
            ObisEntry(
                obis = register.obis,
                nameEs = register.nombreEs.ifBlank { register.nombreEn },
                unit = selected.unit,
                catalogFamily = brand.label,
                readOnly = true,
            )
        }
    }

    fun entriesFor(brand: Brand, requested: List<ObisEntry>): List<ObisEntry> {
        val source = when (brand) {
            Brand.XLE -> BrandCatalog.XLE
            Brand.NINGBO, Brand.JIANAN -> BrandCatalog.NINGBO
            Brand.SUNRISE -> BrandCatalog.SUNRISE
            Brand.WASION -> BrandCatalog.WASION
            Brand.SANXING -> return requested.mapNotNull { selected ->
                if (selected.obis != "1.8.0") return@mapNotNull null
                ObisEntry("00030100010800FF02", "Energía activa total (+A)", selected.unit, brand.label, readOnly = true)
            }
            Brand.STAR, Brand.STAR34 -> return entriesForStar(brand, requested)
            else -> return emptyList()
        }
        val mapping = when (brand) {
            Brand.XLE -> mapOf(
                "1.8.0" to "1.8.0",
                "00030000" to "00030000",
                "1.6.0*0" to "1.6.0*0",
                "02010100" to "02010100",
                "02020100" to "02020100",
                "02010200" to "02010200",
                "02020200" to "02020200",
                "08900001" to "08900001",
            )
            Brand.NINGBO, Brand.JIANAN -> mapOf(
                "1.8.0" to "1.8.0",
                "00030000" to "3.8.0",
                "1.6.0*0" to "1.6.0*0",
                "02010100" to "32.7",
                "02020100" to "31.7",
                "02010200" to "52.7",
                "02020200" to "51.7",
                "02010300" to "72.7",
                "02020300" to "71.7",
            )
            Brand.SUNRISE -> mapOf(
                "1.8.0" to "1.8.0",
                "00030000" to "3.8.0",
                "1.6.0*0" to "1.6.0*0",
                "02010100" to "32.7",
                "02020100" to "31.7",
                "02010200" to "52.7",
                "02020200" to "51.7",
                "02010300" to "72.7",
                "02020300" to "71.7",
            )
            Brand.WASION -> mapOf(
                "1.8.0" to "1.8.0",
                "1.6.0*0" to "1.6.0",
                "02010100" to "32.7.0",
                "02020100" to "31.7.0",
                "02010200" to "52.7.0",
                "02020200" to "51.7.0",
            )
            else -> emptyMap()
        }
        val byObis = source.associateBy { it.obis }
        return requested.mapNotNull { selected ->
            val targetObis = mapping[selected.obis] ?: return@mapNotNull null
            val register = byObis[targetObis] ?: return@mapNotNull null
            if (register.clase.equals("reset", ignoreCase = true) ||
                register.clase.contains("event", ignoreCase = true) ||
                register.obis.equals("MeterNo", ignoreCase = true) ||
                register.obis.equals("DateTime", ignoreCase = true)
            ) return@mapNotNull null
            ObisEntry(
                obis = register.obis,
                nameEs = register.nombreEn.ifBlank { selected.nameEs },
                unit = selected.unit,
                catalogFamily = brand.label,
                readOnly = true,
            )
        }
    }
}
