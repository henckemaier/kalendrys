package com.kalendrys.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O texto do peso (v1.13.0, ADR-0005 14.8, item 1) contra um oráculo independente e contra formatos
 * estranhos: a conta do oráculo é em inteiros, montando o texto à mão, sem o caminho do [WeightText].
 */
class WeightTextExtrasTest {

    /** O texto escrito com a parte inteira [int], as casas [frac] (vazio = sem separador) e o resto [suffix]. */
    private fun written(int: Long, frac: String, sep: Char, suffix: String): String =
        int.toString() + (if (frac.isEmpty()) "" else "$sep$frac") + suffix

    /** O que se espera de somar [delta]: a conta em inteiros (número vezes 10 elevado às casas). */
    private fun expected(int: Long, frac: String, sep: Char, suffix: String, delta: Int): String {
        var pow = 1L
        repeat(frac.length) { pow *= 10 }
        val value = int * pow + (if (frac.isEmpty()) 0L else frac.toLong())
        val next = value + delta * pow
        if (next < 0 || next > 999 * pow) return written(int, frac, sep, suffix)
        val fraction = (next % pow).toString().padStart(frac.length, '0')
        return written(next / pow, if (frac.isEmpty()) "" else fraction, sep, suffix)
    }

    private val ints = listOf(0L, 1L, 2L, 9L, 10L, 19L, 20L, 99L, 100L, 500L, 998L, 999L, 1000L, 1001L, 5000L)
    private val fracs = listOf("", "0", "5", "9", "00", "25", "50", "99", "125")
    private val suffixes = listOf("", "kg", " kg", "  kg", " lb", "KG", " quilos", "\tkg")

    @Test
    fun `grade de numeros, casas, separadores e unidades - mesmo formato, conta exata e limites de 0 a 999`() {
        var checked = 0
        for (int in ints) for (frac in fracs) for (sep in listOf(',', '.')) for (suffix in suffixes) {
            if (frac.isEmpty() && sep == '.') continue // sem casas o separador não aparece: um caso só
            val text = written(int, frac, sep, suffix)
            assertTrue("[$text] é numérico", WeightText.isNumeric(text))
            for (delta in listOf(-1, +1)) {
                assertEquals("[$text] ${if (delta > 0) "+" else "-"}1", expected(int, frac, sep, suffix, delta), WeightText.step(text, delta))
            }
            val number = written(int, frac, sep, "")
            assertEquals("[$text] número e unidade", number to suffix.trim(), WeightText.split(text))
            checked++
        }
        assertTrue("a grade rodou ($checked)", checked > 1_500)
    }

    @Test
    fun `mais um e menos um voltam ao mesmo texto quando nao bate no limite`() {
        for (int in listOf(0L, 1L, 20L, 500L, 997L)) for (frac in fracs) for (suffix in suffixes) {
            val text = written(int, frac, ',', suffix)
            val up = WeightText.step(text, +1)!!
            assertEquals("[$text] +1 -1", text, WeightText.step(up, -1))
            assertEquals("[$text] a unidade não muda", WeightText.split(text)!!.second, WeightText.split(up)!!.second)
        }
    }

    @Test
    fun `de 0 a 999 de um em um, e de volta - nenhum passo se perde e o limite segura`() {
        var text = "0 kg"
        repeat(999) { text = WeightText.step(text, +1)!! }
        assertEquals("999 kg", text)
        assertEquals("no limite fica igual", "999 kg", WeightText.step(text, +1))
        repeat(999) { text = WeightText.step(text, -1)!! }
        assertEquals("0 kg", text)
        assertEquals("0 kg", WeightText.step(text, -1))
    }

    @Test
    fun `decimal - dez passos sobre 0,1 dao 10,1 exatos (sem ponto flutuante)`() {
        var text = "0,1"
        repeat(10) { text = WeightText.step(text, +1)!! }
        assertEquals("10,1", text)
        var dot = "0.3 kg"
        repeat(3) { dot = WeightText.step(dot, +1)!! }
        assertEquals("3.3 kg", dot)
    }

