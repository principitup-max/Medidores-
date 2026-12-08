package ec.gob.cnel.medidores.protocol.catalog

import ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ObisCatalogTest {
    @Test
    fun `NINGBO usa registros de voltaje de su catalogo y no los XILE`() {
        val catalog = ObisCatalog.forBrand(Brand.NINGBO)
        val obis = catalog.map { it.obis }.toSet()

        assertTrue(obis.containsAll(setOf("1.8.0", "1.6.0*0", "32.7", "52.7", "72.7")))
        assertTrue(obis.containsAll(setOf("31.7", "51.7", "71.7")))
        assertTrue(catalog.all { it.catalogFamily == "NINGBO" })
        assertTrue("02010100" !in obis)
    }

    @Test
    fun `XLE conserva su catalogo original`() {
        assertEquals(
            ObisCatalog.defaultXileSelection.map { it.obis },
            ObisCatalog.forBrand(Brand.XLE).map { it.obis },
        )
    }

    @Test
    fun `SUNRISE y WASION solo reciben el registro total confirmado`() {
        listOf(Brand.SUNRISE, Brand.WASION).forEach { brand ->
            val catalog = ObisCatalog.forBrand(brand)
            assertEquals(listOf("1.8.0"), catalog.map { it.obis })
            assertTrue(catalog.all { it.catalogFamily == brand.name })
        }
    }

    @Test
    fun `marcas sin perfil no reciben un catalogo XILE por defecto`() {
        assertTrue(ObisCatalog.forBrand(Brand.SANXING).isEmpty())
        assertTrue(ObisCatalog.forBrand(Brand.UNKNOWN).isEmpty())
    }

    @Test
    fun `selector general muestra OBIS XILE y NINGBO sin duplicados`() {
        val obis = ObisCatalog.defaultSelection.map { it.obis }
        assertEquals(obis.size, obis.toSet().size)
        assertTrue(obis.containsAll(setOf("02010100", "32.7", "52.7", "72.7")))
    }
}
