package ec.gob.cnel.medidores.protocol.catalog

import ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand

/**
 * Perfil por marca según el Multimarcas NBJN AMR.
 * - totalKwhObis: registro de kWh total. En IEC 62056-21 Modo C es 1.8.0 en XLE, NINGBO, SUNRISE y WASION.
 * - needsModeAck: se envía ACK "0 6 1" tras la identificación. Confirmado en la traza Log de XLE y NINGBO.
 * Marcas sin traza (STAR, SANXING, TRJ, JH) no tienen perfil: requieren su traza para implementarse.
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
        Brand.SUNRISE to BrandProfile(Brand.SUNRISE, "1.8.0", needsModeAck = false, registerCount = BrandCatalog.SUNRISE.size),
        Brand.WASION to BrandProfile(Brand.WASION, "1.8.0", needsModeAck = false, registerCount = BrandCatalog.WASION.size),
    )

    fun of(brand: Brand): BrandProfile? = profiles[brand]
}
