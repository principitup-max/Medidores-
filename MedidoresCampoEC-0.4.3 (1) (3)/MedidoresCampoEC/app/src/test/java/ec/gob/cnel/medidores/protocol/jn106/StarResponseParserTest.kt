package ec.gob.cnel.medidores.protocol.jn106

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class StarResponseParserTest {
    @Test
    fun extractsCompleteFramesAfterNoise() {
        val frame = StarProtocol.buildReadFrame("123456789012", "99.3.0")
        val input = byteArrayOf(0x00, 0x55) + frame + frame
        val extracted = StarResponseParser.extractFrames(input)
        assertEquals(2, extracted.size)
        assertEquals(frame.toList(), extracted[0].toList())
        assertEquals(frame.toList(), extracted[1].toList())
    }

    @Test
    fun ignoresIncompleteFrames() {
        val frame = StarProtocol.buildReadFrame("123456789012", "99.3.0")
        assertEquals(0, StarResponseParser.extractFrames(frame.dropLast(1).toByteArray()).size)
    }
}
