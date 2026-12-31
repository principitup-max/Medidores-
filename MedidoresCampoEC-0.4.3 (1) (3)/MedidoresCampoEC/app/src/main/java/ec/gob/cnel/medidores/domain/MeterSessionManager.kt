package ec.gob.cnel.medidores.domain

import ec.gob.cnel.medidores.protocol.catalog.BrandProfiles
import ec.gob.cnel.medidores.protocol.catalog.ObisEntry
import ec.gob.cnel.medidores.protocol.iec62056.Iec21
import ec.gob.cnel.medidores.protocol.jn106.ManufacturerCommand
import ec.gob.cnel.medidores.protocol.jn106.StarProtocol
import ec.gob.cnel.medidores.protocol.jn106.StarResponseParser
import ec.gob.cnel.medidores.protocol.sanxing.SanxingProtocol
import ec.gob.cnel.medidores.transport.Jn106Transport
import ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier
import ec.gob.cnel.medidores.transport.SerialConfig
import ec.gob.cnel.medidores.transport.Transport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

data class HexLogFrame(
    val direction: String, // TX | RX | INFO | ERROR
    val hex: String,
    val ascii: String,
    val detail: String,
    val timestampMs: Long = System.currentTimeMillis(),
)

sealed interface ReadSessionEvent {
    data class Identified(val info: Iec21.IdentificationResponse) : ReadSessionEvent
    data class ObisProgress(
        val index: Int,
        val total: Int,
        val entry: ObisEntry,
        val value: String,
        val bccValid: Boolean,
    ) : ReadSessionEvent
    data class FrameLogged(val frame: HexLogFrame) : ReadSessionEvent
    data object Closed : ReadSessionEvent
    data class Failed(val reason: String) : ReadSessionEvent
}

data class WriteOutcome(
    val obis: String,
    val backupValue: String,
    val newValue: String,
    val rereadValue: String,
    val ackReceived: Boolean,
    val verified: Boolean,
    val restored: Boolean,
    val frames: List<HexLogFrame>,
)

/**
 * Orquestador de sesiones IEC 62056-21 Modo C.
 * - Lectura con reintentos por trama y errores por OBIS (no tumba el lote entero).
 * - Escritura verificada: respaldo, W1, relectura, y restauración automática si no verifica.
 * - Reset de laboratorio: sólo con LabPolicy.enabled, OBIS en lista blanca y frase de confirmación.
 */
