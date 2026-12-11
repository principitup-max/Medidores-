package ec.gob.cnel.medidores.protocol.jn106

/**
 * Primary STAR/STAR34 read registers extracted from the original database.mdb
 * tables STAR (148 rows) and STAR34 (154 rows).
 *
 * The desktop's STARRead receives the printable dotted OBIS field and converts
 * each ASCII character to a byte before adding 0x33 to the request payload.
 */
data class StarRegister(
    val obis: String,
    val clase: String,
    val nombreEn: String,
    val nombreEs: String,
)

object StarCatalog {
    val STAR: List<StarRegister> = listOf(
        StarRegister("0.2.0", "Billing12", "TIME", "TIME"),
        StarRegister("99.3.0", "Billing", "Accumulated active energy of the block", "Accumulated active energy of the block"),
        StarRegister("3.8.0", "Billing", "Total reactive energy of the block", "Total reactive energy of the block"),
        StarRegister("1.6.0", "Billing", "maximum active demand delivered", "maximum active demand delivered"),
        StarRegister("32.7.0", "Variable", "CurrentAVoltage", "CurrentAVoltage"),
        StarRegister("52.7.0", "Variable", "CurrentBVoltage", "CurrentBVoltage"),
        StarRegister("31.7.0", "Variable", "CurrentACurrent", "CurrentACurrent"),
        StarRegister("51.7.0", "Variable", "CurrentBCurrent", "CurrentBCurrent"),
    )

    val STAR34: List<StarRegister> = listOf(
        StarRegister("0.2.0", "Billing12", "TIME", "TIME"),
        StarRegister("99.3.0", "Billing", "Accumulated active energy of the block", "Accumulated active energy of the block"),
        StarRegister("3.8.0", "Billing", "Total reactive energy of the block", "Total reactive energy of the block"),
        StarRegister("1.6.0", "Billing", "maximum active demand delivered", "maximum active demand delivered"),
        StarRegister("32.7.0", "Variable", "CurrentAVoltage", "CurrentAVoltage"),
        StarRegister("52.7.0", "Variable", "CurrentBVoltage", "CurrentBVoltage"),
        StarRegister("72.7.0", "Variable", "CurrentCVoltage", "CurrentCVoltage"),
        StarRegister("31.7.0", "Variable", "CurrentACurrent", "CurrentACurrent"),
        StarRegister("51.7.0", "Variable", "CurrentBCurrent", "CurrentBCurrent"),
        StarRegister("71.7.0", "Variable", "CurrentCCurrent", "CurrentCCurrent"),
    )
}
