package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.Task
import com.kalendrys.app.domain.TaskSchedule.Status
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regra das tarefas repetidas (v1.11.0, ADR-0002 16.4; P3). */
class TaskRepetitionTest {

    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")

    // Segunda, 02/11/2026.
    private val monday = LocalDate.of(2026, 11, 2)

    private fun task(
        repeat: ReminderRepeat,
        due: LocalDate = monday,
        every: Int = 1,
        unit: RecurrenceUnit? = null,
        byWeekdays: Int = 0,
    ) = Task(
        id = 1, title = "T", createdAt = 0L, dueDate = due.toEpochDay(), repeat = repeat,
        intervalEvery = every, intervalUnit = unit, byWeekdays = byWeekdays,
    )

    private fun at(day: LocalDate, time: LocalTime = LocalTime.NOON, z: ZoneId = zone) =
        day.atTime(time).atZone(z).toInstant().toEpochMilli()

    private fun state(task: Task, today: LocalDate, vararg done: LocalDate) =
        TaskRepetition.state(task, today, done.map { at(it) }, zone)!!

    private val weekly = task(ReminderRepeat.WEEKLY)

    // ---- A tabela da 16.4, na semanal ----

    @Test
    fun `nenhum registro e hoje nao e dia dela - a anterior esta atrasada ate o dia da proxima`() {
        for (offset in 1L..6L) {
            val s = state(weekly, monday.plusDays(offset))
            assertEquals(Status.OVERDUE, s.status)
            assertEquals(monday, s.occurrence)
            assertNull(s.consumedAhead)
        }
        // No dia da próxima, a aberta passa a ser a de hoje: a perdida não acumula.
        assertEquals(Status.TODAY, state(weekly, monday.plusDays(7)).status)
    }

    @Test
    fun `um registro na janela - a anterior esta feita`() {
        val s = state(weekly, monday.plusDays(3), monday.plusDays(2))
        assertEquals(Status.UPCOMING, s.status)
        assertEquals(monday.plusDays(7), s.occurrence)
        assertNull(s.consumedAhead)
    }

    @Test
    fun `dois registros na janela - a proxima esta feita adiantada e so ela`() {
        val s = state(weekly, monday.plusDays(3), monday, monday.plusDays(3))
        assertEquals(Status.UPCOMING, s.status)
        assertEquals(monday.plusDays(7), s.consumedAhead)
        // A próxima em aberto pula a consumida.
        assertEquals(monday.plusDays(14), s.occurrence)
        // Três registros não consomem duas.
        assertEquals(monday.plusDays(7), state(weekly, monday.plusDays(4), monday, monday.plusDays(3), monday.plusDays(4)).consumedAhead)
    }

    @Test
    fun `no dia da ocorrencia consumida ela aparece concluida`() {
        val nextMonday = monday.plusDays(7)
        val s = state(weekly, nextMonday, monday, monday.plusDays(3))
        assertEquals(Status.DONE_TODAY, s.status)
        assertEquals(nextMonday, s.occurrence)
        // E depois dela, sem registro novo, não fica atrasada.
        assertEquals(Status.UPCOMING, state(weekly, nextMonday.plusDays(2), monday, monday.plusDays(3)).status)
    }

    @Test
    fun `concluir na vespera vale pela proxima - caso do lembrete semanal`() {
        // Feita na segunda, concluída de novo no domingo (véspera): a segunda seguinte está consumida.
        val sunday = monday.plusDays(6)
        val s = state(weekly, sunday, monday, sunday)
        assertEquals(monday.plusDays(7), s.consumedAhead)
        assertTrue(TaskRepetition.isSatisfied(weekly, monday.plusDays(7), listOf(at(monday), at(sunday)), zone))
    }

    @Test
    fun `concluir uma atrasada grava o de hoje e ela sai de atrasadas`() {
        val thursday = monday.plusDays(3)
        assertEquals(Status.OVERDUE, state(weekly, thursday).status)
        assertEquals(Status.UPCOMING, state(weekly, thursday, thursday).status)
    }

