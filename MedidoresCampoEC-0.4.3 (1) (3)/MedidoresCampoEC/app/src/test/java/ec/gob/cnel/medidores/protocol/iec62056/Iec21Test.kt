package ec.gob.cnel.medidores.protocol.iec62056

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class Iec21Test {

    @Test
    fun `genera trama de identificacion exacta del vector 2_2`() {
        val expected = Iec21.fromHex("2F 3F 31 30 30 32 30 30 39 34 32 35 21 0D 0A")
        val actual = Iec21.buildIdentificationRequest("1002009425")
        assertArrayEquals(expected, actual)
        assertEquals("/?1002009425!\r\n", actual.toString(Charsets.US_ASCII))
    }

    @Test
    fun `parsea identificacion JNM real con espacios iniciales`() {
        val responseBytes = Iec21.fromHex(
            "20 20 2F 4A 4E 4D 36 20 4A 4E 31 30 39 46 31 56 31 2E 30 36 0D 0A"
        )
        val parsed = Iec21.parseIdentificationResponse(responseBytes)

        assertEquals("/JNM6 JN109F1V1.06", parsed.rawLine)
        assertEquals("JNM", parsed.manufacturerCode)
        assertEquals('6', parsed.baudRateChar)
        assertEquals("JN109F1V1.06", parsed.meterModel)
        assertEquals(BrandClassifier.Brand.NINGBO, parsed.brandClassification.brand)
        assertEquals(6, parsed.brandClassification.jnmSubtype?.code)
    }

    @Test
    fun `parsea respuesta XLE del vector 2_2 y clasifica marca`() {
        val responseBytes = Iec21.fromHex("2F 58 4C 45 35 44 44 53 33 31 31 2D 37 56 34 2E 31 0D 0A")
        val parsed = Iec21.parseIdentificationResponse(responseBytes)

        assertEquals("/XLE5DDS311-7V4.1", parsed.rawLine)
        assertEquals("XLE", parsed.manufacturerCode)
        assertEquals('5', parsed.baudRateChar)
        assertEquals("DDS311-7V4.1", parsed.meterModel)
        assertEquals(BrandClassifier.Brand.XLE, parsed.brandClassification.brand)
    }

    @Test
    fun `parsea lectura R1 con BCC correcto del vector 2_2`() {
        val rx = Iec21.fromHex("02 28 30 30 30 31 32 37 33 38 29 03 0D")
        assertTrue(Iec21.verifyBcc(rx))

        val parsed = Iec21.parseReadResponse(rx)
        assertEquals("00012738", parsed.value)
        assertEquals(0x0D.toByte(), parsed.receivedBcc)
        assertEquals(0x0D.toByte(), parsed.computedBcc)
        assertTrue(parsed.bccValid)
    }

    @Test
    fun `parsea respuesta R1 JNM con cabecera y segundo STX reales`() {
        val rx = Iec21.fromHex(
            "02 02 50 06 42 29 02 28 30 30 30 30 30 30 30 30 29 03 02"
        )

        val parsed = Iec21.parseReadResponse(rx)

        assertEquals("00000000", parsed.value)
        assertEquals(0x02.toByte(), parsed.receivedBcc)
        assertEquals(0x02.toByte(), parsed.computedBcc)
        assertTrue(parsed.bccValid)
        assertArrayEquals(
            Iec21.fromHex("02 28 30 30 30 30 30 30 30 30 29 03 02"),
            parsed.rawBytes
        )
    }

    @Test
    fun `rechaza lectura R1 cuando el BCC es incorrecto`() {
        val corrupted = Iec21.fromHex("02 28 30 30 30 31 32 37 33 38 29 03 FF")
        assertFalse(Iec21.verifyBcc(corrupted))
        assertThrows(IllegalArgumentException::class.java) {
            Iec21.parseReadResponse(corrupted)
        }
    }

    @Test
    fun `genera trama R1 y verifica regla BCC XOR indice 1 hasta ETX`() {
        // Para 00030000() (8 dígitos del catálogo XILE sección 2.4), XOR(index 1..ETX) = 0x60
        val cmd8 = Iec21.buildReadCommand("00030000")
        assertTrue(Iec21.verifyBcc(cmd8))
        assertEquals(0x60.toByte(), cmd8.last())

        // Trama de cierre B0
        val b0 = Iec21.buildCloseCommand()
        assertEquals(Iec21.SOH, b0[0])
        assertEquals('B'.code.toByte(), b0[1])
        assertEquals('0'.code.toByte(), b0[2])
        assertEquals(Iec21.ETX, b0[3])
        assertTrue(Iec21.verifyBcc(b0))
    }

    @Test
    fun `genera trama W1 valida solo para reloj 0_9_1 y 0_9_2`() {
        val w1Time = Iec21.buildWriteCommand("0.9.1", "14:30:00")
        assertEquals(Iec21.SOH, w1Time[0])
        assertEquals('W'.code.toByte(), w1Time[1])
        assertEquals('1'.code.toByte(), w1Time[2])
        assertTrue(Iec21.verifyBcc(w1Time))
        assertTrue(Iec21.isWriteAck(byteArrayOf(Iec21.ACK)))
        assertFalse(Iec21.isWriteAck(byteArrayOf(Iec21.NAK)))
    }

    @Test
    fun `bloquea escritura W1 sobre registros de energia o facturacion`() {
        assertThrows(IllegalArgumentException::class.java) {
            Iec21.buildWriteCommand("1.8.0", "00000000")
        }
        assertThrows(IllegalArgumentException::class.java) {
            Iec21.buildWriteCommand("00030000", "00000000")
        }
        assertThrows(IllegalArgumentException::class.java) {
            Iec21.buildWriteCommand("08900001", "00000000")
        }
    }
}
