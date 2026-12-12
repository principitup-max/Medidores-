package ec.gob.cnel.medidores.protocol.iec62056

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BrandClassifierTest {

    @Test
    fun `clasifica JNM con espacios iniciales de la respuesta recibida`() {
        val bytes = "  /JNM6 JN109F1V1.06\r\n".toByteArray(Charsets.US_ASCII)
        val result = BrandClassifier.classifyBytes(bytes)

        assertEquals(BrandClassifier.Brand.JIANAN, result.brand)
        assertEquals(6, result.jnmSubtype?.code)
    }

    @Test
    fun `clasifica prefijos de marca segun tabla 2_3`() {
        assertEquals(BrandClassifier.Brand.NINGBO, BrandClassifier.classifyLine("/JNM109F-V1").brand)
        assertEquals(BrandClassifier.Brand.XLE, BrandClassifier.classifyLine("/XLE5DDS311-7V4.1").brand)
        assertEquals(BrandClassifier.Brand.SUNRISE, BrandClassifier.classifyLine("/SUN5ABC").brand)
        assertEquals(BrandClassifier.Brand.WASION, BrandClassifier.classifyLine("/WSE5M100").brand)
        assertEquals(BrandClassifier.Brand.SANXING, BrandClassifier.classifyLine("/AUX5SX100").brand)
        assertEquals(BrandClassifier.Brand.UNKNOWN, BrandClassifier.classifyBytes(byteArrayOf(0x15)).brand)
        assertEquals(BrandClassifier.Brand.UNKNOWN, BrandClassifier.classifyLine("/ZZZ123").brand)
    }

    @Test
    fun `NAK no se usa como identificador unico de fabricante`() {
        val result = BrandClassifier.classifyBytes(byteArrayOf(Iec21.NAK))
        assertEquals(BrandClassifier.Brand.UNKNOWN, result.brand)
        assertEquals("Respuesta NAK (0x15): no identifica de forma única al fabricante.", result.note)
    }

    @Test
    fun `identifica JN109 JNZN sin reclasificar JNM generico`() {
        val jn109 = BrandClassifier.classifyLine("/JNM6 JN109CV1.04")
        assertEquals(BrandClassifier.Brand.JIANAN, jn109.brand)
        assertEquals(BrandClassifier.Brand.JIANAN, BrandClassifier.fromReference("JNZN"))
        assertEquals(BrandClassifier.Brand.NINGBO, BrandClassifier.classifyLine("/JNM6 NINGBO109").brand)
    }

    @Test
    fun `reconoce STAR y STAR34 declarados en Excel`() {
        assertEquals(BrandClassifier.Brand.STAR, BrandClassifier.fromReference("STAR"))
        assertEquals(BrandClassifier.Brand.STAR34, BrandClassifier.fromReference("STAR34"))
    }
}