    @Test
    fun `no dia dela - sem registro hoje, com registro concluida`() {
        assertEquals(Status.TODAY, state(weekly, monday).status)
        assertEquals(Status.DONE_TODAY, state(weekly, monday, monday).status)
    }

    @Test
    fun `registro no proprio dia da ocorrencia e da janela dela`() {
        // Registro na segunda (dia da ocorrência) conta para ela, não para a da semana anterior.
        val s = state(weekly, monday.plusDays(8), monday.plusDays(7))
        assertEquals(Status.UPCOMING, s.status)
        assertNull(s.consumedAhead)
    }

    @Test
    fun `adiantada so vale da janela imediatamente anterior`() {
        // Dois registros na janela de 02/11 consomem 09/11; nada consome 16/11.
        val s = state(weekly, monday.plusDays(15), monday, monday.plusDays(1))
        assertEquals(Status.OVERDUE, s.status)
        assertEquals(monday.plusDays(14), s.occurrence)
    }

    @Test
    fun `T1 - dois registros no mesmo dia numa semanal consomem a proxima`() {
        val s = state(weekly, monday, monday, monday)
        assertEquals(Status.DONE_TODAY, s.status)
        assertEquals(monday.plusDays(7), s.consumedAhead)
        assertEquals(Status.DONE_TODAY, state(weekly, monday.plusDays(7), monday, monday).status)
        assertTrue(TaskRepetition.isSatisfied(weekly, monday.plusDays(7), listOf(at(monday), at(monday)), zone))
    }

    @Test
    fun `T2 - diaria com um registro por dia que passa a semanal consome a proxima semanal (limite L2)`() {
        // Diária concluída todo dia de 02/11 a 12/11 (quinta); hoje vira semanal de segunda.
        val today = monday.plusDays(10)
        val history = (0L..10L).map { monday.plusDays(it) }.toTypedArray()
        val s = state(weekly, today, *history)
        // Janela da segunda 09/11 tem 4 registros (09 a 12): a de 09 feita e a de 16/11 consumida.
        assertEquals(Status.UPCOMING, s.status)
        assertEquals(monday.plusDays(14), s.consumedAhead)
        assertEquals(monday.plusDays(21), s.occurrence)
    }

    // ---- Diária: nunca atrasa ----

    @Test
    fun `diaria nunca atrasa`() {
        val daily = task(ReminderRepeat.DAILY)
        for (offset in 0L..10L) assertEquals(Status.TODAY, state(daily, monday.plusDays(offset)).status)
    }

    @Test
    fun `diaria concluida duas vezes hoje consome amanha`() {
        val daily = task(ReminderRepeat.DAILY)
        val s = state(daily, monday, monday, monday)
        assertEquals(Status.DONE_TODAY, s.status)
        assertEquals(monday.plusDays(1), s.consumedAhead)
        assertEquals(Status.DONE_TODAY, state(daily, monday.plusDays(1), monday, monday).status)
        assertEquals(Status.TODAY, state(daily, monday.plusDays(2), monday, monday).status)
    }

    // ---- Por tipo de repetição ----

    @Test
    fun `dias uteis - no fim de semana a de sexta fica atrasada`() {
        val weekdays = task(ReminderRepeat.WEEKDAYS)
        val friday = monday.plusDays(4)
        val saturday = monday.plusDays(5)
        val s = state(weekdays, saturday)
        assertEquals(Status.OVERDUE, s.status)
        assertEquals(friday, s.occurrence)
        assertEquals(Status.UPCOMING, state(weekdays, saturday, friday).status)
        assertEquals(Status.TODAY, state(weekdays, monday.plusDays(7)).status)
    }

