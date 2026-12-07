package ec.gob.cnel.medidores.protocol.catalog

import ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand
import ec.gob.cnel.medidores.protocol.iec62056.Iec21
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BrandProfilesTest {

    @Test
    fun `XLE y NINGBO usan ACK de modo C y kWh total 1_8_0`() {
        listOf(Brand.XLE, Brand.NINGBO).forEach { b ->
            val p = BrandProfiles.of(b)!!
            assertTrue(p.needsModeAck)
            assertEquals("1.8.0", p.totalKwhObis)
        }
    }

    @Test
    fun `catalogo XLE contiene 1_8_0 y el ACK es 06 30 36 31 0D 0A`() {
        assertTrue(BrandCatalog.XLE.any { it.obis == "1.8.0" })
        assertEquals("06 30 36 31 0D 0A", Iec21.toHex(Iec21.MODE_C_ACK))
    }

    @Test
    fun `marcas sin traza no tienen perfil`() {
        assertNull(BrandProfiles.of(Brand.SANXING))
        assertNull(BrandProfiles.of(Brand.UNKNOWN))
    }

    @Test
    fun `reset del fabricante incluye 1_8_0`() {
        assertTrue(BrandCatalog.RESET_IEC.any { it.obis == "1.8.0" })
        assertFalse(BrandCatalog.RESET_IEC.any { it.obis == "1.6.0*0" })
    }
}
