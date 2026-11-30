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
    fun state(task: Task, today: LocalDate, completedAt: Collection<Long>, zone: ZoneId): State? =
        stateByDays(task, today, completedAt.map { day(it, zone) })

    /** O [state] a partir dos dias dos registros (um por registro: dois no mesmo dia contam dois). */
    fun stateByDays(task: Task, today: LocalDate, days: Collection<LocalDate>): State? {
        if (!applies(task)) return null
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
    fun isSatisfied(task: Task, occurrence: LocalDate, completedAt: Collection<Long>, zone: ZoneId): Boolean =
        isSatisfiedByDays(task, occurrence, completedAt.map { day(it, zone) })

    /** O [isSatisfied] a partir dos dias dos registros (um por registro). */
    fun isSatisfiedByDays(task: Task, occurrence: LocalDate, days: Collection<LocalDate>): Boolean {
        if (!applies(task) || !TaskSchedule.occursOn(task, occurrence)) return false
        return count(days, occurrence, next(task, occurrence)) >= 1 ||
            count(days, previous(task, occurrence), occurrence) >= 2
    }

    /**
     * Concluir de forma IDEMPOTENTE POR OCORRÊNCIA (condição C1 do Esquadro na E2): um registro em
     * [completedAt] só é gravado se a [occurrence] que a superfície quer concluir ainda não está
     * satisfeita e passa a estar com ele. Assim:
     * - toque duplo, widget e notificação ao mesmo tempo gravam um registro só;
     * - concluir adiantado antes da primeira ocorrência não grava (limite L1: o registro antes da
     *   âncora não satisfaz nada);
     * - a superfície que pede a próxima com a atual ainda aberta não grava (o registro satisfaria a
     *   atual, não a pedida): a tela estava desatualizada.
     * [completedAt] (todas as conclusões da tarefa) precisa vir desde a ocorrência anterior a [occurrence].
     */
    fun completes(task: Task, occurrence: LocalDate, at: Long, completedAt: Collection<Long>, zone: ZoneId): Boolean =
        !isSatisfied(task, occurrence, completedAt, zone) && isSatisfied(task, occurrence, completedAt + at, zone)

    /**
     * O estado de [task] para as superfícies (16.5): pela regra das repetidas quando ela vale
     * ([applies]); senão o [TaskSchedule.status] de sempre, com [doneEver] e [doneToday].
     * [completedAt]: conclusões da tarefa desde [recordsSince].
     */
    fun statusOf(
        task: Task,
        today: LocalDate,
        doneEver: Boolean,
        doneToday: Boolean,
        completedAt: Collection<Long>,
        zone: ZoneId,
    ): TaskSchedule.Status =
        state(task, today, completedAt, zone)?.status ?: TaskSchedule.status(task, today, doneEver, doneToday)

    /**
     * A ocorrência EM ABERTO em [today] (A1 do Esquadro na E2): a atrasada ou a de hoje, se um registro em
     * [at] a concluiria ([completes]); `null` se não há (feita, consumida, antes da primeira, ou "próxima").
     * É o que o repositório conclui quando a superfície não informa a ocorrência: sem ocorrência
     * explícita, nunca se adianta.
     */
    fun openOccurrence(task: Task, today: LocalDate, at: Long, completedAt: Collection<Long>, zone: ZoneId): LocalDate? {
        val state = state(task, today, completedAt, zone) ?: return null
        val candidate = when (state.status) {
            TaskSchedule.Status.OVERDUE -> state.occurrence
            TaskSchedule.Status.TODAY -> today
            else -> null
        } ?: return null
        return candidate.takeIf { completes(task, it, at, completedAt, zone) }
    }

    /**
     * A ocorrência concluída adiantada que "Desfazer" ainda pode devolver em [today] (A2 do Esquadro na
     * E2): a próxima consumida ([State.consumedAhead]) ou a de hoje satisfeita sem registro de hoje
     * (consumida pela janela anterior). `null` se não há. O Desfazer apaga o registro MAIS RECENTE da
     * tarefa (o que consumiu: o segundo da janela).
     */
    fun undoableAhead(task: Task, today: LocalDate, completedAt: Collection<Long>, zone: ZoneId): LocalDate? {
        val state = state(task, today, completedAt, zone) ?: return null
        state.consumedAhead?.let { return it }
        val recordToday = completedAt.any { day(it, zone) == today }
        return today.takeIf { state.status == TaskSchedule.Status.DONE_TODAY && !recordToday }
    }

    /**
     * Qual ocorrência a superfície conclui ao tocar em "concluir" agora ([now], no dia [today]) (C1): a
     * atrasada, a de hoje ou a próxima (adiantada, P3). `null` quando um registro agora não concluiria
     * nada ([completes]): já concluída hoje, próxima já consumida, antes da primeira ocorrência (L1),
     * ou a atual consumida adiantada (um toque só a confirmaria). A superfície não oferece concluir.
     * `null` também quando a regra não vale ([applies]).
     */
    fun occurrenceToComplete(task: Task, today: LocalDate, now: Long, completedAt: Collection<Long>, zone: ZoneId): LocalDate? {
        val state = state(task, today, completedAt, zone) ?: return null
        val candidate = when (state.status) {
            TaskSchedule.Status.OVERDUE -> state.occurrence
            TaskSchedule.Status.TODAY -> today
            TaskSchedule.Status.UPCOMING -> state.occurrence.takeIf { state.consumedAhead == null }
            else -> null
        } ?: return null
        return candidate.takeIf { completes(task, it, now, completedAt, zone) }
    }

    /** A ocorrência mais recente até [today] (inclusive). */
    private fun currentOccurrence(task: Task, today: LocalDate): LocalDate? =
        if (TaskSchedule.occursOn(task, today)) today else previous(task, today)

    private fun previous(task: Task, before: LocalDate): LocalDate? = TaskSchedule.previousOccurrence(task, before)

    private fun next(task: Task, after: LocalDate): LocalDate? = TaskSchedule.nextOccurrence(task, after.plusDays(1))

    /** Registros em [from, until); [from] nulo = nenhuma janela; [until] nulo = sem fim. */
    private fun count(days: Collection<LocalDate>, from: LocalDate?, until: LocalDate?): Int {
        if (from == null) return 0
        return days.count { !it.isBefore(from) && (until == null || it.isBefore(until)) }
    }

    private fun day(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
}
