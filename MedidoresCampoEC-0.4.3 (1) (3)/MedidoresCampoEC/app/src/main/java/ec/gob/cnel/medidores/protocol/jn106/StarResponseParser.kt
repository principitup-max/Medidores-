package ec.gob.cnel.medidores.protocol.jn106

/**
 * Extracts complete STAR response frames using the framing state machine found
 * in Cfreeread::STAR_list_Rcv: 0x68 start, second 0x68 at offset 7, length at
 * offset 9, and 0x16 terminator after length + 11 preceding bytes.
 *
 * This validates framing only. It does not yet verify the STAR checksums or
 * decode register values.
 */
object StarResponseParser {
    private const val START = 0x68
    private const val END = 0x16
    private const val MAX_FRAME_SIZE = 1024

    fun extractFrames(input: ByteArray): List<ByteArray> {
        val frames = mutableListOf<ByteArray>()
        val current = ArrayList<Byte>()

        for (raw in input) {
            val value = raw.toInt() and 0xFF
            if (current.isEmpty()) {
                if (value == START) current += raw
                continue
            }

            current += raw

            // The desktop parser requires the repeated 0x68 after six address bytes.
            if (current.size == 8 && (current[7].toInt() and 0xFF) != START) {
                val restart = value == START
                current.clear()
                if (restart) current += raw
                continue
            }

            if (current.size >= 10) {
                val expectedSize = (current[9].toInt() and 0xFF) + 12
                if (expectedSize > MAX_FRAME_SIZE || current.size > expectedSize) {
                    val restart = value == START
                    current.clear()
                    if (restart) current += raw
                    continue
                }
                if (current.size == expectedSize) {
                    if (value == END) frames += current.toByteArray()
                    current.clear()
                }
            }
        }
        return frames
    }
}
