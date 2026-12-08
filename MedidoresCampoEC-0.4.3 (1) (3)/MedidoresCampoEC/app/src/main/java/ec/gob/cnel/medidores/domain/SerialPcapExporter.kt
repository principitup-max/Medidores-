package ec.gob.cnel.medidores.domain

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Exporta las tramas seriales como PCAP clásico con LINKTYPE_USER0 (147).
 * Cada paquete inicia con un byte de dirección: 0=INFO, 1=TX, 2=RX, 3=ERROR.
 * No es una captura USBPcap de bajo nivel: conserva exactamente los bytes TX/RX
 * registrados por la aplicación para inspección y correlación en Wireshark.
 */
object SerialPcapExporter {
    fun encode(frames: List<HexLogFrame>): ByteArray {
        val out = ByteArrayOutputStream()
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(0xA1B2C3D4.toInt())
        header.putShort(2)
        header.putShort(4)
        header.putInt(0)
        header.putInt(0)
        header.putInt(65535)
        header.putInt(147) // LINKTYPE_USER0
        out.write(header.array())

        frames.sortedBy { it.timestampMs }.forEach { frame ->
            val payload = byteArrayOf(directionCode(frame.direction)) + payload(frame)
            val seconds = (frame.timestampMs / 1000L).toInt()
            val micros = ((frame.timestampMs % 1000L) * 1000L).toInt()
            val record = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            record.putInt(seconds)
            record.putInt(micros)
            record.putInt(payload.size)
            record.putInt(payload.size)
            out.write(record.array())
            out.write(payload)
        }
        return out.toByteArray()
    }

    private fun directionCode(direction: String): Byte = when (direction.uppercase()) {
        "TX" -> 1
        "RX" -> 2
        "ERROR" -> 3
        else -> 0
    }

    private fun payload(frame: HexLogFrame): ByteArray {
        val bytes = frame.hex.trim().split(Regex("\\s+"))
            .filter { it.matches(Regex("[0-9A-Fa-f]{2}")) }
            .map { it.toInt(16).toByte() }
            .toByteArray()
        val body = if (bytes.isNotEmpty()) bytes else frame.detail.toByteArray(Charsets.UTF_8)
        return body
    }
}
