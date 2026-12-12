package ec.gob.cnel.medidores.transport

/**
 * Transporte transparente para la antena NBJN JN106.
 *
 * La captura real trafico_com.log demuestra que el programa de escritorio envía
 * comandos AT e IEC como bytes ASCII/binarios directos (por ejemplo
 * "at+manufacturer=JNZN\\r\\n" y "/?20222091838!\\r\\n").
 * No convierte cada byte a dos caracteres hexadecimales. STAR también transmite
 * sus tramas binarias directamente.
 *
 * Por tanto, este adaptador NO transforma los bytes: write y encodeForLog
 * conservan exactamente la trama construida por el protocolo.
 */
class Jn106Transport(
    private val delegate: Transport,
) : Transport {
    override val isOpen: Boolean
        get() = delegate.isOpen

    override suspend fun open(config: SerialConfig) = delegate.open(config)

    override suspend fun write(bytes: ByteArray) {
        delegate.write(bytes)
    }

    override suspend fun read(timeoutMs: Long, maxBytes: Int): ByteArray =
        delegate.read(timeoutMs, maxBytes)

    override suspend fun close() = delegate.close()

    override fun encodeForLog(bytes: ByteArray): ByteArray = bytes.copyOf()
}
