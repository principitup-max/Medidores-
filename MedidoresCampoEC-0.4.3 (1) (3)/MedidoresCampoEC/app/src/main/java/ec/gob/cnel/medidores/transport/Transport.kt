package ec.gob.cnel.medidores.transport

/**
 * Configuración serial por defecto (Sección 4):
 * Perfil por defecto: 19200, 8N1. Se permiten perfiles alternativos como 8E1, 8O1 y 7E1
 * para pruebas controladas por antena. Pendiente verificar en hardware los parámetros reales.
 */
data class SerialConfig(
    val baudRate: Int = 19200,
    val dataBits: Int = 8,
    val stopBits: Int = 1,
    val parity: Int = 0, // 0=NONE, 1=ODD, 2=EVEN
    val dtr: Boolean = false,
    val rts: Boolean = false,
    val timeoutMs: Long = 3000L,
    val retries: Int = 3,
)

interface Transport {
    suspend fun open(config: SerialConfig = SerialConfig())
    suspend fun write(bytes: ByteArray)
    suspend fun read(timeoutMs: Long = 3000L, maxBytes: Int = 1024): ByteArray
    suspend fun close()
    val isOpen: Boolean

    /** Bytes actually transmitted on the wire; defaults to the logical command. */
    fun encodeForLog(bytes: ByteArray): ByteArray = bytes
}
