package ec.gob.cnel.medidores.domain

import ec.gob.cnel.medidores.protocol.iec62056.Iec21
import ec.gob.cnel.medidores.transport.SerialConfig
import ec.gob.cnel.medidores.transport.Transport
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.toList
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Transporte falso: devuelve respuestas en orden; registra lo escrito. */
private class FakeTransport(private val responses: MutableList<ByteArray>) : Transport {
    val written = mutableListOf<ByteArray>()
    private var open = false
    override suspend fun open(config: SerialConfig) { open = true }
    override suspend fun write(bytes: ByteArray) { written.add(bytes) }
    override suspend fun read(timeoutMs: Long, maxBytes: Int): ByteArray =
        if (responses.isEmpty()) ByteArray(0) else responses.removeAt(0)
    override suspend fun close() { open = false }
    override val isOpen: Boolean get() = open
}

private val ID_LINE = "/XLE5DDS311-7V4.1\r\n".toByteArray(Charsets.US_ASCII)
private val ACK = byteArrayOf(Iec21.ACK)
private val NAK = byteArrayOf(Iec21.NAK)

/** Respuesta R1 válida: STX (valor) ETX BCC. */
private fun r1(value: String): ByteArray {
    val body = byteArrayOf(Iec21.STX) + "($value)".toByteArray(Charsets.US_ASCII) + byteArrayOf(Iec21.ETX)
    return body + Iec21.computeBcc(body)
}

class MeterSessionManagerTest {

    @AfterEach
    fun resetLab() {
        LabPolicy.enabled = false
    }

    @Test
    fun `escritura de reloj verificada no restaura`() {
        val t = FakeTransport(mutableListOf(ID_LINE, ACK, r1("14:25:00"), ACK, r1("14:30:00")))
        val out = runBlocking {
            MeterSessionManager(t).runControlledClockWrite("1002009425", "0.9.1", "14:30:00", confirmed = true)
        }
        assertTrue(out.verified)
        assertFalse(out.restored)
        assertEquals("14:30:00", out.rereadValue)
    }

    @Test
    fun `si el medidor rechaza W1 se restaura el respaldo`() {
        // ID, ACK modo C, respaldo, NAK a W1, relectura (sigue igual), ACK de restauración, relectura del respaldo
        val t = FakeTransport(mutableListOf(ID_LINE, ACK, r1("14:25:00"), NAK, r1("14:25:00"), ACK, r1("14:25:00")))
        val out = runBlocking {
            MeterSessionManager(t).runControlledClockWrite("1002009425", "0.9.1", "14:30:00", confirmed = true)
        }
        assertFalse(out.verified)
        assertTrue(out.restored)
        assertEquals("14:25:00", out.rereadValue)
        // Debe cerrar sesión con B0 aunque haya fallado
        assertTrue(t.written.last().contentEquals(Iec21.buildCloseCommand()))
    }

