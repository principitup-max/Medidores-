package ec.gob.cnel.medidores.prologa.rf.protocol.iec62056

/**
 * Implementación pura en Kotlin (sin dependencias de Android) para IEC 62056-21 Modo C.
 *
 * Vectores verificados (Sección 2.2):
 * - Identificación TX: /?1002009425!\r\n
 * - Identificación RX: /XLE5DDS311-7V4.1\r\n
 * - Lectura R1 TX:     SOH R1 STX <OBIS>() ETX BCC
 * - Lectura R1 RX:     STX (<valor>) ETX BCC  (p.ej. 02 28 30 30 30 31 32 37 33 38 29 03 0D)
 * - Cierre B0 TX:      SOH B0 ETX BCC
 *
 * Regla BCC: XOR de todos los bytes desde el índice 1 (después de SOH/STX) hasta ETX incluido.
 */
object Iec21 {
    const val SOH: Byte = 0x01
    const val STX: Byte = 0x02
    const val ETX: Byte = 0x03
    const val ACK: Byte = 0x06
    const val NAK: Byte = 0x15
    const val CR: Byte = 0x0D
    const val LF: Byte = 0x0A

    /** ACK de modo C: 06 "0" "6" "1" CR LF (baudios 6 y modo 1). Traza Multimarcas XLE/NINGBO. */
    val MODE_C_ACK: ByteArray = byteArrayOf(ACK, 0x30, 0x36, 0x31, CR, LF)

    data class IdentificationResponse(
        val rawLine: String,
        val manufacturerCode: String,
        val baudRateChar: Char?,
        val meterModel: String,
        val brandClassification: BrandClassifier.BrandResult,
    )

    data class ReadResponse(
        val value: String,
        val receivedBcc: Byte,
        val computedBcc: Byte,
        val bccValid: Boolean,
        val rawBytes: ByteArray,
    )

    /**
     * Genera trama de identificación IEC 62056-21: "/?<id>!\r\n"
     * Ejemplo con meterId="1002009425": 2F 3F 31 30 30 32 30 30 39 34 32 35 21 0D 0A
     */
    fun buildIdentificationRequest(meterId: String = ""): ByteArray {
        val sanitized = meterId.trim()
        require(sanitized.all { it.isLetterOrDigit() }) {
            "El identificador del medidor solo puede contener caracteres alfanuméricos."
        }
        return "/?$sanitized!\r\n".toByteArray(Charsets.US_ASCII)
    }

    /**
     * Parsea la primera línea de identificación (o el byte 0x15 reportado para JIANAN).
     */
    fun parseIdentificationResponse(bytes: ByteArray): IdentificationResponse {
        require(bytes.isNotEmpty()) { "Respuesta de identificación vacía." }

        val brand = BrandClassifier.classifyBytes(bytes)
        val rawLine = bytes.toString(Charsets.US_ASCII).trim()

        if (bytes.size == 1 && bytes[0] == NAK) {
            return IdentificationResponse(
                rawLine = "<0x15>",
                manufacturerCode = "0x15",
                baudRateChar = null,
                meterModel = "JIANAN (pendiente verificar 0x15 en hardware)",
                brandClassification = brand,
            )
        }

        require(rawLine.startsWith("/") && rawLine.length >= 4) {
            "Respuesta de identificación inválida: '$rawLine'"
        }

        val mfg = rawLine.substring(1, 4)
        val baudChar = rawLine.getOrNull(4)
        val model = if (rawLine.length > 5) rawLine.substring(5).trim() else ""

        return IdentificationResponse(
            rawLine = rawLine,
            manufacturerCode = mfg,
            baudRateChar = baudChar,
            meterModel = model,
            brandClassification = brand,
        )
    }

    /**
     * Genera trama de lectura R1: SOH 'R' '1' STX <obis>() ETX BCC
     */
    fun buildReadCommand(obis: String): ByteArray {
        val cleanObis = obis.trim()
        require(cleanObis.isNotEmpty()) { "El código OBIS no puede estar vacío." }
        val payload = "${cleanObis}()".toByteArray(Charsets.US_ASCII)
        val frameWithoutBcc = ByteArray(4 + payload.size + 1)
        frameWithoutBcc[0] = SOH
        frameWithoutBcc[1] = 'R'.code.toByte()
        frameWithoutBcc[2] = '1'.code.toByte()
        frameWithoutBcc[3] = STX
        payload.copyInto(frameWithoutBcc, destinationOffset = 4)
        frameWithoutBcc[frameWithoutBcc.lastIndex] = ETX

        val bcc = computeBcc(frameWithoutBcc)
        return frameWithoutBcc + bcc
    }

    val APPROVED_WRITE_OBIS: Set<String> = setOf("0.9.1", "0.9.2")

    fun isApprovedWriteObis(obis: String): Boolean = APPROVED_WRITE_OBIS.contains(obis.trim())

    /**
     * Fase 3: Genera trama de escritura controlada W1: SOH 'W' '1' STX <obis>(<valor>) ETX BCC.
     * Bloqueado por seguridad para todo OBIS fuera de 0.9.1 (hora) y 0.9.2 (fecha).
     */
    fun buildWriteCommand(
        obis: String,
        value: String,
        allowed: Set<String> = APPROVED_WRITE_OBIS,
    ): ByteArray {
        val cleanObis = obis.trim()
        require(allowed.contains(cleanObis)) {
            "Escritura bloqueada por seguridad: OBIS '$cleanObis' no está permitido."
        }
        val cleanValue = value.trim()
        when (cleanObis) {
            "0.9.1" -> require(Regex("^\\d{2}:\\d{2}:\\d{2}$").matches(cleanValue)) {
                "Formato inválido para 0.9.1. Usa HH:MM:SS."
            }
            "0.9.2" -> require(Regex("^\\d{2}-\\d{2}-\\d{2}$").matches(cleanValue)) {
                "Formato inválido para 0.9.2. Usa AA-MM-DD."
            }
            else -> require(Regex("^\\d{8}$").matches(cleanValue)) {
                "Formato inválido para $cleanObis. Usa 8 dígitos."
            }
        }
        return buildRawWrite(cleanObis, cleanValue, allowed)
    }

