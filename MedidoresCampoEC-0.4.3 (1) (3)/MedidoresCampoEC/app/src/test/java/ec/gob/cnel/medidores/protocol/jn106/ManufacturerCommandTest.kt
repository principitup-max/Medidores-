package ec.gob.cnel.medidores.protocol.jn106

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets

class ManufacturerCommandTest {
    @Test
    fun recreatesDesktopStarManufacturerCommand() {
        val command = ManufacturerCommand.build("STAR")
        assertEquals("at+manufacturer=star\r\n", command.toString(StandardCharsets.US_ASCII))
    }

    @Test
    fun mapsStar34AndXleAliasesToDesktopTableNames() {
        assertEquals("at+manufacturer=star34\r\n", ManufacturerCommand.build("STAR34").toString(StandardCharsets.US_ASCII))
        assertEquals("at+manufacturer=XILE\r\n", ManufacturerCommand.build("XLE").toString(StandardCharsets.US_ASCII))
    }

    @Test
    fun normalizesExcelBrandAliasesToDesktopManufacturerNames() {
        // En trafico_com.log el programa NBJN configura WASION con el alias weisheng___.
        assertEquals("at+manufacturer=weisheng___\r\n", ManufacturerCommand.build("WSE").toString(StandardCharsets.US_ASCII))
        assertEquals("at+manufacturer=SUNRISE\r\n", ManufacturerCommand.build("SUN").toString(StandardCharsets.US_ASCII))
        assertEquals("at+manufacturer=SANXING\r\n", ManufacturerCommand.build("AUX").toString(StandardCharsets.US_ASCII))
        assertEquals("at+manufacturer=JNZN\r\n", ManufacturerCommand.build("JN").toString(StandardCharsets.US_ASCII))
        assertEquals("at+manufacturer=JNZN\r\n", ManufacturerCommand.build("JIANAN").toString(StandardCharsets.US_ASCII))
        assertEquals("at+manufacturer=JNZN\r\n", ManufacturerCommand.build("NINGBO").toString(StandardCharsets.US_ASCII))
    }
}
