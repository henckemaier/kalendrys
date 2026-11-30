package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.CompletionLog
import com.kalendrys.app.data.local.entity.Task
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TodayOverview] com a regra das repetidas (v1.11.0, ADR-0002 16.5): a base do widget e do resumo dá os
 * mesmos números que a aba Tarefas e a Hoje para os mesmos dados.
 */
class TodayOverviewRepetitionTest {

    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val monday = LocalDate.of(2026, 11, 2)

    private val weekly = Task(
        id = 7, title = "Semanal", createdAt = 0L, dueDate = monday.toEpochDay(),
        reminderAt = monday.atTime(9, 0).atZone(zone).toInstant().toEpochMilli(), repeat = ReminderRepeat.WEEKLY,
    )

    private fun at(day: LocalDate, time: LocalTime = LocalTime.NOON) = day.atTime(time).atZone(zone).toInstant().toEpochMilli()

    private fun build(now: LocalDateTime, repeat: List<Long>, todayLogs: List<CompletionLog> = emptyList()) =
        TodayOverview.build(
            tasks = listOf(weekly),
            completions = todayLogs,
            now = now,
            zone = zone,
            repeatCompletions = mapOf(weekly.id to repeat),
        )

    @Test
    fun `repetida com a anterior em aberto entra nas pendentes como atrasada, com a data dela`() {
        val o = build(monday.plusDays(3).atTime(8, 0), emptyList())
        val pending = o.pending.single()
        assertTrue(pending.overdue)
        assertEquals(monday, pending.occurrence)
        assertEquals(1, o.pendingCount)
    }

    @Test
    fun `ocorrencia de hoje consumida adiantada conta como feita e nao fica pendente`() {
        val nextMonday = monday.plusDays(7)
        val o = build(nextMonday.atTime(8, 0), listOf(at(monday), at(monday.plusDays(6))))
        assertTrue(o.pending.isEmpty())
        assertEquals(1, o.doneCount)
        assertEquals(setOf(weekly.id), o.doneTaskIds)
        // O "a seguir" pula a de hoje (consumida): é a da semana seguinte.
        assertEquals(nextMonday.plusDays(7).atTime(9, 0), o.nextUp?.at)
    }

    @Test
    fun `feita na janela - nao pendente nem atrasada, e nao conta como feita hoje`() {
        val o = build(monday.plusDays(3).atTime(8, 0), listOf(at(monday.plusDays(1))))
        assertTrue(o.pending.isEmpty())
        assertEquals(0, o.doneCount)
        assertFalse(weekly.id in o.doneTaskIds)
    }

    @Test
    fun `doneTodayIds sem as conclusoes das repetidas fica so pelo registro de hoje`() {
        val nextMonday = monday.plusDays(7)
        assertTrue(TodayOverview.doneTodayIds(listOf(weekly), emptyList(), nextMonday, zone).isEmpty())
        val withRule = TodayOverview.doneTodayIds(
            listOf(weekly), emptyList(), nextMonday, zone, mapOf(weekly.id to listOf(at(monday), at(monday.plusDays(6)))),
        )
        assertEquals(setOf(weekly.id), withRule)
    }
}