    @Test
    fun `zeros a esquerda, zero com casas e passos maiores que um`() {
        assertEquals("6", WeightText.step("05", +1))
        assertEquals("6 kg", WeightText.step("007 kg", -1))
        assertEquals("no limite o texto volta como foi escrito", "000", WeightText.step("000", -1))
        assertEquals("1", WeightText.step("000", +1))
        assertEquals("0,00 kg", WeightText.step("0,00 kg", -1))
        assertEquals("1,00 kg", WeightText.step("0,00 kg", +1))
        assertEquals("0,5 kg", WeightText.step("0,5 kg", -1))
        assertEquals("998,5", WeightText.step("999,5", -1))
        assertEquals("999,5", WeightText.step("999,5", +1))

        assertEquals("0 kg", WeightText.step("5 kg", -5))
        assertEquals("passo que sairia da faixa não anda nada", "5 kg", WeightText.step("5 kg", -6))
        assertEquals("999 kg", WeightText.step("5 kg", 994))
        assertEquals("5 kg", WeightText.step("5 kg", 995))
        assertEquals("5 kg", WeightText.step("5 kg", Int.MAX_VALUE))
        assertEquals("5 kg", WeightText.step("5 kg", Int.MIN_VALUE))
        assertEquals("5", WeightText.step("5", 0))
    }

    @Test
    fun `numero enorme e muitas casas nao quebram`() {
        val huge = "999999999999999999999999999999 kg"
        assertTrue(WeightText.isNumeric(huge))
        assertEquals(huge, WeightText.step(huge, +1))
        assertEquals(huge, WeightText.step(huge, -1))
        assertEquals("999999999999999999999999999999" to "kg", WeightText.split(huge))

        val fine = "1,0000000000000000000001 kg"
        assertEquals("2,0000000000000000000001 kg", WeightText.step(fine, +1))
        assertEquals("0,0000000000000000000001 kg", WeightText.step(fine, -1))
    }

    @Test
    fun `acima de 999 o mais nunca anda, e o menos so quando o resultado cabe`() {
        assertEquals("999 kg", WeightText.step("1000 kg", -1))
        assertEquals("1000 kg", WeightText.step("1000 kg", +1))
        assertEquals("1001 kg", WeightText.step("1001 kg", -1))
        assertEquals("1000,5", WeightText.step("1000,5", -1))
    }

    @Test
    fun `formatos estranhos nao sao numero - sem passo e sem divisao`() {
        val weird = listOf(
            null, "", " ", "\t", "kg", "corporal", "banda", "2x10 kg", "20 kg cada", "20-25 kg", "-5", "+5", "−5 kg",
            "20,5,5", "20..5", "20,", "20.", "20, kg", ",5", ".5", "20 ,5", "20, 5", "1e3", "0x10", "1_000", "1.000,5", "1,000.5",
            "20 kg.", "20kg/lado", "20 k g", "20 kg 5", "20 kg!", "20%", "12:30", "NaN", "Infinity", "5½",
            // Algarismos que não são os de 0 a 9: árabe-índicos e de largura inteira.
            "٢٠", "２０ kg", "20٢",
        )
        for (text in weird) {
            assertFalse("[$text] não é numérico", WeightText.isNumeric(text))
            assertNull("[$text] não tem passo", WeightText.step(text, +1))
            assertNull("[$text] não tem passo", WeightText.step(text, -1))
            assertNull("[$text] não tem divisão", WeightText.split(text))
        }
    }

    @Test
    fun `espacos nas pontas - o passo devolve o aparado e o limite tambem`() {
        assertEquals("21 kg", WeightText.step("   20 kg  ", +1))
        assertEquals("0 kg", WeightText.step("  0 kg ", -1))
        assertEquals("999", WeightText.step("\t999\t", +1))
        assertEquals("12,5" to "kg", WeightText.split("  12,5 kg  "))
    }
}
