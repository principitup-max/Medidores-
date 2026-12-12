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
        listOf(Brand.XLE, Brand.NINGBO, Brand.JIANAN).forEach { b ->
            val p = BrandProfiles.of(b)!!
            assertTrue(p.needsModeAck)
            assertEquals("1.8.0", p.totalKwhObis)
        }
    }

    @Test
    fun `lectura rapida solo consulta energia activa total`() {
        assertEquals(listOf("1.8.0"), ObisCatalog.quickReadSelection.map { it.obis })
    }

    @Test
    fun `catalogo XLE contiene 1_8_0 y el ACK es 06 30 36 31 0D 0A`() {
        assertTrue(BrandCatalog.XLE.any { it.obis == "1.8.0" })
        assertEquals("06 30 36 31 0D 0A", Iec21.toHex(Iec21.MODE_C_ACK))
    }

    @Test
    fun `SANXING tiene perfil aislado de lectura rapida`() {
        assertEquals("1.8.0", BrandProfiles.of(Brand.SANXING)?.totalKwhObis)
        assertEquals(listOf("1.8.0"), BrandProfiles.entriesFor(Brand.SANXING, ObisCatalog.quickReadSelection).map { it.obis })
        assertNull(BrandProfiles.of(Brand.UNKNOWN))
    }

    @Test
    fun `reset del fabricante incluye 1_8_0`() {
        assertTrue(BrandCatalog.RESET_IEC.any { it.obis == "1.8.0" })
        assertFalse(BrandCatalog.RESET_IEC.any { it.obis == "1.6.0*0" })
    }
    @Test
    fun `cada marca usa sus propios codigos para las fases disponibles`() {
        val requested = ObisCatalog.defaultXileSelection
        val ningbo = BrandProfiles.entriesFor(Brand.NINGBO, requested).map { it.obis }.toSet()
        val jianan = BrandProfiles.entriesFor(Brand.JIANAN, requested).map { it.obis }.toSet()
        val sunrise = BrandProfiles.entriesFor(Brand.SUNRISE, requested).map { it.obis }.toSet()
        val wasion = BrandProfiles.entriesFor(Brand.WASION, requested).map { it.obis }.toSet()

        assertTrue(ningbo.containsAll(setOf("1.8.0", "3.8.0", "32.7", "31.7", "52.7", "51.7")))
        assertTrue(jianan.containsAll(setOf("1.8.0", "3.8.0", "32.7", "31.7", "52.7", "51.7")))
        assertTrue(sunrise.containsAll(setOf("1.8.0", "3.8.0", "32.7", "31.7", "52.7", "51.7")))
        assertTrue(wasion.containsAll(setOf("1.8.0", "32.7.0", "31.7.0", "52.7.0", "51.7.0")))
        assertFalse(wasion.contains("00030000"))
    }

    @Test
    fun `STAR y STAR34 usan sus OBIS propios y STAR34 incluye fase C`() {
        val requested = ObisCatalog.defaultXileSelection
        val star = BrandProfiles.entriesFor(Brand.STAR, requested).map { it.obis }.toSet()
        val star34 = BrandProfiles.entriesFor(Brand.STAR34, requested).map { it.obis }.toSet()

        assertTrue(star.containsAll(setOf("99.3.0", "3.8.0", "1.6.0", "32.7.0", "31.7.0", "52.7.0", "51.7.0")))
        assertFalse(star.contains("72.7.0"))
        assertTrue(star34.containsAll(setOf("72.7.0", "71.7.0")))
        assertEquals("99.3.0", BrandProfiles.of(Brand.STAR)?.totalKwhObis)
        assertEquals("99.3.0", BrandProfiles.of(Brand.STAR34)?.totalKwhObis)
    }

}
