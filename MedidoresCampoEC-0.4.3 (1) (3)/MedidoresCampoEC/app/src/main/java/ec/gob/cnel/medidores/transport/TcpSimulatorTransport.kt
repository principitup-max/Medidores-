package ec.gob.cnel.medidores.transport

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Transporte TCP para conectar con TcpMeterSimulator en pruebas locales o emulador (10.0.2.2:7001).
 */
class TcpSimulatorTransport(
    private val host: String = "10.0.2.2",
    private val port: Int = 7001,
) : Transport {

    private var socket: Socket? = null

    override val isOpen: Boolean
        get() = socket?.isConnected == true && socket?.isClosed == false

    override suspend fun open(config: SerialConfig) = withContext(Dispatchers.IO) {
        val s = Socket()
        s.connect(InetSocketAddress(host, port), config.timeoutMs.toInt())
        s.soTimeout = config.timeoutMs.toInt()
        socket = s
    }

    override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
        val s = socket ?: throw IOException("Socket TCP no conectado.")
        s.getOutputStream().write(bytes)
        s.getOutputStream().flush()
    }

    override suspend fun read(timeoutMs: Long, maxBytes: Int): ByteArray =
        withContext(Dispatchers.IO) {
            val s = socket ?: throw IOException("Socket TCP no conectado.")
            s.soTimeout = timeoutMs.toInt()
            val buffer = ByteArray(maxBytes)
            val count = s.getInputStream().read(buffer)
            if (count <= 0) ByteArray(0) else buffer.copyOf(count)
        }

    override suspend fun close() {
    withContext(Dispatchers.IO) {
        try {
            socket?.close()
        } finally {
            socket = null
        }
    }
}
}
