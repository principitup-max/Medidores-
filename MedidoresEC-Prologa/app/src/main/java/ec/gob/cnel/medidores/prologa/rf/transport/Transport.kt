package ec.gob.cnel.medidores.prologa.rf.transport

/**
 * Configuración serial por defecto (Sección 4):
 * baud 19200, 8 bits, 1 parada, paridad 0, DTR y RTS false, timeout 3000 ms, reintentos 3.
 * Pendiente verificar en hardware los baudios y paridad reales por antena.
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