    /**
     * W1 sin validar formato. Sólo exige que el OBIS esté permitido.
     * Se usa también para restaurar un respaldo leído del medidor.
     */
    fun buildRawWrite(
        obis: String,
        value: String,
        allowed: Set<String> = APPROVED_WRITE_OBIS,
    ): ByteArray {
        val cleanObis = obis.trim()
        require(allowed.contains(cleanObis)) {
            "Escritura bloqueada por seguridad: OBIS '$cleanObis' no está permitido."
        }
        val payload = "$cleanObis($value)".toByteArray(Charsets.US_ASCII)
        val frameWithoutBcc = ByteArray(4 + payload.size + 1)
        frameWithoutBcc[0] = SOH
        frameWithoutBcc[1] = 'W'.code.toByte()
        frameWithoutBcc[2] = '1'.code.toByte()
        frameWithoutBcc[3] = STX
        payload.copyInto(frameWithoutBcc, destinationOffset = 4)
        frameWithoutBcc[frameWithoutBcc.lastIndex] = ETX
        return frameWithoutBcc + computeBcc(frameWithoutBcc)
    }

    fun isWriteAck(bytes: ByteArray): Boolean = bytes.isNotEmpty() && bytes[0] == ACK

    /**
     * Genera trama de cierre de sesión B0: SOH 'B' '0' ETX BCC
     */
    fun buildCloseCommand(): ByteArray {
        val frameWithoutBcc = byteArrayOf(
            SOH,
            'B'.code.toByte(),
            '0'.code.toByte(),
            ETX,
        )
        return frameWithoutBcc + computeBcc(frameWithoutBcc)
    }

    /**
     * Calcula el BCC IEC 62056-21:
     * XOR de todos los bytes desde el índice 1 (después de SOH o STX) hasta ETX incluido.
     */
    fun computeBcc(frameUpToEtx: ByteArray): Byte {
        require(frameUpToEtx.size >= 2) { "Trama demasiado corta para calcular BCC." }
        val etxIndex = frameUpToEtx.indexOf(ETX)
        require(etxIndex >= 1) { "La trama debe contener ETX (0x03) después del delimitador inicial." }
        var acc = 0
        for (i in 1..etxIndex) {
            acc = acc xor (frameUpToEtx[i].toInt() and 0xFF)
        }
        return acc.toByte()
    }

    /**
     * Verifica el BCC de una trama completa que termina en ETX + BCC.
     */
    fun verifyBcc(fullFrame: ByteArray): Boolean {
        val etxIndex = fullFrame.indexOf(ETX)
        if (etxIndex < 1 || etxIndex + 1 >= fullFrame.size) return false
        val expected = computeBcc(fullFrame.copyOfRange(0, etxIndex + 1))
        return fullFrame[etxIndex + 1] == expected
    }

    /**
     * Parsea una respuesta R1 con formato: STX (...) ETX BCC
     * Rechaza explícitamente tramas sin STX/ETX/BCC o con BCC inválido.
     */
    fun parseReadResponse(bytes: ByteArray): ReadResponse {
        val etxIndex = bytes.indexOf(ETX)
        require(etxIndex >= 0 && etxIndex + 1 < bytes.size) {
            "Trama R1 incompleta o mal formada: ${toHex(bytes)}"
        }

        // Algunos medidores (p. ej. la traza JNM recibida) anteponen una
        // cabecera binaria que también contiene STX. La trama OBIS real es
        // el último STX anterior al ETX; calcular desde el primer STX produce
        // un BCC falso (0x3F en lugar del 0x02 recibido).
        val stxIndex = (0..etxIndex).lastOrNull { bytes[it] == STX } ?: -1
        require(stxIndex >= 0 && etxIndex > stxIndex) {
            "Trama R1 sin bloque STX/ETX válido: ${toHex(bytes)}"
        }

        val frameSlice = bytes.copyOfRange(stxIndex, etxIndex + 2)
        val receivedBcc = frameSlice[frameSlice.lastIndex]
        val computedBcc = computeBcc(frameSlice.copyOfRange(0, frameSlice.lastIndex))
        val isValid = receivedBcc == computedBcc

        require(isValid) {
            "BCC inválido en respuesta R1: recibido=0x%02X, calculado=0x%02X"
                .format(receivedBcc.toInt() and 0xFF, computedBcc.toInt() and 0xFF)
        }

        val body = frameSlice.copyOfRange(1, frameSlice.lastIndex - 1).toString(Charsets.US_ASCII)
        val extracted = if (body.startsWith("(") && body.endsWith(")")) {
            body.substring(1, body.length - 1)
        } else {
            body
        }

        return ReadResponse(
            value = extracted,
            receivedBcc = receivedBcc,
            computedBcc = computedBcc,
            bccValid = true,
            rawBytes = frameSlice,
        )
    }

    fun toHex(bytes: ByteArray): String =
        bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    fun fromHex(hex: String): ByteArray {
        val tokens = hex.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return ByteArray(tokens.size) { idx -> tokens[idx].toInt(16).toByte() }
    }
}
