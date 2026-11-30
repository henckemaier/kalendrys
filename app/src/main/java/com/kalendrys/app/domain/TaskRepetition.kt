package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.Task
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Tarefa que se repete: qual ocorrência cada registro de conclusão satisfaz (v1.11.0, ADR-0002 16.4;
 * P3). Lógica pura; é a única que responde isso para Hoje, aba Tarefas, widgets, resumo e lembrete
 * (16.5; ADR-0003, seção 9). Sem coluna nova: conta os registros de conclusão por janela.
 *
 * **Janela** de uma ocorrência: do dia dela (inclusive) até o dia da próxima (exclusive). Com `c` =
 * registros na janela:
 * - `c == 0`: a ocorrência não foi feita (atrasada, se já passou e hoje não é dia da tarefa);
 * - `c == 1`: a ocorrência foi feita;
 * - `c >= 2`: a ocorrência foi feita e a **próxima** também, adiantada (P3), e só ela.
 *
 * Então uma ocorrência está **satisfeita** se a janela dela tem registro, ou se a janela da anterior
 * tem dois ou mais. Cada janela só olha a da anterior: no máximo uma ocorrência fica consumida.
 *
 * Forma curta (15.9): só uma ocorrência aberta por tarefa, a mais recente até hoje. Se hoje é dia
 * da tarefa, a aberta é a de hoje (uma diária nunca atrasa); as perdidas antes dela não contam.
 *
 * Casos de borda decididos aqui (para a revisão da E1):
 * - Registro no próprio dia da ocorrência entra na janela dela (início inclusive).
 * - Antes da primeira ocorrência (o dia da âncora) não há janela: registros anteriores à âncora
 *   não satisfazem nada. É a mesma leitura do [TaskSchedule.isFinished]: mudar a data para frente
 *   reabre a tarefa.
 * - Tarefa sem data ou sem repetição não passa por aqui ([state] devolve `null`): segue o
 *   [TaskSchedule.status] de sempre. Isso cobre a tarefa que deixou de repetir.
 * - Personalizada sem dia utilizável nunca ocorre: fica "próxima", sem data, como antes.
 * - O dia de um registro é o do fuso [ZoneId] passado; a data da tarefa é um dia, sem fuso.
 */
object TaskRepetition {

    data class State(
        /** [TaskSchedule.Status.OVERDUE], [TaskSchedule.Status.TODAY], [TaskSchedule.Status.DONE_TODAY] ou [TaskSchedule.Status.UPCOMING]. */
        val status: TaskSchedule.Status,
        /**
         * A ocorrência de que o estado fala: a atrasada, a de hoje, ou a próxima em aberto (que pula a
         * consumida). `null` só para a personalizada que nunca ocorre.
         */
        val occurrence: LocalDate?,
        /** A próxima ocorrência, já concluída adiantada (P3); `null` se não há. */
        val consumedAhead: LocalDate?,
    )

    /** Se a regra vale para [task]: tem data e se repete. */
    fun applies(task: Task): Boolean = task.repeat != ReminderRepeat.NONE && task.dueDate != null

    /**
     * Primeiro dia cujos registros o [state] de [today] lê: a ocorrência anterior à mais recente até
     * hoje. Os registros de antes disso não mudam nada. É o "a partir de" da consulta (16.4).
     */
    fun recordsSince(task: Task, today: LocalDate): LocalDate {
        val current = currentOccurrence(task, today) ?: return today
        return previous(task, current) ?: current
    }

    /**
     * Estado da tarefa em [today], dados os instantes das conclusões dela ([completedAt], epoch
     * millis, pelo menos desde [recordsSince]). `null` se a regra não vale ([applies]).
     */
    fun state(task: Task, today: LocalDate, completedAt: Collection<Long>, zone: ZoneId): State? {
        if (!applies(task)) return null
        val days = completedAt.map { day(it, zone) }
        val current = currentOccurrence(task, today)
            ?: return State(TaskSchedule.Status.UPCOMING, TaskSchedule.nextOccurrence(task, today), null)
        val next = next(task, current)
        val countCurrent = count(days, current, next)
        val consumed = next?.takeIf { countCurrent >= 2 }
        val satisfied = countCurrent >= 1 || count(days, previous(task, current), current) >= 2
        return when {
            current == today && satisfied -> State(TaskSchedule.Status.DONE_TODAY, today, consumed)
            current == today -> State(TaskSchedule.Status.TODAY, today, consumed)
            satisfied -> State(TaskSchedule.Status.UPCOMING, if (consumed != null) next(task, consumed) else next, consumed)
            else -> State(TaskSchedule.Status.OVERDUE, current, consumed)
        }
    }

    /**
     * A pergunta única do lembrete (ADR-0003, seção 9): a ocorrência de [occurrence] já está
     * satisfeita, pela janela dela ou adiantada pela anterior? Dia que não é da tarefa: `false`.
     * [completedAt] precisa vir desde a ocorrência anterior a [occurrence].
     */
    fun isSatisfied(task: Task, occurrence: LocalDate, completedAt: Collection<Long>, zone: ZoneId): Boolean {
        if (!applies(task) || !TaskSchedule.occursOn(task, occurrence)) return false
        val days = completedAt.map { day(it, zone) }
        return count(days, occurrence, next(task, occurrence)) >= 1 ||
            count(days, previous(task, occurrence), occurrence) >= 2
    }

    /** A ocorrência mais recente até [today] (inclusive). */
    private fun currentOccurrence(task: Task, today: LocalDate): LocalDate? =
        if (TaskSchedule.occursOn(task, today)) today else previous(task, today)

    private fun previous(task: Task, before: LocalDate): LocalDate? = TaskSchedule.previousOccurrence(task, before)

    private fun next(task: Task, after: LocalDate): LocalDate? = TaskSchedule.nextOccurrence(task, after.plusDays(1))

    /** Registros em [from, until); [from] nulo = nenhuma janela; [until] nulo = sem fim. */
    private fun count(days: List<LocalDate>, from: LocalDate?, until: LocalDate?): Int {
        if (from == null) return 0
        return days.count { !it.isBefore(from) && (until == null || it.isBefore(until)) }
    }

    private fun day(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
}
