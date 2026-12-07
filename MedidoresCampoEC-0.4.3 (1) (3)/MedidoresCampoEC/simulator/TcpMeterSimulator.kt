package ec.gob.cnel.medidores.simulator

import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Simulador TCP de medidor eléctrico IEC 62056-21 Modo C (Sección 5, punto 4).
 * - Responde a /?ID!\r\n con /XLE5DDS311-7V4.1\r\n
 * - Responde a peticiones R1 con valor fijo y BCC calculado (XOR índice 1..ETX)
 * - Responde a B0 cerrando la sesión limpiamente
 */
object TcpMeterSimulator {
    private const val STX: Byte = 0x02
    private const val ETX: Byte = 0x03

    private const val ACK: Byte = 0x06
    private const val NAK: Byte = 0x15

    // Simulador de laboratorio: acepta reset de energía/demanda además del reloj.
    private val approvedWriteObis = setOf("0.9.1", "0.9.2", "1.8.0", "1.6.0*0")
    private val mutableValues = mutableMapOf(
        "1.8.0" to "00045821",
        "00030000" to "00012738",
        "1.6.0*0" to "00004210",
        "02010100" to "0120.4",
        "02020100" to "0008.7",
        "08900001" to "00000012",
        "0.9.1" to "14:25:00",
        "0.9.2" to "26-11-27",
    )

    @JvmStatic
    fun main(args: Array<String>) {
        val port = args.firstOrNull()?.toIntOrNull() ?: 7001
        val server = ServerSocket(port)
        println("Simulador TCP IEC 62056-21 escuchando en puerto $port")

        while (true) {
            val client = server.accept()
            thread(isDaemon = true) { handleClient(client) }
        }
    }

    private fun resolveBrandLine(idLine: String): String {
        val id = idLine.removePrefix("/?").substringBefore("!")
        return when (id.lastOrNull()) {
            '6' -> "/JNM5109F-V1\r\n"
            '7' -> "/SUN5SM300\r\n"
            '8' -> "/WSE5M100\r\n"
            '9' -> "/AUX5SX100\r\n"
            else -> "/XLE5DDS311-7V4.1\r\n"
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            val input: InputStream = s.getInputStream()
            val output: OutputStream = s.getOutputStream()
            val buffer = ByteArray(1024)

            while (true) {
                val readCount = input.read(buffer)
                if (readCount <= 0) break
                val chunk = buffer.copyOf(readCount)
                val text = chunk.toString(Charsets.US_ASCII)

                when {
                    text.startsWith("/?") && text.contains("!") -> {
                        output.write(resolveBrandLine(text).toByteArray(Charsets.US_ASCII))
                        output.flush()
                    }
                    chunk.size >= 4 && chunk[1] == 'R'.code.toByte() && chunk[2] == '1'.code.toByte() -> {
                        val obis = extractObis(chunk)
                        val value = mutableValues[obis] ?: "00012738"
                        output.write(buildR1Response(value))
                        output.flush()
                    }
                    chunk.size >= 4 && chunk[1] == 'W'.code.toByte() && chunk[2] == '1'.code.toByte() -> {
                        val obis = extractObis(chunk)
                        val newVal = extractValue(chunk)
                        if (approvedWriteObis.contains(obis) && newVal != null) {
                            mutableValues[obis] = newVal
                            output.write(byteArrayOf(ACK))
                        } else {
                            output.write(byteArrayOf(NAK))
                        }
                        output.flush()
                    }
                    chunk.size >= 4 && chunk[1] == 'B'.code.toByte() && chunk[2] == '0'.code.toByte() -> {
                        output.flush()
                        break
                    }
                }
            }
        }
    }

    private fun extractObis(frame: ByteArray): String {
        val stxIdx = frame.indexOf(STX)
        val parenIdx = frame.indexOf('('.code.toByte())
        if (stxIdx >= 0 && parenIdx > stxIdx) {
            return frame.copyOfRange(stxIdx + 1, parenIdx).toString(Charsets.US_ASCII)
        }
        return "00030000"
    }

    private fun extractValue(frame: ByteArray): String? {
        val openIdx = frame.indexOf('('.code.toByte())
        val closeIdx = frame.indexOf(')'.code.toByte())
        if (openIdx >= 0 && closeIdx > openIdx) {
            return frame.copyOfRange(openIdx + 1, closeIdx).toString(Charsets.US_ASCII)
        }
        return null
    }

    private fun buildR1Response(value: String): ByteArray {
        val body = "($value)".toByteArray(Charsets.US_ASCII)
        val withoutBcc = ByteArray(1 + body.size + 1)
        withoutBcc[0] = STX
        body.copyInto(withoutBcc, destinationOffset = 1)
        withoutBcc[withoutBcc.lastIndex] = ETX

        var bcc = 0
        for (i in 1 until withoutBcc.size) {
            bcc = bcc xor (withoutBcc[i].toInt() and 0xFF)
        }
        return withoutBcc + bcc.toByte()
    }
}
