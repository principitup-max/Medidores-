package ec.gob.cnel.medidores.protocol.jn106

import java.nio.charset.StandardCharsets

data class StarRegisterReading(
    val obis: String,
    val value: String,
    val decodedPayload: String,
    val checksumValid: Boolean,
)

/**
 * STAR response parser reconstructed from Cfreeread::STAR_list_Rcv.
 * It extracts 0x68 frames, requires the second 0x68 at offset 7, reads the
 * length at offset 9, subtracts 0x33 from each payload byte, and extracts
 * OBIS + "Value(" + reading + ")".
 */
object StarResponseParser {
    private const val START = 0x68
    private const val END = 0x16
    private const val MAX_FRAME_SIZE = 1024

    class Accumulator {
        private val current = ArrayList<Byte>()

        fun append(input: ByteArray): List<ByteArray> {
            val frames = mutableListOf<ByteArray>()
            for (raw in input) {
                val value = raw.toInt() and 0xFF
                if (current.isEmpty()) {
                    if (value == START) current += raw
                    continue
                }

                current += raw

                // Desktop receive state requires the repeated 0x68 after six address bytes.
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

    fun extractFrames(input: ByteArray): List<ByteArray> = Accumulator().append(input)

    fun parseRegisterFrame(frame: ByteArray): StarRegisterReading? {
        if (frame.size < 13) return null
        if ((frame[0].toInt() and 0xFF) != START ||
            (frame[7].toInt() and 0xFF) != START ||
            (frame.last().toInt() and 0xFF) != END
        ) return null

        val dataLength = frame[9].toInt() and 0xFF
        if (frame.size != dataLength + 12) return null

        val decodedBytes = frame.copyOfRange(10, 10 + dataLength).map {
            (((it.toInt() and 0xFF) - 0x33) and 0xFF).toByte()
        }.toByteArray()
        val decoded = String(decodedBytes, StandardCharsets.US_ASCII)
        // Las respuestas STAR reales del NBJN llevan un prefijo binario "ST\\u0000\\u0000"
        // y después OBIS(valor); las pruebas antiguas también usan OBISValue(valor).
        // Buscar el primer OBIS imprimible evita interpretar el prefijo como parte del código.
        val obisMatch = Regex("\\d+(?:\\.\\d+){2,}").find(decoded) ?: return null
        val obis = obisMatch.value
        val open = decoded.indexOf('(', obisMatch.range.last + 1)
        val close = if (open >= 0) decoded.indexOf(')', open + 1) else -1
        if (close <= open + 1) return null

        val value = decoded.substring(open + 1, close)
            .trim('\u0000', ' ', '\r', '\n', ';')
        if (obis.isBlank() || value.isBlank()) return null

        // STAR_list_Rcv sums all frame bytes before the checksum and compares the result.
        val expectedChecksum = frame[frame.size - 2].toInt() and 0xFF
        val calculatedChecksum = frame.dropLast(2).fold(0) { acc, byte ->
            (acc + (byte.toInt() and 0xFF)) and 0xFF
        }
        return StarRegisterReading(
            obis = obis,
            value = value,
            decodedPayload = decoded,
            checksumValid = calculatedChecksum == expectedChecksum,
        )
    }
}
