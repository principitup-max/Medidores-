package ec.gob.cnel.medidores.protocol.jn106

import ec.gob.cnel.medidores.transport.Jn106Transport
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets

class ManufacturerCommandTest {
    @Test
    fun recreatesDesktopStarManufacturerCommand() {
        val command = ManufacturerCommand.build("STAR")
        assertEquals("at+manufacturer=STAR\r\n", command.toString(StandardCharsets.US_ASCII))
        assertEquals(
            "61742b6d616e7566616374757265723d535441520d0a",
            Jn106Transport.encodeCommand(command).toString(StandardCharsets.US_ASCII),
        )
    }

    @Test
    fun mapsStar34AndXleAliasesToDesktopTableNames() {
        assertEquals("at+manufacturer=STAR34\r\n", ManufacturerCommand.build("STAR34").toString(StandardCharsets.US_ASCII))
        assertEquals("at+manufacturer=XILE\r\n", ManufacturerCommand.build("XLE").toString(StandardCharsets.US_ASCII))
    }

    @Test
    fun normalizesExcelBrandAliasesToDesktopManufacturerNames() {
        assertEquals("at+manufacturer=WASION\r\n", ManufacturerCommand.build("WSE").toString(StandardCharsets.US_ASCII))
        assertEquals("at+manufacturer=SUNRISE\r\n", ManufacturerCommand.build("SUN").toString(StandardCharsets.US_ASCII))
        assertEquals("at+manufacturer=SANXING\r\n", ManufacturerCommand.build("AUX").toString(StandardCharsets.US_ASCII))
        assertEquals("at+manufacturer=JNZN\r\n", ManufacturerCommand.build("JN").toString(StandardCharsets.US_ASCII))
        assertEquals("at+manufacturer=JNZN\r\n", ManufacturerCommand.build("JIANAN").toString(StandardCharsets.US_ASCII))
    }
}
