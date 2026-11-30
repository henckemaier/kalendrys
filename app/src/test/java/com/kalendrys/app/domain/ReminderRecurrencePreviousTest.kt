package com.kalendrys.app.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** [ReminderRecurrence.previousOccurrence] (v1.11.0, ADR-0002 16.4), para cada tipo de repetição. */
class ReminderRecurrencePreviousTest {

    // Sábado, 31/01/2026: dia 31 testa o clamp do mensal.
    private val anchor = LocalDate.of(2026, 1, 31)

    private fun prev(
        repeat: ReminderRepeat,
        before: LocalDate,
        every: Int = 1,
        unit: RecurrenceUnit? = null,
        byWeekdays: Int = 0,
        from: LocalDate = anchor,
    ) = ReminderRecurrence.previousOccurrence(from, repeat, before, every, unit, byWeekdays)

    /** Referência: varre dia a dia para trás pelo occursOn (a fonte da verdade de cada tipo). */
    private fun bruteForce(
        repeat: ReminderRepeat,
        before: LocalDate,
        every: Int,
        unit: RecurrenceUnit?,
        byWeekdays: Int,
        from: LocalDate = anchor,
    ): LocalDate? =
        generateSequence(before.minusDays(1)) { it.minusDays(1) }
            .takeWhile { !it.isBefore(from) }
            .firstOrNull { ReminderRecurrence.occursOn(it, from.atStartOfDay(), repeat, every, unit, byWeekdays) }

    @Test
    fun `antes da ancora ou no proprio dia dela nao ha anterior`() {
        for (repeat in ReminderRepeat.entries) {
            assertNull(repeat.name, prev(repeat, anchor, unit = RecurrenceUnit.DAYS))
            assertNull(repeat.name, prev(repeat, anchor.minusDays(10), unit = RecurrenceUnit.DAYS))
        }
    }

    @Test
    fun `um dia depois da ancora a anterior e a ancora`() {
        assertEquals(anchor, prev(ReminderRepeat.DAILY, anchor.plusDays(1)))
        assertEquals(anchor, prev(ReminderRepeat.WEEKLY, anchor.plusDays(1)))
        assertEquals(anchor, prev(ReminderRepeat.MONTHLY, anchor.plusDays(1)))
        assertEquals(anchor, prev(ReminderRepeat.NONE, anchor.plusDays(1)))
    }

    @Test
    fun `estritamente antes - no dia de uma ocorrencia devolve a de antes`() {
        assertEquals(LocalDate.of(2026, 2, 2), prev(ReminderRepeat.DAILY, LocalDate.of(2026, 2, 3)))
        assertEquals(LocalDate.of(2026, 1, 31), prev(ReminderRepeat.WEEKLY, LocalDate.of(2026, 2, 7)))
    }

    @Test
    fun `mensal do dia 31 cai no fim de fevereiro e volta ao 31`() {
        assertEquals(LocalDate.of(2026, 2, 28), prev(ReminderRepeat.MONTHLY, LocalDate.of(2026, 3, 31)))
        assertEquals(LocalDate.of(2026, 3, 31), prev(ReminderRepeat.MONTHLY, LocalDate.of(2026, 4, 1)))
        assertEquals(LocalDate.of(2026, 3, 31), prev(ReminderRepeat.MONTHLY, LocalDate.of(2026, 4, 30)))
    }

    @Test
    fun `dias uteis pulam o fim de semana para tras`() {
        // Segunda 09/02/2026 -> sexta 06/02.
        assertEquals(LocalDate.of(2026, 2, 6), prev(ReminderRepeat.WEEKDAYS, LocalDate.of(2026, 2, 9)))
    }

    @Test
    fun `nao repete - so a ancora`() {
        assertEquals(anchor, prev(ReminderRepeat.NONE, anchor.plusDays(400)))
    }

    @Test
    fun `personalizada sem configuracao nunca tem anterior`() {
        assertNull(prev(ReminderRepeat.CUSTOM, anchor.plusDays(30), unit = null))
    }

    @Test
    fun `personalizada a cada N meses com intervalo maior que 62 dias`() {
        // A cada 12 meses desde 31/01/2026: a anterior a 15/03/2027 é 31/01/2027.
        assertEquals(
            LocalDate.of(2027, 1, 31),
            prev(ReminderRepeat.CUSTOM, LocalDate.of(2027, 3, 15), every = 12, unit = RecurrenceUnit.MONTHS),
        )
        // No mês do ciclo, antes do dia: vale o ciclo anterior.
        assertEquals(
            anchor,
            prev(ReminderRepeat.CUSTOM, LocalDate.of(2027, 1, 30), every = 12, unit = RecurrenceUnit.MONTHS),
        )
    }

    @Test
    fun `todos os tipos batem com a varredura dia a dia`() {
        val configs = buildList {
            for (r in ReminderRepeat.entries) if (r != ReminderRepeat.CUSTOM) add(Triple(r, 1, null as RecurrenceUnit?) to 0)
            for (unit in RecurrenceUnit.entries) for (every in listOf(1, 2, 3, 5, 13)) {
                add(Triple(ReminderRepeat.CUSTOM, every, unit) to 0)
            }
            // Dias da semana: seg+qua+sex, só domingo, todos.
            for (mask in listOf(0b0010101, 0b1000000, 0b1111111)) add(Triple(ReminderRepeat.CUSTOM, 1, null as RecurrenceUnit?) to mask)
        }
        // Âncoras em dias de borda: 31 (clamp), 29/02 de ano bissexto, um sábado comum.
        val anchors = listOf(anchor, LocalDate.of(2028, 2, 29), LocalDate.of(2026, 10, 24))
        for (from in anchors) for ((c, mask) in configs) {
            val (repeat, every, unit) = c
            var before = from.minusDays(3)
            while (before.isBefore(from.plusDays(800))) {
                assertEquals(
                    "$repeat every=$every unit=$unit mask=$mask from=$from before=$before",
                    bruteForce(repeat, before, every, unit, mask, from),
                    prev(repeat, before, every, unit, mask, from),
                )
                before = before.plusDays(1)
            }
        }
    }
}
