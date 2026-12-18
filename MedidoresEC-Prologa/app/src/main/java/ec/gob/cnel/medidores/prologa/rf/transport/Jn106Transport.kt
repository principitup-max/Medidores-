package ec.gob.cnel.medidores.prologa.rf.transport

import java.nio.charset.StandardCharsets

/**
 * Serial bridge for the NBJN JN106 AMR interface.
 *
 * Reverse engineering of the desktop program shows that TX commands are sent as
 * contiguous lowercase ASCII hex (one hex pair per command byte), while RX is
 * consumed as the binary bytes returned by the antenna.
 */
class Jn106Transport(
    private val delegate: Transport,
) : Transport {
    override val isOpen: Boolean
        get() = delegate.isOpen

    override suspend fun open(config: SerialConfig) = delegate.open(config)

    override suspend fun write(bytes: ByteArray) {
        delegate.write(encodeCommand(bytes))
    }

    override suspend fun read(timeoutMs: Long, maxBytes: Int): ByteArray =
        delegate.read(timeoutMs, maxBytes)

    override suspend fun close() = delegate.close()

    override fun encodeForLog(bytes: ByteArray): ByteArray = encodeCommand(bytes)

    companion object {
        private const val HEX = "0123456789abcdef"

        /** Converts binary command bytes to the exact lowercase, no-separator ASCII-hex wire form. */
        fun encodeCommand(bytes: ByteArray): ByteArray {
            val encoded = buildString(bytes.size * 2) {
                bytes.forEach { byte ->
                    val value = byte.toInt() and 0xFF
                    append(HEX[value ushr 4])
                    append(HEX[value and 0x0F])
                }
            }
            return encoded.toByteArray(StandardCharsets.US_ASCII)
        }
    }
}