    @Test
    fun `formato invalido no escribe nada en el medidor`() {
        val t = FakeTransport(mutableListOf(ID_LINE, r1("14:25:00")))
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                MeterSessionManager(t).runControlledClockWrite("1002009425", "0.9.1", "14h30", confirmed = true)
            }
        }
        // Sólo se enviaron identificación y respaldo: ningún W1
        assertFalse(t.written.any { it.size > 1 && it[1] == 'W'.code.toByte() })
    }

    @Test
    fun `reset de laboratorio bloqueado si la compilacion no es lab`() {
        LabPolicy.enabled = false
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                MeterSessionManager(FakeTransport(mutableListOf())).runLabReset("1002009425", "1.8.0", LabPolicy.RESET_PHRASE)
            }
        }
    }

    @Test
    fun `reset de laboratorio exige frase exacta`() {
        LabPolicy.enabled = true
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                MeterSessionManager(FakeTransport(mutableListOf())).runLabReset("1002009425", "1.8.0", "si")
            }
        }
    }

    @Test
    fun `reset de laboratorio rechaza OBIS fuera de la lista`() {
        LabPolicy.enabled = true
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                MeterSessionManager(FakeTransport(mutableListOf())).runLabReset("1002009425", "0.9.1", LabPolicy.RESET_PHRASE)
            }
        }
    }

    @Test
    fun `reset de laboratorio verificado en 0`() {
        LabPolicy.enabled = true
        val t = FakeTransport(mutableListOf(ID_LINE, ACK, r1("00045821"), ACK, r1("00000000")))
        val out = runBlocking {
            MeterSessionManager(t).runLabReset("1002009425", "1.8.0", LabPolicy.RESET_PHRASE)
        }
        assertTrue(out.verified)
        assertEquals("00000000", out.rereadValue)
        assertEquals("00045821", out.backupValue)
    }

    @Test
    fun `XLE envia ACK de modo C tras identificar`() {
        val t = FakeTransport(mutableListOf(ID_LINE, ACK, r1("14:25:00"), ACK, r1("14:30:00")))
        runBlocking {
            MeterSessionManager(t).runControlledClockWrite("1002009425", "0.9.1", "14:30:00", confirmed = true)
        }
        val ack = ec.gob.cnel.medidores.protocol.iec62056.Iec21.MODE_C_ACK
        assertTrue(t.written.any { it.contentEquals(ack) })
    }

    @Test
    fun `marcas sin protocolo validado no abren puerto ni envian comandos`() {
        val pendingBrands = listOf(
            ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand.WASION34,
            ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand.HEXING,
            ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand.CONTELECA,
            ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand.SONGHE,
            ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand.SENTAI,
            ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand.TRJ,
            ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand.JH,
        )

        pendingBrands.forEach { brand ->
            val transport = FakeTransport(mutableListOf())
            val events = runBlocking {
                MeterSessionManager(transport)
                    .runIdentificationAndRead("123456789012", emptyList(), expectedBrand = brand)
                    .toList()
            }
            assertTrue(events.any { it is ReadSessionEvent.Failed })
            assertFalse(transport.isOpen)
            assertTrue(transport.written.isEmpty())
        }
    }

    @Test
    fun `SANXING ejecuta identificacion P0 P2 y lectura rapida sin pasar por IEC`() {
        val id = "/AUX7N23U93 N02.Y1.J0\u0000\r\n".toByteArray(Charsets.US_ASCII)
        val challenge = "81085579"
        val p0Body = ("P0" + 0x02.toChar() + "($challenge)" + 0x03.toChar()).toByteArray(Charsets.US_ASCII)
        var p0Bcc = 0
        p0Body.forEach { p0Bcc = p0Bcc xor (it.toInt() and 0xFF) }
        val p0 = byteArrayOf(0x7F, 0x01) + p0Body + p0Bcc.toByte()
        val authAck = byteArrayOf(0x7F, Iec21.ACK)
        val code = ec.gob.cnel.medidores.protocol.sanxing.SanxingProtocol.QUICK_ENERGY_OBJECT
        val readBody = (code + "(12345.67)" + 0x03.toChar()).toByteArray(Charsets.US_ASCII)
        var readBcc = 0
        readBody.forEach { readBcc = readBcc xor (it.toInt() and 0xFF) }
        val readResponse = byteArrayOf(0x7F, Iec21.STX) + readBody + readBcc.toByte()
        val t = FakeTransport(mutableListOf("at+manufacturer=ok".toByteArray(Charsets.US_ASCII), id, p0, authAck, readResponse))
        val events = runBlocking {
            MeterSessionManager(ec.gob.cnel.medidores.transport.Jn106Transport(t)).runIdentificationAndRead(
                "20230036841",
                ec.gob.cnel.medidores.protocol.catalog.ObisCatalog.quickReadSelection,
                expectedBrand = ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand.SANXING,
            ).toList()
        }
        val reading = events.filterIsInstance<ReadSessionEvent.ObisProgress>().single()
        assertEquals("12345.67", reading.value)
        assertTrue(reading.bccValid)
        assertTrue(t.written.first().contentEquals("at+manufacturer=SANXING\r\n".toByteArray(Charsets.US_ASCII)))
        assertTrue(t.written.any { it.contentEquals(byteArrayOf('/'.code.toByte())) })
        assertTrue(t.written.any { it.contentEquals("?20230036841!\r\n".toByteArray(Charsets.US_ASCII)) })
        assertTrue(t.written.any {
            it.contentEquals(ec.gob.cnel.medidores.protocol.sanxing.SanxingProtocol.buildP2Frame(challenge))
        })
        assertTrue(t.written.any {
            it.contentEquals(ec.gob.cnel.medidores.protocol.sanxing.SanxingProtocol.buildReadFrame())
        })
        assertTrue(t.written.last().contentEquals(Iec21.buildCloseCommand()))
    }

}
