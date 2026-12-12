package ec.gob.cnel.medidores.transport

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class Jn106TransportTest {
    private class RecordingTransport : Transport {
        var written: ByteArray = byteArrayOf()
        override val isOpen: Boolean = true
        override suspend fun open(config: SerialConfig) = Unit
        override suspend fun write(bytes: ByteArray) { written = bytes.copyOf() }
        override suspend fun read(timeoutMs: Long, maxBytes: Int): ByteArray = byteArrayOf()
        override suspend fun close() = Unit
    }

    @Test
    fun sendsManufacturerCommandAsPlainAsciiWithoutHexEncoding() = runBlocking {
        val delegate = RecordingTransport()
        val transport = Jn106Transport(delegate)
        val command = "at+manufacturer=JNZN\\r\\n".toByteArray(Charsets.US_ASCII)

        transport.write(command)

        assertArrayEquals(command, delegate.written)
        assertEquals("at+manufacturer=JNZN\\r\\n", delegate.written.toString(Charsets.US_ASCII))
    }

    @Test
    fun sendsIecIdentificationRequestUnchanged() = runBlocking {
        val delegate = RecordingTransport()
        val transport = Jn106Transport(delegate)
        val command = "/?20222091838!\\r\\n".toByteArray(Charsets.US_ASCII)

        transport.write(command)

        assertArrayEquals(command, delegate.written)
        assertArrayEquals(command, transport.encodeForLog(command))
    }

    @Test
    fun preservesBinaryStarFramesUnchanged() = runBlocking {
        val delegate = RecordingTransport()
        val transport = Jn106Transport(delegate)
        val frame = byteArrayOf(0x68, 0x57, 0x15, 0x70, 0x01, 0x24, 0x00, 0x16)

        transport.write(frame)

        assertArrayEquals(frame, delegate.written)
    }
}
