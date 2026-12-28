package ec.gob.cnel.medidores.protocol.sanxing

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SanxingProtocolTest {
    @Test
    fun `reproduce cinco respuestas P2 reales de la captura NBJN`() {
        val vectors = listOf(
            "81085579" to "15770234",
            "27091266" to "86411290",
            "15449930" to "29136871",
            "02957738" to "09957342",
            "22316738" to "09963940",
        )
        vectors.forEach { (challenge, expected) ->
            assertEquals(expected, SanxingProtocol.encryptChallenge(challenge))
        }
    }

    @Test
    fun `reproduce autenticacion P2 de la captura original 7E1`() {
        assertEquals("28246038", SanxingProtocol.encryptChallenge("41248040"))
    }

    @Test
    fun `construye P2 con SOH STX ETX y BCC XOR de la captura`() {
        val frame = SanxingProtocol.buildP2Frame("81085579")
        assertEquals(
            "01 50 32 02 28 31 35 37 37 30 32 33 34 29 03 63",
            frame.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) },
        )
    }

    @Test
    fun `extrae reto P0 y valida su BCC`() {
        val frame = byteArrayOf(
            0x7F, 0x01, 0x50, 0x30, 0x02, 0x28,
            0x38, 0x31, 0x30, 0x38, 0x35, 0x35, 0x37, 0x39,
            0x29, 0x03, 0x6F,
        )
        assertEquals("81085579", SanxingProtocol.parseChallenge(frame))
        frame[frame.lastIndex] = 0x00
        assertEquals(null, SanxingProtocol.parseChallenge(frame))
    }

    @Test
    fun `parsea respuesta R1 del objeto de energia y valida BCC`() {
        val code = SanxingProtocol.QUICK_ENERGY_OBJECT
        val body = (code + "(12345.67)" + 0x03.toChar()).toByteArray(Charsets.US_ASCII)
        var bcc = 0
        body.forEach { bcc = bcc xor (it.toInt() and 0xFF) }
        val response = byteArrayOf(0x7F, 0x02) + body + bcc.toByte()
        val parsed = SanxingProtocol.parseReadValue(response)
        assertEquals("12345.67", parsed.value)
        assertEquals(parsed.computedBcc, parsed.receivedBcc)
    }

    @Test
    fun `rechaza retos que no tienen ocho digitos`() {
        assertThrows(IllegalArgumentException::class.java) {
            SanxingProtocol.encryptChallenge("1234")
        }
        assertThrows(IllegalArgumentException::class.java) {
            SanxingProtocol.encryptChallenge("1234567X")
        }
    }

    @Test
    fun `consulta el objeto de energia activa total con R1`() {
        val frame = SanxingProtocol.buildReadFrame()
        assertTrue(frame.toString(Charsets.US_ASCII).contains(SanxingProtocol.QUICK_ENERGY_OBJECT))
    }
}
