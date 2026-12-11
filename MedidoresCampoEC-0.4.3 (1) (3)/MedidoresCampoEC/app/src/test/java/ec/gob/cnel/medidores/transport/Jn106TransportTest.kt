package ec.gob.cnel.medidores.transport

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets

class Jn106TransportTest {
    @Test
    fun encodesBinaryFramesAsContiguousLowercaseAsciiHex() {
        val encoded = Jn106Transport.encodeCommand(
            byteArrayOf(0x68, 0x1F, 0x86.toByte(), 0x00, 0xFF.toByte()),
        )
        assertEquals("681f8600ff", encoded.toString(StandardCharsets.US_ASCII))
    }

    @Test
    fun emptyFrameRemainsEmpty() {
        assertEquals(0, Jn106Transport.encodeCommand(byteArrayOf()).size)
    }
}
