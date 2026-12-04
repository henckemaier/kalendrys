package com.kalendrys.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeightTextTest {

    private fun assertSteps(text: String, minus: String, plus: String) {
        assertTrue(text, WeightText.isNumeric(text))
        assertEquals("$text - 1", minus, WeightText.step(text, -1))
        assertEquals("$text + 1", plus, WeightText.step(text, +1))
    }

    @Test
    fun `inteiro sem unidade`() = assertSteps("20", minus = "19", plus = "21")

    @Test
    fun `unidade colada`() = assertSteps("20kg", minus = "19kg", plus = "21kg")

    @Test
    fun `unidade separada por espaco`() = assertSteps("20 kg", minus = "19 kg", plus = "21 kg")

    @Test
    fun `decimal com virgula guarda separador e casas`() = assertSteps("12,5 kg", minus = "11,5 kg", plus = "13,5 kg")

    @Test
    fun `decimal com ponto guarda separador e casas`() = assertSteps("12.5kg", minus = "11.5kg", plus = "13.5kg")

    @Test
    fun `duas casas continuam duas casas`() = assertSteps("7,50 kg", minus = "6,50 kg", plus = "8,50 kg")

    @Test
    fun `libras`() = assertSteps("45 lb", minus = "44 lb", plus = "46 lb")

    @Test
    fun `unidade com acento conta como letra`() = assertSteps("10 quilô", minus = "9 quilô", plus = "11 quilô")

    @Test
    fun `decimal exato, sem erro de ponto flutuante`() = assertSteps("0,1", minus = "0,1", plus = "1,1")

    @Test
    fun `espacos nas pontas saem`() {
        assertTrue(WeightText.isNumeric("  20 kg  "))
        assertEquals("21 kg", WeightText.step("  20 kg  ", +1))
        assertEquals("19 kg", WeightText.step("\t20 kg\n", -1))
    }

    @Test
    fun `zero menos um fica igual`() {
        assertEquals("0", WeightText.step("0", -1))
        assertEquals("0 kg", WeightText.step(" 0 kg ", -1))
        assertEquals("0,5 kg", WeightText.step("0,5 kg", -1))
        assertEquals("1 kg", WeightText.step("0 kg", +1))
    }

    @Test
    fun `999 mais um fica igual`() {
        assertEquals("999", WeightText.step("999", +1))
        assertEquals("999 kg", WeightText.step("999 kg", +1))
        assertEquals("998,5kg", WeightText.step("998,5kg", +1))
        assertEquals("998 kg", WeightText.step("999 kg", -1))
    }

    @Test
    fun `split separa numero e unidade como foram escritos`() {
        assertEquals("20" to "kg", WeightText.split("20 kg"))
        assertEquals("20" to "kg", WeightText.split("20kg"))
        assertEquals("12,5" to "kg", WeightText.split(" 12,5 kg "))
        assertEquals("12.5" to "lb", WeightText.split("12.5lb"))
        assertEquals("20" to "", WeightText.split("20"))
        assertEquals("1500" to "kg", WeightText.split("1500 kg"))
        assertNull(WeightText.split("2x10 kg"))
        assertNull(WeightText.split(null))
    }

    @Test
    fun `nao numericos devolvem null`() {
        val nonNumeric = listOf(
            null, "", "   ", "corporal", "banda", "2x10 kg", "20 kg cada", "20-25 kg",
            "-5", "kg 20", "12,5,0 kg", "12.5.3", "12,", ",5", "12,5.0", "20 kg2", "20 %",
        )
        for (text in nonNumeric) {
            assertFalse("isNumeric($text)", WeightText.isNumeric(text))
            assertNull("step($text, +1)", WeightText.step(text, +1))
            assertNull("step($text, -1)", WeightText.step(text, -1))
            assertNull("split($text)", WeightText.split(text))
        }
    }
}
