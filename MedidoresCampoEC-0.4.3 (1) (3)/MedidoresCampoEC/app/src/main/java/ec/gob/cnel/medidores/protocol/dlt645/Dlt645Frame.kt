package ec.gob.cnel.medidores.protocol.dlt645

/**
 * Envoltorio DL/T645 para familia STAR (Sección 2.2):
 * 68 | dirección 6 bytes (dígitos del ID en orden inverso) | 68 | 1F | longitud | datos + 0x33 | suma módulo 256 | 16
 *
 * Estado: Pendiente de implementar y verificar en hardware (Fase 4).
 * En Fase 1 y 2 solo se soporta lectura IEC 62056-21 Modo C.
 */
object Dlt645Frame {
    const val PHASE_4_PENDING = true
}
