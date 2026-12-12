package ec.gob.cnel.medidores.protocol.jn106

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StarProtocolTest {
    @Test
    fun buildsReverseEngineeredStarFrameLayoutAndChecksums() {
        val frame = StarProtocol.buildReadFrame("123456789012", "99.3.0")

        assertEquals(0x68, frame[0].toInt() and 0xFF)
        assertEquals(listOf(0x12, 0x90, 0x78, 0x56, 0x34, 0x12), frame.slice(1..6).map { it.toInt() and 0xFF })
        assertEquals(0x68, frame[7].toInt() and 0xFF)
        assertEquals(0x1F, frame[8].toInt() and 0xFF)
        assertEquals(0x11, frame[9].toInt() and 0xFF)
        assertEquals("99.3.0".map { (it.code + 0x33) and 0xFF }, frame.slice(17..22).map { it.toInt() and 0xFF })
        assertEquals(0x16, frame.last().toInt() and 0xFF)

        var xor = 0
        for (index in 14 until frame.size - 3) {
            xor = xor xor (((frame[index].toInt() and 0xFF) - 0x33) and 0xFF)
        }
        assertEquals((xor + 0x33) and 0xFF, frame[frame.size - 3].toInt() and 0xFF)

        val sum = frame.dropLast(2).fold(0) { acc, b -> (acc + (b.toInt() and 0xFF)) and 0xFF }
        assertEquals(sum, frame[frame.size - 2].toInt() and 0xFF)
        assertTrue(frame.size > 20)
    }
    @Test
    fun acceptsCapturedTenDigitStarMeterAddress() {
        val frame = StarProtocol.buildReadFrame("2401701557", "99.3.0")
        assertEquals(listOf(0x57, 0x15, 0x70, 0x01, 0x24, 0x00), frame.slice(1..6).map { it.toInt() and 0xFF })
    }

}
