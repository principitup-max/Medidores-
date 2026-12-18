package ec.gob.cnel.medidores.prologa.rf.domain

/**
 * Política de escritura de laboratorio.
 *
 * - `enabled` lo activa el usuario dentro de la app (frase ACTIVAR LAB). Vive solo en memoria.

 * - RESET_OBIS: registros con reset en la tabla del fabricante.
 *   El Multimarcas reinicia con contraseña (ResetToMeter_Password); esta app todavía no envía contraseña.
 *   CONFIRMAR el comando y la contraseña con la traza antes de usar en un medidor real.
 */
object LabPolicy {
    @Volatile
    var enabled: Boolean = false

    const val ACTIVATE_PHRASE = "ACTIVAR LAB"
    const val RESET_PHRASE = "RESET LAB"
    const val RESET_VALUE = "00000000"
    /** 1.8.0 "Electricity Reset" según la tabla Reset del fabricante. 1.6.0*0 no tiene reset ahí. */
    val RESET_OBIS: List<String> = listOf("1.8.0")
    val CLOCK_OBIS: Set<String> = setOf("0.9.1", "0.9.2")

    fun allowedWriteObis(): Set<String> =
        if (enabled) CLOCK_OBIS + RESET_OBIS else CLOCK_OBIS
}
