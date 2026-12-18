package ec.gob.cnel.medidores.prologa.rf.protocol.jn106

/**
 * STAR frame builder reconstructed from Cfreeread::STARRead in the supplied
 * NBJN desktop PDB/EXE.
 *
 * The OBIS/data identifier is the printable dotted string stored in the desktop
 * STAR/STAR34 table (for example 99.3.0). The desktop copies its ASCII characters
 * to bytes and adds 0x33 to each byte before appending them to the frame.
 */
object StarProtocol {
    private val fixedHeader = byteArrayOf(
        0x86.toByte(), 0x87.toByte(), 0x33, 0x34, 0x85.toByte(), 0x64, 0x35,
    )
    private val fixedTail = byteArrayOf(0x5B, 0x5C, 0x36)

    fun buildReadFrame(meterAddress: String, obisCode: String): ByteArray =
        buildReadFrame(meterAddress, obisCode.toByteArray(Charsets.US_ASCII))

    fun buildReadFrame(meterAddress: String, dataIdentifier: ByteArray): ByteArray {
        require(meterAddress.length in 10..12 && meterAddress.all { it in '0'..'9' }) {
            "STAR requiere un número de medidor numérico de 10 a 12 dígitos."
        }
        require(dataIdentifier.isNotEmpty() && dataIdentifier.size <= 64) {
            "El identificador STAR debe contener entre 1 y 64 bytes."
        }

        // La captura real STAR usa un número de 10 dígitos; el protocolo lleva
        // seis bytes de dirección. Completar con ceros a la izquierda reproduce
        // 57 15 70 01 24 00 para el medidor 2401701557.
        val normalizedAddress = meterAddress.padStart(12, '0')
        val addressBytes = normalizedAddress.chunked(2)
            .asReversed()
            .map { it.toInt(16).toByte() }

        val frame = ArrayList<Byte>(addressBytes.size + dataIdentifier.size + 16)
        frame += 0x68
        frame.addAll(addressBytes)
        frame += 0x68
        frame += 0x1F
        frame += (dataIdentifier.size + 0x0B).toByte()
        fixedHeader.forEach(frame::add)
        dataIdentifier.forEach { frame += ((it.toInt() and 0xFF) + 0x33).toByte() }
        fixedTail.forEach(frame::add)

        // STARRead XORs bytes from frame index 14 after subtracting 0x33.
        var encodedXor = 0
        for (index in 14 until frame.size) {
            encodedXor = encodedXor xor (((frame[index].toInt() and 0xFF) - 0x33) and 0xFF)
        }
        frame += ((encodedXor + 0x33) and 0xFF).toByte()

        // The desktop then appends the modulo-256 sum of all bytes so far.
        val sum = frame.fold(0) { acc, byte -> (acc + (byte.toInt() and 0xFF)) and 0xFF }
        frame += sum.toByte()
        frame += 0x16
        return frame.toByteArray()
    }

    fun toHex(bytes: ByteArray): String = bytes.joinToString("") {
        "%02x".format(it.toInt() and 0xFF)
    }
}
