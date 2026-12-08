package ec.gob.cnel.medidores.domain

import ec.gob.cnel.medidores.protocol.catalog.BrandProfiles
import ec.gob.cnel.medidores.protocol.catalog.ObisEntry
import ec.gob.cnel.medidores.protocol.catalog.ObisCatalog
import ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand
import ec.gob.cnel.medidores.protocol.iec62056.Iec21
import ec.gob.cnel.medidores.transport.SerialConfig
import ec.gob.cnel.medidores.transport.Transport
import java.io.ByteArrayOutputStream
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
    ): Flow<ReadSessionEvent> = flow {
        try {
            transport.open(config)
            emit(ReadSessionEvent.FrameLogged(HexLogFrame("INFO", "", "", "Transporte abierto (${config.baudRate} 8N1)")))

            val idFrames = mutableListOf<HexLogFrame>()
            val identification = runCatching { identify(meterId, config) { idFrames.add(it) } }
            idFrames.forEach { emit(ReadSessionEvent.FrameLogged(it)) }
            val identified = identification.getOrThrow()
            emit(ReadSessionEvent.Identified(identified))

            val detectedBrand = identified.brandClassification.brand
            if (BrandProfiles.of(detectedBrand) == null) {
                val status = if (detectedBrand == Brand.UNKNOWN) "no fue identificada" else "fue reconocida, pero su protocolo está pendiente de validar"
                val reason = "Marca ${detectedBrand.label}: $status. No se enviarán lecturas OBIS hasta validar el protocolo con una traza real."
                emit(ReadSessionEvent.FrameLogged(HexLogFrame("ERROR", "", "", reason)))
                emit(ReadSessionEvent.Failed(reason))
                return@flow
            }

            // Se elige el catálogo DESPUÉS de identificar la marca; NINGBO no debe recibir OBIS XILE.
            val requestedObis = obisList.map { it.obis }.toSet()
            val effectiveObisList = ObisCatalog.forBrand(detectedBrand)
                .filter { requestedObis.contains(it.obis) }
            if (effectiveObisList.isEmpty()) {
                val reason = "No hay registros seleccionados compatibles con ${detectedBrand.label}."
                emit(ReadSessionEvent.FrameLogged(HexLogFrame("ERROR", "", "", reason)))
                emit(ReadSessionEvent.Failed(reason))
                return@flow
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

            val total = effectiveObisList.size
            for ((idx, entry) in effectiveObisList.withIndex()) {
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
            emit(ReadSessionEvent.FrameLogged(HexLogFrame("TX", Iec21.toHex(b0), "B0", "Cierre de sesión IEC 62056-21")))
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
            val identified = identify(meterId, config, log)
            val detectedBrand = identified.brandClassification.brand
            require(BrandProfiles.of(detectedBrand) != null) {
                "Escritura bloqueada: ${detectedBrand.label} no tiene un perfil de comunicación validado."
            }

            // Trama ACK de modo C tras identificar (XLE y NINGBO), igual que en lectura.
            if (BrandProfiles.of(detectedBrand)?.needsModeAck == true) {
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
            log(HexLogFrame("TX", Iec21.toHex(b0), "B0", "Cierre sesión"))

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

    private suspend fun identify(
        meterId: String,
        config: SerialConfig,
        log: (HexLogFrame) -> Unit,
    ): Iec21.IdentificationResponse {
        val rx = sendAndRead(
            tx = Iec21.buildIdentificationRequest(meterId),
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
            log(HexLogFrame("TX", Iec21.toHex(tx), printable(tx), attemptLabel))

            // USB-serial puede entregar una misma respuesta en varios fragmentos.
            // Se acumula hasta que el parser acepte una trama completa o venza el timeout.
            val response = ByteArrayOutputStream()
            val deadline = System.currentTimeMillis() + config.timeoutMs.coerceAtLeast(1L)
            var accepted = false
            while (response.size() < maxBytes) {
                val remainingMs = deadline - System.currentTimeMillis()
                if (remainingMs <= 0L) break
                val chunk = transport.read(remainingMs, maxBytes - response.size())
                if (chunk.isEmpty()) break

                response.write(chunk)
                log(
                    HexLogFrame(
                        "RX",
                        Iec21.toHex(chunk),
                        printable(chunk),
                        "Fragmento RX $label (${response.size()} bytes acumulados)",
                    ),
                )
                val candidate = response.toByteArray()
                if (accept(candidate)) {
                    accepted = true
                    break
                }
                // ACK/NAK son respuestas de control completas de un byte.
                // No esperar más datos después de un NAK: podrían pertenecer al siguiente R1.
                if (candidate.size == 1 &&
                    (candidate[0] == Iec21.ACK || candidate[0] == Iec21.NAK)
                ) {
                    break
                }
            }

            last = response.toByteArray()
            if (last.isEmpty()) {
                log(HexLogFrame("ERROR", "", "", "Timeout sin respuesta: $label"))
            }
            if (accepted) return last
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
