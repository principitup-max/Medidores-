package ec.gob.cnel.medidores.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DownloadCsvTest {

    @Test
    fun `normaliza kwh quitando ceros a la izquierda`() {
        assertEquals("45821", DownloadCsv.normalizeKwh("00045821"))
        assertEquals("0", DownloadCsv.normalizeKwh("00000000"))
        assertEquals("12.5", DownloadCsv.normalizeKwh("12.5"))
    }

    @Test
    fun `build produce cabecera y una fila por medidor`() {
        val csv = DownloadCsv.build(
            listOf(DownloadRow("1002009425", "XLE", "00045821", 0L)),
        )
        val lines = csv.trimEnd().split("\n")
        assertEquals(DownloadCsv.HEADER, lines[0])
        assertEquals(2, lines.size)
        assert(lines[1].startsWith("1002009425;XLE;45821;")) { lines[1] }
    }
}
