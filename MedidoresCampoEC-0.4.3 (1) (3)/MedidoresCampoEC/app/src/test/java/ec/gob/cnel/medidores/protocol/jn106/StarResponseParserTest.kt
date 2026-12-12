package ec.gob.cnel.medidores.protocol.jn106

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StarResponseParserTest {
    @Test
    fun extractsCompleteFramesAfterNoiseAndAcrossReads() {
        val frame = responseFrame("99.3.0", "12345.67")
        val accumulator = StarResponseParser.Accumulator()

        assertTrue(accumulator.append(byteArrayOf(0x00, 0x55) + frame.take(7).toByteArray()).isEmpty())
        val extracted = accumulator.append(frame.drop(7).toByteArray())

        assertEquals(1, extracted.size)
        assertEquals(frame.toList(), extracted.single().toList())
    }

    @Test
    fun decodesObisAndValueAndChecksFrameSum() {
        val frame = responseFrame("99.3.0", "12345.67")
        val reading = StarResponseParser.parseRegisterFrame(frame)

        assertEquals("99.3.0", reading?.obis)
        assertEquals("12345.67", reading?.value)
        assertTrue(reading?.checksumValid == true)
    }

    @Test
    fun rejectsBadChecksumButStillExtractsFrame() {
        val frame = responseFrame("3.8.0", "456.78")
        frame[frame.size - 2] = (frame[frame.size - 2].toInt() + 1).toByte()

        val reading = StarResponseParser.parseRegisterFrame(frame)
        assertEquals("3.8.0", reading?.obis)
        assertFalse(reading?.checksumValid == true)
    }

    private fun responseFrame(obis: String, value: String): ByteArray {
        val payload = "ST\\u0000\\u0000${obis}(${value};)".toByteArray(Charsets.US_ASCII)
        val frame = ArrayList<Byte>()
        frame += 0x68
        frame.addAll(listOf(0x12, 0x90, 0x78, 0x56, 0x34, 0x12).map { it.toByte() })
        frame += 0x68
        frame += 0x91.toByte()
        frame += payload.size.toByte()
        payload.forEach { frame += ((it.toInt() and 0xFF) + 0x33).toByte() }
        val checksum = frame.fold(0) { acc, byte -> (acc + (byte.toInt() and 0xFF)) and 0xFF }
        frame += checksum.toByte()
        frame += 0x16
        return frame.toByteArray()
    }
}
