package ec.gob.cnel.medidores.protocol.catalog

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
    val defaultXileSelection: List<ObisEntry> = listOf(
        ObisEntry("1.8.0", "Energía activa total (+A)", "kWh", "XILE"),
        ObisEntry("00030000", "Energía reactiva total", "kvarh", "XILE"),
        ObisEntry("1.6.0*0", "Demanda máxima", "kW", "XILE"),
        ObisEntry("02010100", "Voltaje fase L1", "V", "XILE"),
        ObisEntry("02020100", "Corriente fase L1", "A", "XILE"),
        ObisEntry("08900001", "Registro de facturación (solo lectura)", "N/A", "XILE", readOnly = true),
    )


    /** Registros confirmados en el catálogo NBJN para NINGBO. */
    val ningboSelection: List<ObisEntry> = listOf(
        ObisEntry("1.8.0", "Energía activa total (+A)", "kWh", "NINGBO"),
        ObisEntry("1.6.0*0", "Demanda máxima", "kW", "NINGBO"),
        ObisEntry("32.7", "Voltaje fase L1", "V", "NINGBO"),
        ObisEntry("52.7", "Voltaje fase L2", "V", "NINGBO"),
        ObisEntry("72.7", "Voltaje fase L3", "V", "NINGBO"),
        ObisEntry("31.7", "Corriente fase L1", "A", "NINGBO"),
        ObisEntry("51.7", "Corriente fase L2", "A", "NINGBO"),
        ObisEntry("71.7", "Corriente fase L3", "A", "NINGBO"),
        ObisEntry("13.7.0", "Factor de potencia total", "", "NINGBO"),
        ObisEntry("14.7.0", "Frecuencia", "Hz", "NINGBO"),
        ObisEntry("15.7.0", "Potencia activa total", "kW", "NINGBO"),
    )

    /** Catálogo visible: conserva XILE y agrega los registros NINGBO para selección. */
    val defaultSelection: List<ObisEntry> =
        (defaultXileSelection + ningboSelection).distinctBy { it.obis }

    fun forBrand(brand: ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand): List<ObisEntry> =
        when (brand) {
            ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand.NINGBO -> ningboSelection
            ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand.XLE -> defaultXileSelection
            ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand.SUNRISE,
            ec.gob.cnel.medidores.protocol.iec62056.BrandClassifier.Brand.WASION -> listOf(
                ObisEntry("1.8.0", "Energía activa total (+A)", "kWh", brand.name),
            )
            else -> emptyList()
        }

    val clockEntries: List<ObisEntry> = listOf(
        ObisEntry("0.9.1", "Hora del medidor (HH:MM:SS)", "HH:MM:SS", "RELOJ", readOnly = false),
        ObisEntry("0.9.2", "Fecha del medidor (AA-MM-DD)", "AA-MM-DD", "RELOJ", readOnly = false),
    )
}