    @Test
    fun `mensal do dia 31 - janela ate o fim do mes seguinte`() {
        val monthly = task(ReminderRepeat.MONTHLY, due = LocalDate.of(2026, 1, 31))
        // Em 15/02 a de 31/01 está atrasada; a próxima é 28/02.
        val s = state(monthly, LocalDate.of(2026, 2, 15))
        assertEquals(Status.OVERDUE, s.status)
        assertEquals(LocalDate.of(2026, 1, 31), s.occurrence)
        val ahead = state(monthly, LocalDate.of(2026, 2, 15), LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 15))
        assertEquals(LocalDate.of(2026, 2, 28), ahead.consumedAhead)
        assertEquals(LocalDate.of(2026, 3, 31), ahead.occurrence)
    }

    @Test
    fun `personalizada a cada 3 dias`() {
        val every3 = task(ReminderRepeat.CUSTOM, every = 3, unit = RecurrenceUnit.DAYS)
        val s = state(every3, monday.plusDays(4))
        assertEquals(Status.OVERDUE, s.status)
        assertEquals(monday.plusDays(3), s.occurrence)
    }

    @Test
    fun `personalizada a cada 2 semanas`() {
        val biweekly = task(ReminderRepeat.CUSTOM, every = 2, unit = RecurrenceUnit.WEEKS)
        val s = state(biweekly, monday.plusDays(10))
        assertEquals(Status.OVERDUE, s.status)
        assertEquals(monday, s.occurrence)
        val ahead = state(biweekly, monday.plusDays(10), monday, monday.plusDays(10))
        assertEquals(monday.plusDays(14), ahead.consumedAhead)
    }

    @Test
    fun `personalizada a cada 2 meses`() {
        val bimonthly = task(ReminderRepeat.CUSTOM, every = 2, unit = RecurrenceUnit.MONTHS, due = LocalDate.of(2026, 1, 10))
        val s = state(bimonthly, LocalDate.of(2026, 2, 20))
        assertEquals(Status.OVERDUE, s.status)
        assertEquals(LocalDate.of(2026, 1, 10), s.occurrence)
        assertEquals(Status.TODAY, state(bimonthly, LocalDate.of(2026, 3, 10)).status)
    }

    @Test
    fun `personalizada por dias da semana`() {
        // Segunda e quinta (bits 0 e 3).
        val monThu = task(ReminderRepeat.CUSTOM, byWeekdays = 0b0001001)
        val s = state(monThu, monday.plusDays(2))
        assertEquals(Status.OVERDUE, s.status)
        assertEquals(monday, s.occurrence)
        val ahead = state(monThu, monday.plusDays(2), monday, monday.plusDays(2))
        assertEquals(monday.plusDays(3), ahead.consumedAhead)
    }

    @Test
    fun `personalizada sem dia utilizavel nunca ocorre e fica proxima sem data`() {
        val broken = task(ReminderRepeat.CUSTOM, unit = null, byWeekdays = 0)
        val s = state(broken, monday.plusDays(5), monday.plusDays(1), monday.plusDays(2))
        assertEquals(Status.UPCOMING, s.status)
        assertNull(s.occurrence)
        assertNull(s.consumedAhead)
    }

    // ---- Bordas ----

    @Test
    fun `antes da primeira ocorrencia e proxima e registro anterior a ancora nao conta`() {
        val s = state(weekly, monday.minusDays(2), monday.minusDays(3), monday.minusDays(2))
        assertEquals(Status.UPCOMING, s.status)
        assertEquals(monday, s.occurrence)
        assertNull(s.consumedAhead)
        // No dia da âncora, os registros de antes não a satisfazem.
        assertEquals(Status.TODAY, state(weekly, monday, monday.minusDays(3), monday.minusDays(2)).status)
    }

    @Test
    fun `sem repeticao ou sem data a regra nao vale`() {
        assertNull(TaskRepetition.state(task(ReminderRepeat.NONE), monday, emptyList(), zone))
        val noDate = Task(id = 1, title = "T", createdAt = 0L, repeat = ReminderRepeat.WEEKLY)
        assertNull(TaskRepetition.state(noDate, monday, emptyList(), zone))
        assertFalse(TaskRepetition.isSatisfied(task(ReminderRepeat.NONE), monday, listOf(at(monday)), zone))
    }

    @Test
    fun `dia que nao e da tarefa nunca esta satisfeito`() {
        assertFalse(TaskRepetition.isSatisfied(weekly, monday.plusDays(1), listOf(at(monday.plusDays(1))), zone))
    }

    @Test
    fun `isSatisfied concorda com o estado`() {
        val done = listOf(at(monday), at(monday.plusDays(3)))
        assertTrue(TaskRepetition.isSatisfied(weekly, monday, done, zone))
        assertTrue(TaskRepetition.isSatisfied(weekly, monday.plusDays(7), done, zone))
        assertFalse(TaskRepetition.isSatisfied(weekly, monday.plusDays(14), done, zone))
    }

    // ---- Virada de dia e fuso ----

    @Test
    fun `virada de dia - 23h59 e da janela anterior, 00h00 da seguinte`() {
        val sunday = monday.plusDays(6)
        val nextMonday = monday.plusDays(7)
        val lateSunday = at(sunday, LocalTime.of(23, 59))
        val earlyMonday = at(nextMonday, LocalTime.MIDNIGHT)
        // Feita na segunda 02 + registro às 23h59 de domingo: consome a segunda 09.
        val ahead = TaskRepetition.state(weekly, nextMonday, listOf(at(monday), lateSunday), zone)!!
        assertEquals(Status.DONE_TODAY, ahead.status)
        // O mesmo registro um minuto depois já é da segunda 09: conta para ela, não adiantado.
        val onDay = TaskRepetition.state(weekly, nextMonday, listOf(at(monday), earlyMonday), zone)!!
        assertEquals(Status.DONE_TODAY, onDay.status)
        assertNull(onDay.consumedAhead)
        assertEquals(nextMonday, ahead.occurrence)
        assertEquals(nextMonday, TaskRepetition.state(weekly, sunday, listOf(at(monday), lateSunday), zone)!!.consumedAhead)
    }

    @Test
    fun `o dia do registro e o do fuso passado`() {
        // 00h30 de segunda 09 em São Paulo (UTC-3) = 23h30 de domingo 08 em Manaus (UTC-4).
        val instant = at(monday.plusDays(7), LocalTime.of(0, 30), zone)
        val done = listOf(at(monday), instant)
        val manaus = ZoneId.of("America/Manaus")
        val inSaoPaulo = TaskRepetition.state(weekly, monday.plusDays(7), done, zone)!!
        val inManaus = TaskRepetition.state(weekly, monday.plusDays(7), done, manaus)!!
        assertNull(inSaoPaulo.consumedAhead) // é da janela de 09/11
        assertEquals(Status.DONE_TODAY, inSaoPaulo.status)
        assertEquals(Status.DONE_TODAY, inManaus.status) // adiantado pela janela de 02/11
        assertEquals(monday.plusDays(7), TaskRepetition.state(weekly, monday.plusDays(6), done, manaus)!!.consumedAhead)
    }

    // ---- E2: o que concluir (C1, L1) ----

    private fun toComplete(task: Task, today: LocalDate, vararg done: LocalDate) =
        TaskRepetition.occurrenceToComplete(task, today, at(today, LocalTime.of(15, 0)), done.map { at(it) }, zone)

    @Test
    fun `o que concluir - atrasada, de hoje, proxima adiantada`() {
        assertEquals(monday, toComplete(weekly, monday.plusDays(3)))
        assertEquals(monday, toComplete(weekly, monday))
        assertEquals(monday.plusDays(7), toComplete(weekly, monday.plusDays(3), monday))
    }

    @Test
    fun `o que concluir - nada quando ja feita hoje, proxima consumida ou antes da primeira`() {
        assertNull(toComplete(weekly, monday, monday))
        assertNull(toComplete(weekly, monday.plusDays(3), monday, monday.plusDays(1)))
        assertNull(toComplete(weekly, monday.minusDays(2)))
        // Atual consumida adiantada pela janela anterior: um toque só a confirmaria, não adianta a próxima.
        assertNull(toComplete(weekly, monday.plusDays(8), monday, monday.plusDays(1)))
        // Sem repetição a regra não vale.
        assertNull(toComplete(task(ReminderRepeat.NONE), monday))
    }

    @Test
    fun `completes - so quando o registro passa a satisfazer a ocorrencia pedida`() {
        val done = listOf(at(monday))
        val thursday = at(monday.plusDays(3))
        assertTrue(TaskRepetition.completes(weekly, monday.plusDays(7), thursday, done, zone))
        assertFalse(TaskRepetition.completes(weekly, monday, thursday, done, zone))
        // Atual em aberto: o registro satisfaz a atual, não a próxima.
        assertFalse(TaskRepetition.completes(weekly, monday.plusDays(7), thursday, emptyList(), zone))
        // Antes da âncora não satisfaz nada (L1).
        assertFalse(TaskRepetition.completes(weekly, monday, at(monday.minusDays(1)), emptyList(), zone))
    }

    @Test
    fun `openOccurrence - so a atrasada ou a de hoje, nunca a proxima (A1)`() {
        fun open(today: LocalDate, vararg done: LocalDate) =
            TaskRepetition.openOccurrence(weekly, today, at(today, LocalTime.of(15, 0)), done.map { at(it) }, zone)
        assertEquals(monday, open(monday.plusDays(3)))
        assertEquals(monday, open(monday))
        assertNull(open(monday.plusDays(3), monday))
        assertNull(open(monday, monday))
        assertNull(open(monday.minusDays(2)))
    }

    @Test
    fun `undoableAhead - a proxima consumida ou a de hoje satisfeita sem registro de hoje (A2)`() {
        fun undoable(today: LocalDate, vararg done: LocalDate) =
            TaskRepetition.undoableAhead(weekly, today, done.map { at(it) }, zone)
        assertEquals(monday.plusDays(7), undoable(monday.plusDays(4), monday, monday.plusDays(3)))
        assertEquals(monday.plusDays(7), undoable(monday.plusDays(7), monday, monday.plusDays(3)))
        assertNull(undoable(monday.plusDays(4), monday))
        // Feita hoje com registro de hoje: é o desfazer de sempre, não o do adiantado.
        assertNull(undoable(monday, monday))
    }

    @Test
    fun `statusOf - repetida pela regra, as outras pelo status de sempre`() {
        assertEquals(Status.OVERDUE, TaskRepetition.statusOf(weekly, monday.plusDays(3), false, false, emptyList(), zone))
        val single = task(ReminderRepeat.NONE)
        assertEquals(Status.OVERDUE, TaskRepetition.statusOf(single, monday.plusDays(3), false, false, emptyList(), zone))
        assertEquals(Status.DONE_TODAY, TaskRepetition.statusOf(single, monday.plusDays(3), true, true, emptyList(), zone))
    }

    @Test
    fun `N2 - dois registros no mesmo instante contam dois`() {
        val same = at(monday)
        val s = TaskRepetition.state(weekly, monday, listOf(same, same), zone)!!
        assertEquals(monday.plusDays(7), s.consumedAhead)
    }

    // ---- Consulta ----

    @Test
    fun `recordsSince e a ocorrencia anterior a mais recente`() {
        assertEquals(monday, TaskRepetition.recordsSince(weekly, monday.plusDays(7)))
        assertEquals(monday, TaskRepetition.recordsSince(weekly, monday.plusDays(10)))
        assertEquals(monday, TaskRepetition.recordsSince(weekly, monday.plusDays(3)))
        assertEquals(monday.minusDays(2), TaskRepetition.recordsSince(weekly, monday.minusDays(2)))
    }

    @Test
    fun `registros antes de recordsSince nao mudam o estado`() {
        val today = monday.plusDays(17)
        val since = TaskRepetition.recordsSince(weekly, today)
        val base = listOf(monday.plusDays(14)).map { at(it) }
        val older = (0L until 7L).map { at(since.minusDays(it + 1)) }
        assertEquals(
            TaskRepetition.state(weekly, today, base, zone),
            TaskRepetition.state(weekly, today, base + older, zone),
        )
    }
}
