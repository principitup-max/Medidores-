package ec.gob.cnel.medidores.protocol.sanxing

/**
 * Protocolo rápido SANXING sobre NBJN JN106.
 *
 * La autenticación reproduce EncryptionPassword del ejecutable NBJN:
 * clave SX de ocho dígitos y reto P0 invertido, alternando suma/resta módulo 10.
 * El BCC es XOR desde el primer byte de comando (después de SOH/STX) hasta ETX.
 */
object SanxingProtocol {
    const val QUICK_ENERGY_OBJECT = "00010100010800FF02"
    private const val SX_PASSWORD = "22222222"

    data class ReadValue(
        val value: String,
        val receivedBcc: Byte,
        val computedBcc: Byte,
        val rawFrame: ByteArray,
    )

    fun encryptChallenge(challenge: String): String {
        require(challenge.length == 8 && challenge.all { it in '0'..'9' }) {
            "Reto P0 SANXING inválido: se esperaban ocho dígitos."
        }
        return buildString(8) {
            for (index in SX_PASSWORD.indices) {
                val keyDigit = challenge[challenge.lastIndex - index] - '0'
                val passwordDigit = SX_PASSWORD[index] - '0'
                val result = if (index % 2 == 0) {
                    (passwordDigit + keyDigit) % 10
                } else {
                    (passwordDigit - keyDigit + 10) % 10
                }
                append(('0'.code + result).toChar())
            }
        }
    }

    /** Extrae el reto P0 de una o varias lecturas concatenadas/fragmentadas. */
    fun parseChallenge(bytes: ByteArray): String? {
        val marker = byteArrayOf('P'.code.toByte(), '0'.code.toByte(), 0x02, '('.code.toByte())
        val start = bytes.indexOfSequence(marker)
        if (start < 0) return null
        val digitsStart = start + marker.size
        val close = bytes.indexOfByte(')'.code.toByte(), digitsStart)
        if (close < 0) return null
        val digits = bytes.copyOfRange(digitsStart, close).toString(Charsets.US_ASCII)
        if (digits.length != 8 || digits.any { it !in '0'..'9' }) return null
        val etx = bytes.indexOfByte(0x03.toByte(), close + 1)
        if (etx < 0 || etx + 1 >= bytes.size) return null
        val calculated = xor(bytes, start, etx)
        if (bytes[etx + 1] != calculated) return null
        return digits
    }

    fun buildP2Frame(challenge: String): ByteArray =
        buildCommandFrame("P2", "(${encryptChallenge(challenge)})")

    fun buildReadFrame(objectCode: String = QUICK_ENERGY_OBJECT): ByteArray {
        require(objectCode.matches(Regex("[0-9A-Fa-f]{18}"))) {
            "Código de objeto SANXING inválido."
        }
        return buildCommandFrame("R1", "$objectCode()")
    }

    fun parseReadValue(bytes: ByteArray, expectedObjectCode: String = QUICK_ENERGY_OBJECT): ReadValue {
        val stx = bytes.indexOf(0x02.toByte())
        require(stx >= 0) { "Respuesta SANXING sin STX." }
        val etx = bytes.indexOfByte(0x03.toByte(), stx + 1)
        require(etx > stx && etx + 1 < bytes.size) { "Respuesta SANXING incompleta." }
        val body = bytes.copyOfRange(stx + 1, etx).toString(Charsets.US_ASCII)
        require(body.startsWith(expectedObjectCode)) { "SANXING respondió un objeto distinto al solicitado." }
        val open = body.indexOf('(')
        val close = body.lastIndexOf(')')
        require(open == expectedObjectCode.length && close > open) { "Valor SANXING mal formado." }
        val value = body.substring(open + 1, close).trim()
        require(value.isNotEmpty()) { "SANXING devolvió un valor vacío." }
        val calculated = xor(bytes, stx + 1, etx)
        val received = bytes[etx + 1]
        require(received == calculated) {
            "BCC SANXING inválido: recibido 0x%02X, calculado 0x%02X".format(
                received.toInt() and 0xFF, calculated.toInt() and 0xFF,
            )
        }
        return ReadValue(value, received, calculated, bytes.copyOfRange(stx, etx + 2))
    }

    private fun buildCommandFrame(command: String, payload: String): ByteArray {
        val body = (command + 0x02.toChar() + payload + 0x03.toChar()).toByteArray(Charsets.US_ASCII)
        val frame = byteArrayOf(0x01) + body
        return frame + xor(frame, 1, frame.lastIndex)
    }

    private fun xor(bytes: ByteArray, start: Int, endInclusive: Int): Byte {
        var result = 0
        for (i in start..endInclusive) result = result xor (bytes[i].toInt() and 0xFF)
        return result.toByte()
    }

    private fun ByteArray.indexOfByte(value: Byte, startIndex: Int): Int {
        for (i in startIndex.coerceAtLeast(0) until size) if (this[i] == value) return i
        return -1
    }

    private fun ByteArray.indexOfSequence(sequence: ByteArray): Int {
        if (sequence.isEmpty() || sequence.size > size) return -1
        for (i in 0..(size - sequence.size)) {
            var matches = true
            for (j in sequence.indices) if (this[i + j] != sequence[j]) {
                matches = false
                break
            }
            if (matches) return i
        }
        return -1
    }
}