class MeterSessionManager(
    private val transport: Transport,
) {

    fun runIdentificationAndRead(
        meterId: String,
        obisList: List<ObisEntry>,
        config: SerialConfig = SerialConfig(),
        expectedBrand: BrandClassifier.Brand? = null,
        expectedBrandReference: String? = null,
    ): Flow<ReadSessionEvent> = flow {
        try {
            // Never send a manufacturer command or a generic IEC request for a brand
            // whose read protocol has not been implemented and validated in this APK.
            if (expectedBrand != null &&
                expectedBrand != BrandClassifier.Brand.UNKNOWN &&
                BrandProfiles.of(expectedBrand) == null
            ) {
                throw IllegalStateException(
                    "La marca ${expectedBrand.label} está identificada en el catálogo, " +
                        "pero su protocolo de lectura aún no está implementado y validado. " +
                        "No se abrió el puerto ni se enviaron comandos. Se requiere una captura " +
                        "TX/RX del programa NBJN original para portar esta familia."
                )
            }
            // 19200 8N1 permanece como perfil inicial; 7E1 queda disponible para pruebas específicas de antena.
            transport.open(config)
            val parityDescription = when (config.parity) {
                1 -> "O"
                2 -> "E"
                else -> "N"
            }
            val serialDescription = "${config.baudRate} ${config.dataBits}${parityDescription}${config.stopBits}"
            emit(ReadSessionEvent.FrameLogged(HexLogFrame("INFO", "", "", "Transporte abierto ($serialDescription)")))

            // The desktop configures the JN106 manufacturer before the meter session.
            val sanxingOriginalAntenna = expectedBrand == BrandClassifier.Brand.SANXING &&
                config.baudRate == 19200 && config.dataBits == 7 && config.parity == 2 && config.stopBits == 1

            // La captura del software original Sanxing no configura AT+manufacturer:
            // inicia directamente con el preámbulo 7F y la identificación AUX.
            if (!sanxingOriginalAntenna && transport is Jn106Transport && expectedBrand != null && expectedBrand != BrandClassifier.Brand.UNKNOWN) {
                val manufacturerTx = ManufacturerCommand.forBrand(expectedBrand, expectedBrandReference)
                if (manufacturerTx != null) {
                    transport.write(manufacturerTx)
                    val wireTx = transport.encodeForLog(manufacturerTx)
                    emit(ReadSessionEvent.FrameLogged(HexLogFrame("TX", Iec21.toHex(wireTx), printable(wireTx), "Configurar fabricante JN106: ${expectedBrandReference ?: expectedBrand.label}")))
                    var manufacturerRx = ByteArray(0)
                    if (expectedBrand == BrandClassifier.Brand.SANXING) {
                        for (attempt in 0 until 5) {
                            val chunk = transport.read(if (attempt == 0) minOf(config.timeoutMs, 2000L) else 250L, 256)
                            if (chunk.isNotEmpty()) manufacturerRx += chunk
                            if (manufacturerRx.toString(Charsets.US_ASCII).contains("at+manufacturer=ok", ignoreCase = true)) break
                        }
                    } else {
                        manufacturerRx = transport.read(minOf(config.timeoutMs, 2000L), 256)
                    }
                    emit(ReadSessionEvent.FrameLogged(HexLogFrame(if (manufacturerRx.isEmpty()) "INFO" else "RX", Iec21.toHex(manufacturerRx), printable(manufacturerRx), if (manufacturerRx.isEmpty()) "Sin respuesta de confirmación a AT+manufacturer; se continúa con identificación" else "Respuesta a configuración de fabricante JN106")))
                }
            }

            // STAR/STAR34 use the dedicated frame from the desktop STARRead routine,
            // not the IEC identification handshake. Capture raw replies for protocol validation.
            if (expectedBrand == BrandClassifier.Brand.STAR || expectedBrand == BrandClassifier.Brand.STAR34) {
                if (transport !is Jn106Transport) {
                    throw IllegalStateException("STAR/STAR34 requiere la antena NBJN JN106 por USB.")
                }
                val starEntries = BrandProfiles.entriesFor(expectedBrand, obisList)
                if (starEntries.isEmpty()) {
                    throw IllegalStateException("El catálogo ${expectedBrand.label} no tiene registros seleccionados para probar.")
                }
                emit(ReadSessionEvent.FrameLogged(HexLogFrame("INFO", "", "", "Protocolo ${expectedBrand.label} directo: sin handshake IEC. Se capturarán respuestas binarias sin convertirlas aún en lecturas.")))
                var responseCount = 0
                var receivedBytes = 0
                for ((index, entry) in starEntries.withIndex()) {
                    val request = StarProtocol.buildReadFrame(meterId, entry.obis)
                    transport.write(request)
                    val wireTx = transport.encodeForLog(request)
                    emit(ReadSessionEvent.FrameLogged(HexLogFrame("TX", Iec21.toHex(wireTx), printable(wireTx), "STAR ${index + 1}/${starEntries.size} · OBIS ${entry.obis} · ${entry.nameEs}")))
                    val response = transport.read(config.timeoutMs, 2048)
                    if (response.isEmpty()) {
                        emit(ReadSessionEvent.FrameLogged(HexLogFrame("INFO", "", "", "STAR ${entry.obis}: sin respuesta dentro de ${config.timeoutMs} ms")))
                    } else {
                        responseCount++
                        receivedBytes += response.size
                        val accumulator = StarResponseParser.Accumulator()
                        var completeFrames = accumulator.append(response)
                        var extraReads = 0
                        while (completeFrames.isEmpty() && extraReads < 8) {
                            val more = transport.read(250L, 2048)
                            if (more.isEmpty()) break
                            receivedBytes += more.size
                            emit(ReadSessionEvent.FrameLogged(HexLogFrame("RX", Iec21.toHex(more), printable(more), "Continuación de respuesta STAR ${entry.obis}")))
                            completeFrames = accumulator.append(more)
                            extraReads++
                        }
                        emit(ReadSessionEvent.FrameLogged(HexLogFrame("RX", Iec21.toHex(response), printable(response), "Respuesta binaria STAR ${entry.obis} (${response.size} bytes)")))
                        if (completeFrames.isEmpty()) {
                            emit(ReadSessionEvent.FrameLogged(HexLogFrame("INFO", "", "", "STAR ${entry.obis}: respuesta incompleta o formato distinto al esperado")))
                        } else {
                            completeFrames.forEach { frame ->
                                val reading = StarResponseParser.parseRegisterFrame(frame)
                                if (reading != null && reading.obis == entry.obis) {
                                    emit(ReadSessionEvent.ObisProgress(index + 1, starEntries.size, entry, reading.value, reading.checksumValid))
                                    emit(ReadSessionEvent.FrameLogged(HexLogFrame("INFO", "", "", "STAR ${entry.obis}: valor ${reading.value}; checksum ${if (reading.checksumValid) "válido" else "no coincide"}")))
                                } else {
                                    emit(ReadSessionEvent.FrameLogged(HexLogFrame("INFO", "", "", "STAR ${entry.obis}: trama completa, pero no se pudo asociar OBIS/valor")))
                                }
                            }
                        }
                    }
                }
                emit(ReadSessionEvent.FrameLogged(HexLogFrame("INFO", "", "", "Lectura STAR terminada: ${starEntries.size} consultas, $responseCount respuestas, $receivedBytes bytes RX.")))
                emit(ReadSessionEvent.Closed)
                return@flow
            }

            if (expectedBrand == BrandClassifier.Brand.SANXING) {
                val idFrames = mutableListOf<HexLogFrame>()
                val identification = identifySanxing(meterId, config) { idFrames.add(it) }
                idFrames.forEach { emit(ReadSessionEvent.FrameLogged(it)) }
                emit(ReadSessionEvent.Identified(identification))
                if (identification.brandClassification.brand != BrandClassifier.Brand.SANXING) {
                    throw IllegalStateException(
                        "Se seleccionó SANXING, pero el medidor respondió \${identification.rawLine}.",
                    )
                }
                val selected = BrandProfiles.entriesFor(BrandClassifier.Brand.SANXING, obisList)
                    .singleOrNull { it.obis == "1.8.0" }
                    ?: throw IllegalStateException("SANXING: no se encontró la selección rápida 1.8.0.")
                val readFrames = mutableListOf<HexLogFrame>()
                val reading = readSanxingQuickEnergy(config) { readFrames.add(it) }
                readFrames.forEach { emit(ReadSessionEvent.FrameLogged(it)) }
                emit(ReadSessionEvent.ObisProgress(1, 1, selected, reading.value, true))
                emit(ReadSessionEvent.FrameLogged(HexLogFrame(
                    "INFO", "", "", "SANXING 1.8.0: valor ${reading.value}; BCC válido.",
                )))
                emit(ReadSessionEvent.Closed)
                return@flow
            }

            val idFrames = mutableListOf<HexLogFrame>()
            val identification = runCatching { identify(meterId, config, expectedBrand) { idFrames.add(it) } }
            idFrames.forEach { emit(ReadSessionEvent.FrameLogged(it)) }
            val identified = identification.getOrThrow()
            val detectedBrand = identified.brandClassification.brand
            emit(ReadSessionEvent.Identified(identified))

            // NINGBO y JIANAN son alias de la misma familia JNM/JNZN en este proyecto.
            // La respuesta /JNM puede identificar el mismo equipo con cualquiera de los dos nombres;
            // no debe bloquearse una lectura válida por esa diferencia de etiqueta.
            val sameJnmFamily = setOf(expectedBrand, detectedBrand).containsAll(
                setOf(BrandClassifier.Brand.NINGBO, BrandClassifier.Brand.JIANAN),
            )
            if (expectedBrand != null && expectedBrand != detectedBrand && !sameJnmFamily) {
                val detail = if (detectedBrand == BrandClassifier.Brand.UNKNOWN) {
                    "La marca declarada es ${expectedBrand.label}, pero el medidor no devolvió una identificación reconocida."
                } else {
                    "Marca declarada: ${expectedBrand.label}; marca detectada: ${detectedBrand.label}."
                }
                throw IllegalStateException("$detail Lectura detenida por discrepancia.")
            }
            if (detectedBrand == BrandClassifier.Brand.UNKNOWN) {
                throw IllegalStateException("No se pudo identificar la marca del medidor. Se detuvo la lectura para evitar usar un protocolo incorrecto. Revisa la antena y exporta el PCAP.")
            }
            if (BrandProfiles.of(detectedBrand) == null) {
                throw IllegalStateException("Marca ${detectedBrand.label} detectada, pero su protocolo de lectura todavía no está validado en esta APK. No se enviaron consultas OBIS.")
            }

            // Trama ACK de modo C tras identificar (traza Multimarcas: XLE y NINGBO).
            val profile = BrandProfiles.of(identified.brandClassification.brand)
            if (profile?.needsModeAck == true) {
                val ackFrames = mutableListOf<HexLogFrame>()
                runCatching {
                    sendAndRead(Iec21.MODE_C_ACK, "ACK modo C (0 6 1)", config, 256, 1, { ackFrames.add(it) }) { true }
                }
                ackFrames.forEach { emit(ReadSessionEvent.FrameLogged(it)) }
            }

            val selectedEntries = BrandProfiles.entriesFor(detectedBrand, obisList)
            if (selectedEntries.isEmpty()) {
                throw IllegalStateException("El catálogo de \${detectedBrand.label} no contiene equivalencias para los registros seleccionados. No se enviaron consultas.")
            }
            val total = selectedEntries.size
            for ((idx, entry) in selectedEntries.withIndex()) {
                val frames = mutableListOf<HexLogFrame>()
                val result = runCatching { readObis(entry.obis, config) { frames.add(it) } }
                frames.forEach { emit(ReadSessionEvent.FrameLogged(it)) }
                result.exceptionOrNull()?.let { if (it is CancellationException) throw it }

                val parsed = result.getOrNull()
                if (parsed != null) {
                    emit(ReadSessionEvent.ObisProgress(idx + 1, total, entry, parsed.value, parsed.bccValid))
                } else {
                    val reason = result.exceptionOrNull()?.message ?: "error desconocido"
                    emit(ReadSessionEvent.FrameLogged(HexLogFrame("ERROR", "", "", "OBIS ${entry.obis}: $reason")))
                    emit(ReadSessionEvent.ObisProgress(idx + 1, total, entry, "ERROR: $reason", false))
                }
            }

            val b0 = Iec21.buildCloseCommand()
            transport.write(b0)
            val wireB0 = transport.encodeForLog(b0)
            emit(ReadSessionEvent.FrameLogged(HexLogFrame("TX", Iec21.toHex(wireB0), printable(wireB0), "Cierre de sesión IEC 62056-21")))
            emit(ReadSessionEvent.Closed)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            emit(ReadSessionEvent.FrameLogged(HexLogFrame("ERROR", "", "", ex.message ?: "Error de lectura")))
            emit(ReadSessionEvent.Failed(ex.message ?: "Fallo en comunicación con el medidor"))
        } finally {
            runCatching { transport.close() }
        }
    }

    /** Escritura de reloj (0.9.1 / 0.9.2), siempre con confirmación explícita. */
    suspend fun runControlledClockWrite(
        meterId: String,
        obis: String,
        newValue: String,
        confirmed: Boolean,
        config: SerialConfig = SerialConfig(),
    ): WriteOutcome {
        require(Iec21.isApprovedWriteObis(obis)) {
            "Bloqueado por seguridad: solo se permite escribir reloj (0.9.1 / 0.9.2)."
        }
        require(confirmed) { "Se requiere confirmación explícita del operador." }
        return verifiedWrite(meterId, obis, newValue, Iec21.APPROVED_WRITE_OBIS, config)
    }

    /**
     * Reset a 0 de un registro de energía/demanda. SOLO laboratorio.
     * Doble candado: LabPolicy.enabled (build lab) y frase exacta RESET_PHRASE.
     */
    suspend fun runLabReset(
        meterId: String,
        obis: String,
        typedPhrase: String,
        password: String = "",
        config: SerialConfig = SerialConfig(),
    ): WriteOutcome {
        require(LabPolicy.enabled) { "Reset deshabilitado: esta compilación no es de laboratorio." }
        require(password.isEmpty()) {
            "La contraseña aún no se envía: falta confirmar en la traza cómo la pide el medidor. Déjala vacía por ahora."
        }
        require(LabPolicy.RESET_OBIS.contains(obis)) { "OBIS $obis no está en la lista de reset de laboratorio." }
        require(typedPhrase.trim() == LabPolicy.RESET_PHRASE) { "Frase de confirmación incorrecta." }
        return verifiedWrite(meterId, obis, LabPolicy.RESET_VALUE, LabPolicy.allowedWriteObis(), config)
    }

    /**
     * Secuencia común: identificación → ACK modo C (si aplica) → respaldo → W1 → relectura → restaurar si no verifica → B0.
     * Si algo falla antes de W1, no se escribe nada en el medidor.
     */
    private suspend fun verifiedWrite(
        meterId: String,
        obis: String,
        newValue: String,
        allowed: Set<String>,
        config: SerialConfig,
    ): WriteOutcome {
        require(allowed.contains(obis)) { "OBIS $obis no permitido para escritura." }
        val frames = mutableListOf<HexLogFrame>()
        val log: (HexLogFrame) -> Unit = { frames.add(it) }

        transport.open(config)
        try {
            val identified = identify(meterId, config, log = log)

            // Trama ACK de modo C tras identificar (XLE y NINGBO), igual que en lectura.
            if (BrandProfiles.of(identified.brandClassification.brand)?.needsModeAck == true) {
                runCatching {
                    sendAndRead(Iec21.MODE_C_ACK, "ACK modo C (0 6 1)", config, 256, 1, log) { true }
                }
            }

            // Respaldo previo. Sin respaldo válido no se escribe.
            val backupValue = readObis(obis, config, log).value

            // Validar formato antes de tocar el medidor.
            val writeTx = Iec21.buildWriteCommand(obis, newValue, allowed)

            // W1 con un solo intento: reintentar una escritura podría duplicarla.
            val ackBytes = runCatching {
                sendAndRead(writeTx, "W1 $obis($newValue)", config, 64, 1, log) { Iec21.isWriteAck(it) }
            }.getOrElse { ByteArray(0) }
            val ackOk = Iec21.isWriteAck(ackBytes)

            // Relectura obligatoria.
            val reread = runCatching { readObis(obis, config, log).value }.getOrElse { "" }
            val verified = ackOk && reread == newValue
            log(
                HexLogFrame(
                    if (verified) "RX" else "ERROR",
                    Iec21.toHex(ackBytes),
                    "(${reread})",
                    "Relectura ($reread) · ACK=${if (ackOk) "SÍ" else "NO"} · Coincide: ${if (verified) "SÍ" else "NO"}",
                ),
            )

            // Si no verificó, restaurar el respaldo.
            var restored = false
            var finalValue = reread
            if (!verified) {
                runCatching {
                    val restoreTx = Iec21.buildRawWrite(obis, backupValue, allowed)
                    val restoreAck = sendAndRead(restoreTx, "W1 $obis($backupValue) restauración", config, 64, 1, log) {
                        Iec21.isWriteAck(it)
                    }
                    val check = readObis(obis, config, log).value
                    finalValue = check
                    restored = Iec21.isWriteAck(restoreAck) && check == backupValue
                }.onFailure {
                    log(HexLogFrame("ERROR", "", "", "Restauración fallida: ${it.message}"))
                }
            }

            // Cierre de sesión siempre que sea posible.
            val b0 = Iec21.buildCloseCommand()
            runCatching { transport.write(b0) }
            val wireB0 = transport.encodeForLog(b0)
            log(HexLogFrame("TX", Iec21.toHex(wireB0), printable(wireB0), "Cierre sesión"))

            return WriteOutcome(
                obis = obis,
                backupValue = backupValue,
                newValue = newValue,
                rereadValue = finalValue,
                ackReceived = ackOk,
                verified = verified,
                restored = restored,
                frames = frames.toList(),
            )
        } finally {
            runCatching { transport.close() }
        }
    }

    private suspend fun identifySanxing(
        meterId: String,
        config: SerialConfig,
        log: (HexLogFrame) -> Unit,
    ): Iec21.IdentificationResponse {
        val cleanId = meterId.trim()
        require(cleanId.isNotEmpty() && cleanId.all { it.isDigit() }) {
            "SANXING requiere el número de medidor de ocho o más dígitos."
        }
        val originalAntenna = config.baudRate == 19200 &&
            config.dataBits == 7 && config.parity == 2 && config.stopBits == 1
        if (originalAntenna) {
            // Captura Windows 31/12: wake-up y solicitud dirigida al medidor.
            val wake = byteArrayOf(0x7F)
            transport.write(wake)
            log(HexLogFrame("TX", Iec21.toHex(wake), printable(wake), "SANXING original: wake-up 7F"))
            val originalHandshake = byteArrayOf(0x7F, 0x7F, 0x7F) +
                "/?$cleanId!\r\n".toByteArray(Charsets.US_ASCII)
            transport.write(originalHandshake)
            log(HexLogFrame("TX", Iec21.toHex(originalHandshake), printable(originalHandshake), "SANXING original: identificación dirigida"))
        } else {
            // Se conserva intacto el protocolo Sanxing anterior para la antena Multimarcas.
            val slash = byteArrayOf('/'.code.toByte())
            val request = "?$cleanId!\r\n".toByteArray(Charsets.US_ASCII)
            transport.write(slash)
            log(HexLogFrame("TX", Iec21.toHex(slash), printable(slash), "SANXING anterior: prefijo de identificación /"))
            transport.write(request)
            log(HexLogFrame("TX", Iec21.toHex(request), printable(request), "SANXING anterior: identificación ?ID!"))
        }

        var received = ByteArray(0)
        repeat(config.retries.coerceAtLeast(1) + 5) { attempt ->
            val chunk = transport.read(if (attempt == 0) config.timeoutMs else 300L, 256)
            if (chunk.isNotEmpty()) {
                received += chunk
                log(HexLogFrame("RX", Iec21.toHex(chunk), printable(chunk), "SANXING: respuesta de identificación"))
            }
            val slashIndex = received.indexOf('/'.code.toByte())
            if (slashIndex >= 0 && received.copyOfRange(slashIndex, received.size).contains(Iec21.LF)) {
                val line = received.copyOfRange(slashIndex, received.size)
                return Iec21.parseIdentificationResponse(line)
            }
        }
        throw IllegalStateException("SANXING no respondió a la identificación /?ID!.")
    }

    private suspend fun readSanxingQuickEnergy(
        config: SerialConfig,
        log: (HexLogFrame) -> Unit,
    ): SanxingProtocol.ReadValue {
        val originalAntenna = config.baudRate == 19200 &&
            config.dataBits == 7 && config.parity == 2 && config.stopBits == 1
        if (originalAntenna) kotlinx.coroutines.delay(200)
        val ack = byteArrayOf(Iec21.ACK)
        transport.write(ack)
        log(HexLogFrame("TX", Iec21.toHex(ack), printable(ack), "SANXING: ACK de identificación"))
        val mode = "061\r\n".toByteArray(Charsets.US_ASCII)
        transport.write(mode)
        log(HexLogFrame("TX", Iec21.toHex(mode), printable(mode), "SANXING: selección de modo 061"))

        var challengeBytes = ByteArray(0)
        var challenge: String? = null
        for (attempt in 0 until 10) {
            val chunk = transport.read(if (attempt == 0) config.timeoutMs else 350L, 512)
            if (chunk.isNotEmpty()) {
                challengeBytes += chunk
                log(HexLogFrame("RX", Iec21.toHex(chunk), printable(chunk), "SANXING: reto P0"))
                challenge = SanxingProtocol.parseChallenge(challengeBytes)
            }
            if (challenge != null) break
        }
        val p0 = challenge ?: throw IllegalStateException("SANXING no entregó un reto P0 válido.")
        val p2 = SanxingProtocol.buildP2Frame(p0)
        if (originalAntenna) kotlinx.coroutines.delay(200)
        transport.write(p2)
        log(HexLogFrame("TX", Iec21.toHex(p2), printable(p2), "SANXING: respuesta P2 calculada"))

        var authenticated = false
        for (attempt in 0 until 8) {
            val chunk = transport.read(if (attempt == 0) config.timeoutMs else 300L, 256)
            if (chunk.isNotEmpty()) {
                log(HexLogFrame("RX", Iec21.toHex(chunk), printable(chunk), "SANXING: confirmación P2"))
                if (chunk.any { it == Iec21.ACK }) authenticated = true
            }
            if (authenticated) break
        }
        if (!authenticated) throw IllegalStateException("SANXING no confirmó la autenticación P2.")

        if (originalAntenna) kotlinx.coroutines.delay(200)
        val request = SanxingProtocol.buildReadFrame()
        transport.write(request)
        log(HexLogFrame("TX", Iec21.toHex(request), printable(request), "SANXING: lectura rápida energía activa total"))
        var responseBytes = ByteArray(0)
        repeat(10) { attempt ->
            val chunk = transport.read(if (attempt == 0) config.timeoutMs else 350L, 1024)
            if (chunk.isNotEmpty()) {
                responseBytes += chunk
                log(HexLogFrame("RX", Iec21.toHex(chunk), printable(chunk), "SANXING: respuesta R1 energía"))
                val parsed = runCatching { SanxingProtocol.parseReadValue(responseBytes) }.getOrNull()
                if (parsed != null) {
                    val close = Iec21.buildCloseCommand()
                    transport.write(close)
                    log(HexLogFrame("TX", Iec21.toHex(close), printable(close), "SANXING: cierre B0"))
                    return parsed
                }
            }
        }
        throw IllegalStateException("SANXING no devolvió un valor R1 válido para energía activa total.")
    }

    private suspend fun identify(
        meterId: String,
        config: SerialConfig,
        expectedBrand: BrandClassifier.Brand? = null,
        log: (HexLogFrame) -> Unit,
    ): Iec21.IdentificationResponse {
        val rx = sendAndRead(
            tx = if (expectedBrand == BrandClassifier.Brand.SANXING) {
                // La traza de escritorio AUX inicia con ?ID! (sin la barra IEC inicial).
                "?${meterId.trim()}!\r\n".toByteArray(Charsets.US_ASCII)
            } else Iec21.buildIdentificationRequest(meterId),
            label = "Identificación /?ID!",
            config = config,
            maxBytes = 256,
            attempts = config.retries,
            log = log,
            accept = { bytes -> runCatching { Iec21.parseIdentificationResponse(bytes) }.isSuccess },
        )
        return Iec21.parseIdentificationResponse(rx)
    }

    private suspend fun readObis(
        obis: String,
        config: SerialConfig,
        log: (HexLogFrame) -> Unit,
    ): Iec21.ReadResponse {
        val rx = sendAndRead(
            tx = Iec21.buildReadCommand(obis),
            label = "R1 $obis()",
            config = config,
            maxBytes = 512,
            attempts = config.retries,
            log = log,
            accept = { bytes -> runCatching { Iec21.parseReadResponse(bytes) }.isSuccess },
        )
        return Iec21.parseReadResponse(rx)
    }

    /** Envía y lee. Reintenta hasta `attempts` veces mientras `accept` no cumpla. */
    private suspend fun sendAndRead(
        tx: ByteArray,
        label: String,
        config: SerialConfig,
        maxBytes: Int,
        attempts: Int,
        log: (HexLogFrame) -> Unit,
        accept: (ByteArray) -> Boolean,
    ): ByteArray {
        var last = ByteArray(0)
        for (attempt in 1..attempts.coerceAtLeast(1)) {
            val attemptLabel = if (attempt == 1) label else "$label (reintento ${attempt - 1})"
            transport.write(tx)
            val wireTx = transport.encodeForLog(tx)
            log(HexLogFrame("TX", Iec21.toHex(wireTx), printable(wireTx), attemptLabel))
            val rx = transport.read(config.timeoutMs, maxBytes)
            log(HexLogFrame(if (rx.isEmpty()) "ERROR" else "RX", Iec21.toHex(rx), printable(rx), "Respuesta $label"))
            last = rx
            if (accept(rx)) return rx
        }
        return last
    }

    private fun printable(bytes: ByteArray): String = buildString {
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            append(if (c in 0x20..0x7E) c.toChar() else '.')
        }
    }
}
