package ec.gob.cnel.medidores.prologa.rf.protocol.catalog

/**
 * Catálogo OBIS base basado en la Sección 2.4 (meters.mdb: XILE / JNMCNEL).
 * Nota: El orden completo y criterio de parada del bucle de catálogo siguen pendientes de confirmar.
 */
data class ObisEntry(
    val obis: String,
    val nameEs: String,
    val unit: String,
    val catalogFamily: String,
    val readOnly: Boolean = true,
)

object ObisCatalog {
    /** Lectura operativa rápida: únicamente energía activa total. */
    val quickReadSelection: List<ObisEntry> = listOf(
        ObisEntry("1.8.0", "Energía activa total (+A)", "kWh", "LECTURA_RAPIDA"),
    )

    val defaultXileSelection: List<ObisEntry> = listOf(
        ObisEntry("1.8.0", "Energía activa total (+A)", "kWh", "XILE"),
        ObisEntry("00030000", "Energía reactiva total", "kvarh", "XILE"),
        ObisEntry("1.6.0*0", "Demanda máxima", "kW", "XILE"),
        ObisEntry("02010100", "Voltaje fase L1", "V", "XILE"),
        ObisEntry("02020100", "Corriente fase L1", "A", "XILE"),
        ObisEntry("02010200", "Voltaje fase L2", "V", "XILE"),
        ObisEntry("02020200", "Corriente fase L2", "A", "XILE"),
        ObisEntry("02010300", "Voltaje fase L3", "V", "XILE"),
        ObisEntry("02020300", "Corriente fase L3", "A", "XILE"),
        ObisEntry("08900001", "Registro de facturación (solo lectura)", "N/A", "XILE", readOnly = true),
    )

    val clockEntries: List<ObisEntry> = listOf(
        ObisEntry("0.9.1", "Hora del medidor (HH:MM:SS)", "HH:MM:SS", "RELOJ", readOnly = false),
        ObisEntry("0.9.2", "Fecha del medidor (AA-MM-DD)", "AA-MM-DD", "RELOJ", readOnly = false),
    )
}
