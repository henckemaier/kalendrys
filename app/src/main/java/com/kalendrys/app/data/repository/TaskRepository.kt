package com.kalendrys.app.data.repository

import android.util.Log
import com.kalendrys.app.data.local.dao.CompletionLogDao
import com.kalendrys.app.data.local.dao.DateRestore
import com.kalendrys.app.data.local.dao.ShoppingItemDao
import com.kalendrys.app.data.local.dao.TaskDao
import com.kalendrys.app.data.local.dao.TaskWithList
import com.kalendrys.app.data.local.entity.CompletionLog
import com.kalendrys.app.data.local.entity.ShoppingList
import com.kalendrys.app.data.local.entity.Task
import com.kalendrys.app.domain.ReminderCatchUp
import com.kalendrys.app.domain.ReminderRepeat
import com.kalendrys.app.domain.ShoppingCompletionOffer
import com.kalendrys.app.domain.ShoppingReset
import com.kalendrys.app.domain.TaskChange
import com.kalendrys.app.domain.TaskSchedule
import com.kalendrys.app.domain.TaskRepetition
import com.kalendrys.app.domain.TaskTiming
import com.kalendrys.app.reminder.ReminderAlarm
import com.kalendrys.app.reminder.ReminderScheduler
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Fonte única das tarefas: mantém banco e alarmes de lembrete sempre em sincronia. */
class TaskRepository(
    private val taskDao: TaskDao,
    private val completionLogDao: CompletionLogDao,
    private val scheduler: ReminderScheduler,
    private val shoppingItemDao: ShoppingItemDao,
    /** O relógio do app (v1.10.0, 16.3): agora, fuso e a data de hoje. */
    private val clock: AppClock,
    /**
     * Roda o catch-up de lembretes (ADR-0003) ANTES de gravar em [addTask], [edit] (data, hora e repetição),
     * [restoreTask] e [undoCompletion]: fecha a janela no instante da mudança, para um horário já
     * passado não virar atrasado nem perdido. Passado pelo KalendrysApp (mesmo padrão do afterRestore do
     * BackupManager), sem dependência circular com o runner. Vazio nos testes de repositório.
     */
    private val beforeReminderChange: suspend () -> Unit = {},
) {

    val tasks: Flow<List<Task>> = taskDao.observeAll()

    /** Última conclusão de cada tarefa (taskId → epoch millis): ver [TaskSchedule.isFinished]. */
    val lastCompletions: Flow<Map<Long, Long>> =
        completionLogDao.observeLastCompletions().map { rows -> rows.associate { it.taskId to it.completedAt } }

    /** Conclusões entre [start] (inclusive) e [endExclusive], pelo dia local. */
    fun observeCompletionsBetween(start: LocalDate, endExclusive: LocalDate): Flow<List<CompletionLog>> {
        val zone = clock.zone()
        return completionLogDao.observeBetween(
            start = start.atStartOfDay(zone).toInstant().toEpochMilli(),
            end = endExclusive.atStartOfDay(zone).toInstant().toEpochMilli(),
        )
    }

    fun observeTask(id: Long): Flow<Task?> = taskDao.observeById(id)

    /** Conclusões da tarefa, da mais recente para a mais antiga. */
    fun observeCompletions(taskId: Long): Flow<List<CompletionLog>> = completionLogDao.observeForTask(taskId)

    /**
     * Cria a tarefa e agenda o lembrete. Com [newListName] não em branco, cria TAMBÉM uma lista nova
     * ([ShoppingList.named], a mesma regra do [ShoppingRepository.createList]) e vincula a tarefa a ela,
     * as duas gravações numa transação só ([TaskDao.insertTaskWithNewList], v1.8.0 E6): falhar a tarefa
     * não deixa lista avulsa. Nesse caso [shoppingListId] é ignorado. Nome em branco não cria lista.
     * Catch-up e agendamento ficam fora da transação, como sempre.
     */
    suspend fun addTask(
        title: String,
        notes: String = "",
        timing: TaskTiming = TaskTiming(date = null),
        location: String = "",
        /**
         * Nome da lista a criar junto com a tarefa ("Adicionar lista" no painel: o nome da tarefa), ou
         * null. Sem lista existente desde a v1.10.0 (ADR-0002 16.10.4): a lista é de uma tarefa só.
         */
        newListName: String? = null,
    ): Task {
        closeReminderWindow()
        val newList = newListName?.takeIf { it.isNotBlank() }?.let { ShoppingList.named(it, clock.nowMillis()) }
        val task = timing.applyTo(
            Task(
                title = title.trim(),
                notes = notes.trim(),
                location = location.trim(),
                createdAt = clock.nowMillis(),
            ),
            clock.zone(),
        )
        return alarmLock.withLock {
            val saved = if (newList == null) {
                task.copy(id = taskDao.insert(task))
            } else {
                // A transação troca o vínculo pelo da lista gravada: relê para devolver a tarefa como ficou.
                checkNotNull(taskDao.byId(taskDao.insertTaskWithNewList(newList, task)))
            }
            scheduleNext(saved)
            saved
        }
    }

    /**
     * Tarefa da notificação de lembrete (reexibir depois de "Adiar", "Concluir"): a versão atual do
     * banco, ou `null` se ela foi excluída, encerrada ou (recorrente) com a OCORRÊNCIA que a notificação
     * mostra ([occurrenceDay]; null em notificação antiga, sem o dia = hoje) já satisfeita
     * ([TaskRepetition.isSatisfied]: concluída na janela dela ou adiantada, v1.11.0). Assim, concluir
     * ontem pela Hoje e depois pela notificação de ontem não grava duas vezes (NB-E5-A). Só lê: não
     * mexe em alarmes nem no banco.
     */
    suspend fun taskForReminder(taskId: Long, now: Long = clock.nowMillis(), occurrenceDay: LocalDate? = null): Task? {
        val task = taskDao.byId(taskId) ?: return null
        if (task.repeat == ReminderRepeat.NONE) return task.takeUnless { isFinished(task) }
        val zone = clock.zone()
        val day = occurrenceDay ?: Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return task.takeUnless { TaskRepetition.isSatisfied(it, day, completedAtFor(it, day), zone) }
    }

    /**
     * "Concluir" da notificação de lembrete (NB-E5-A da v1.8.0). A notificação sabe de qual ocorrência
     * é ([occurrenceDay], o dia em que ela tocou). Tarefa REPETIDA com dia anterior a hoje grava a
     * conclusão NAQUELE dia, pelo mesmo caminho da conclusão retroativa da Hoje
     * ([TaskSchedule.completionInstantOn] + [logCompletion]): hoje continua pendente e o alarme de hoje
     * intacto. Dia de hoje, tarefa única ou notificação sem o dia: agora, como sempre.
     *
     * Guardada pela ocorrência ([taskForReminder]) e, dentro da trava, pelo [logCompletion] (C1): já
     * satisfeita, única encerrada ou excluída não grava de novo. A ocorrência concluída é a da
     * notificação ([occurrenceDay]); se ela já não pode ser concluída por este toque (fuso trocado, data
     * editada), ou sem o dia (notificação antiga), vale a em aberto (A3 do Esquadro na E2). Devolve se gravou.
     */
    suspend fun completeFromReminder(taskId: Long, occurrenceDay: LocalDate?, now: Long = clock.nowMillis()): Boolean {
        val task = taskForReminder(taskId, now, occurrenceDay) ?: return false
        val zone = clock.zone()
        if (task.repeat == ReminderRepeat.NONE) return logCompletion(taskId, now, now) != null
        val completedAt = if (occurrenceDay != null) {
            TaskSchedule.completionInstantOn(occurrenceDay, Instant.ofEpochMilli(now).atZone(zone))
        } else {
            now
        }
        // Notificação antiga, sem o dia: vai SEM ocorrência (a em aberto; A3 do Esquadro na E2).
        return logCompletion(taskId, completedAt, now, occurrenceDay) != null
    }

    /**
     * Salvar na hora (v1.9.0, ADR-0002 15.2): aplica [change] sobre a linha MAIS RECENTE da tarefa,
     * lida DENTRO da [alarmLock], e grava só as colunas da mudança. Concluir, desfazer e excluir a
     * lista vinculada por fora, com o detalhe aberto, não são desfeitos por uma edição.
     *
     * - Mudança inválida ([TaskChange.applyTo] devolve null; título vazio, repetição sem dia) não grava.
     * - Tarefa que não existe mais, ou mudança que não muda nada: nada acontece.
     * - Vincular a uma lista excluída no meio não grava (a lista é conferida na transação).
     * - Lista nova ([TaskChange.NewShoppingList]): cria e vincula numa transação só.
     * - Alarme: SÓ [TaskChange.Timing] fecha a janela do catch-up (antes e FORA da trava, ordem da 14.3)
     *   e refaz o alarme pela conta de sempre ([scheduleNext]). Texto e lista não tocam em alarme.
     *
     * A notificação de lembrete já na tela NÃO é reemitida com o título novo: ela continua com o texto
     * de quando tocou (como antes da v1.9.0); a próxima sai com o título novo.
     *
     * Devolve se gravou.
     */
    suspend fun edit(taskId: Long, change: TaskChange, zone: ZoneId = clock.zone()): Boolean {
        if (change.touchesReminder) closeReminderWindow()
        return alarmLock.withLock {
            val current = taskDao.byId(taskId) ?: return@withLock false
            val updated = change.applyTo(current, zone) ?: return@withLock false
            when (change) {
                is TaskChange.NewShoppingList -> {
                    // Já tem lista: não cria outra (A1 da T3; a transação confere a linha atual).
                    return@withLock taskDao.linkNewList(taskId, ShoppingList.named(change.name, clock.nowMillis())) != null
                }
                else -> {
                    if (updated == current) return@withLock false
                    when (change) {
                        is TaskChange.Title -> taskDao.updateTitle(taskId, updated.title)
                        is TaskChange.Notes -> taskDao.updateNotes(taskId, updated.notes)
                        is TaskChange.Location -> taskDao.updateLocation(taskId, updated.location)
                        // Gravar e reagendar sem cancelamento (NB-E1-B, como o change{} da rotina): cortado
                        // entre os dois, o banco ficaria com a data nova e o alarme antigo (ou nenhum).
                        is TaskChange.Timing -> withContext(NonCancellable) {
                            taskDao.updateTiming(
                                id = taskId,
                                dueDate = updated.dueDate,
                                reminderAt = updated.reminderAt,
                                repeat = updated.repeat,
                                intervalEvery = updated.intervalEvery,
                                intervalUnit = updated.intervalUnit,
                                byWeekdays = updated.byWeekdays,
                            )
                            // A conta de sempre: cancela e, se ainda lembra, marca a próxima entregue.
                            scheduler.cancel(taskId)
                            if (!isFinished(updated)) scheduleNext(updated)
                        }
                        is TaskChange.NewShoppingList -> Unit // tratado acima
                    }
                }
            }
            true
        }
    }

    /**
     * Exclui a tarefa com a lista dela e os itens, numa transação só (v1.10.0, ADR-0002 16.10.4: a lista
     * é da tarefa), cancela o alarme e tira da tela o lembrete já exibido. Devolve as três como estavam,
     * para o Desfazer ([restoreTask]); `null` se a tarefa já não existia (nada a desfazer).
     */
    suspend fun deleteTask(task: Task): TaskWithList? = alarmLock.withLock {
        scheduler.cancel(task.id)
        scheduler.dismissNotification(task.id)
        taskDao.deleteTaskWithList(task.id)
    }

    /**
     * Reinsere uma tarefa excluída com o mesmo id, reconectando-a ao histórico de conclusões, e com
     * ela a lista e os itens que a exclusão apagou ([deleted], com os mesmos ids), numa transação só.
     */
    suspend fun restoreTask(deleted: TaskWithList) {
        closeReminderWindow()
        alarmLock.withLock {
            taskDao.restoreTaskWithList(deleted)
            if (!isFinished(deleted.task)) scheduleNext(deleted.task)
        }
    }

    /**
     * Devolve o id do evento, usado para desfazer a conclusão. Uma tarefa sem repetição fica
     * encerrada: o lembrete dela, se ainda não tocou, é cancelado. Concluída antes do dia dela,
     * ela passa a ser de hoje (foi feita hoje) e perde o lembrete futuro; a data e o lembrete que
     * isso sobrescreveu ficam no PRÓPRIO registro (banco 11), para o [undoCompletion].
     *
     * Tarefa única JÁ ENCERRADA (toque duplo, widget e notificação ao mesmo tempo): devolve o
     * registro existente e não cria outro (NB-3 da v1.8.0). As conclusões passam por [alarmLock]
     * para duas chamadas simultâneas não lerem a tarefa ainda aberta e gravarem dois registros.
     *
     * Tarefa que se REPETE com lista anexada zera as marcações da lista (ADR-0001, P4), de forma
     * reversível pelo [undoCompletion]. Ordem: grava o log e depois reinicia com o id dele (uma falha
     * entre os dois deixa a conclusão sem reinício, o que é inofensivo). Tarefa única mantém as
     * marcações. Mora aqui, e não na tela, para valer também no widget e na notificação.
     *
     * Por qualquer caminho (tela, lista de tarefas, oferta da lista, widget, ação da notificação), a
     * notificação de lembrete já exibida da tarefa some. Tarefa repetida tem o alarme refeito para a
     * próxima ocorrência que será entregue (v1.8.0, E1: concluída hoje, o alarme de hoje sai).
     *
     * Tarefa que se REPETE (v1.11.0, ADR-0002 16.4; condição C1 do Esquadro): IDEMPOTENTE POR
     * OCORRÊNCIA. A superfície diz qual ocorrência conclui ([occurrence]: a atrasada, a de hoje, a
     * próxima adiantada ou a do dia passado que a tela/notificação mostra); `null` = só a EM ABERTO no
     * dia do registro, a atrasada ou a de hoje ([TaskRepetition.openOccurrence]): sem ocorrência
     * explícita nunca se adianta (A1 do Esquadro na E2). Dentro da trava, o registro só é gravado
     * se essa ocorrência ainda não está satisfeita e passa a estar com ele ([TaskRepetition.completes]);
     * senão nada é gravado e devolve `null` (não há o que desfazer). Cobre toque duplo, widget e
     * notificação ao mesmo tempo, tela desatualizada e o adiantado antes da primeira ocorrência (L1).
     *
     * Devolve o id do registro GRAVADO por esta chamada (o Desfazer apaga exatamente ele, C2), ou
     * `null` se nada foi gravado. A tarefa única já encerrada segue o NB-3 (devolve o existente).
     */
    suspend fun logCompletion(
        taskId: Long,
        completedAt: Long = clock.nowMillis(),
        now: Long = clock.nowMillis(),
        occurrence: LocalDate? = null,
    ): Long? = alarmLock.withLock {
        val zone = clock.zone()
        val day = Instant.ofEpochMilli(completedAt).atZone(zone).toLocalDate()
        val repeating = taskDao.byId(taskId)?.takeIf { TaskRepetition.applies(it) }
        if (repeating != null) {
            // Sem [occurrence]: só a ocorrência EM ABERTO no dia do registro (a atrasada ou a de hoje; o dia
            // mostrado, numa retroativa). Adiantar a próxima exige a ocorrência explícita (A1 do Esquadro
            // na E2): sem ela, nunca se adianta. Registros desde a anterior à ocorrência em jogo (C3).
            val since = minOf(TaskRepetition.recordsSince(repeating, day), occurrence?.let { TaskRepetition.recordsSince(repeating, it) } ?: day)
            val done = completionLogDao.completedAtSince(taskId, since.atStartOfDay(zone).toInstant().toEpochMilli())
            val open by lazy { TaskRepetition.openOccurrence(repeating, day, completedAt, done, zone) }
            val target = when {
                occurrence == null -> open
                TaskRepetition.completes(repeating, occurrence, completedAt, done, zone) -> occurrence
                // A3 do Esquadro na E2 (OB1 do Lince): a ocorrência informada NÃO futura que este registro não
                // conclui (fuso trocado, data editada com a notificação na tela, tela de ontem tocada depois
                // da meia-noite) não perde o toque em silêncio: vale a EM ABERTO no dia do registro, o mesmo
                // caminho do nulo. A FUTURA nunca cai aqui (tela velha pedindo a próxima segue sem gravar).
                !occurrence.isAfter(day) -> open
                else -> null
            }
            if (target == null || !TaskRepetition.completes(repeating, target, completedAt, done, zone)) return@withLock null
        }
        // Conclusão RETROATIVA (num dia anterior a hoje, pela Hoje): não tem efeito de hoje, a mesma regra
        // das rotinas (ShoppingReset.routineResets): não tira a notificação da tela, não zera a lista e
        // não mexe no alarme da próxima ocorrência. Nem conclusão adiantada (v1.8.0, decisão do Esquadro).
        val retroactive = day.isBefore(Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
        val task = taskDao.byId(taskId)
        // A notificação na tela é sempre a da ÚLTIMA ocorrência que já tocou (um id por tarefa). Sai na
        // conclusão de hoje e na da tarefa única (que encerra; A1 do Esquadro). Na retroativa de REPETIDA,
        // sai só se o dia concluído é o dia dessa última ocorrência: antes do horário de hoje a visível é a
        // de ontem, e deixá-la faria o "Concluir" dela gravar hoje e perder o lembrete de hoje (NB-E4-A).
        val dismiss = !retroactive || task == null || task.repeat == ReminderRepeat.NONE ||
            ReminderCatchUp.lastOccurrenceSince(task, day, now, zone)?.let { it.day(zone) == day } == true
        if (dismiss) scheduler.dismissNotification(taskId)
        if (task != null && task.repeat == ReminderRepeat.NONE && isFinished(task)) {
            completionLogDao.latestForTask(taskId)?.let { return@withLock it.id }
        }
        val log = CompletionLog(taskId = taskId, completedAt = completedAt)
        var logId: Long? = null
        if (task != null && task.repeat == ReminderRepeat.NONE) {
            scheduler.cancel(taskId)
            val dayEpoch = day.toEpochDay()
            if (!retroactive && task.dueDate != null && task.dueDate > dayEpoch) {
                // Data e lembrete sobrescritos vão no próprio registro, na mesma transação da tarefa. Só
                // data e lembrete são gravados (15.2): o resto da linha fica como está no banco.
                logId = completionLogDao.rewriteAndInsert(
                    taskId = taskId,
                    rewrittenDueDate = dayEpoch,
                    log = log.copy(previousDueDate = task.dueDate, previousReminderAt = task.reminderAt, rewrittenDueDate = dayEpoch),
                )
            }
        }
        val id = logId ?: completionLogDao.insert(log)
        // Repetida: o alarme passa para a próxima ocorrência que será ENTREGUE (a de hoje, concluída,
        // a entrega descartaria). Única: já foi cancelada acima e fica encerrada.
        if (task != null && task.repeat != ReminderRepeat.NONE && !retroactive) scheduleNext(task)
        val listId = task?.shoppingListId
        if (listId != null && !retroactive && ShoppingReset.taskResets(task.repeat)) {
            shoppingItemDao.resetPicked(listId, ShoppingReset.taskKey(id))
        }
        id
    }

    /**
     * Desfaz uma conclusão; a tarefa volta a ficar pendente e o lembrete, se ainda vale, volta. As
     * marcações que essa conclusão tinha zerado voltam (se ainda for o último reinício da lista).
     * Só reagenda o alarme: a notificação que já tinha sido exibida NÃO é recriada.
     *
     * Tarefa única concluída ADIANTADA (o [logCompletion] trouxe a data para hoje e tirou o lembrete):
     * a data e o lembrete originais voltam a partir do próprio registro, a qualquer momento (mesmo
     * depois de o processo morrer), e SÓ DEPOIS o alarme é reagendado, desde que a tarefa ainda
     * esteja como a conclusão a deixou (mesma data, sem lembrete). Se o usuário editou a data ou pôs
     * lembrete no meio, a edição dele vence e nada é restaurado.
     */
    suspend fun undoCompletion(logId: Long) {
        // Fecha a janela do catch-up antes de reabrir a tarefa (ADR-0003): o lembrete que venceu
        // enquanto ela estava concluída não vira atrasado nem perdido.
        closeReminderWindow()
        alarmLock.withLock {
            val log = completionLogDao.byId(logId) ?: return@withLock
            val current = taskDao.byId(log.taskId)
            val previousDue = log.previousDueDate
            // Devolve data e lembrete só se a tarefa ainda está como a conclusão a deixou.
            val restored = current?.takeIf {
                previousDue != null && it.dueDate == log.rewrittenDueDate && it.reminderAt == null
            }?.copy(dueDate = previousDue, reminderAt = log.previousReminderAt)
            // Apagar o registro e devolver a data numa transação só (A1 da revisão da E0). Só data e
            // lembrete voltam (15.2): título, texto e lista ficam como estão no banco.
            completionLogDao.deleteAndRestore(
                logId,
                restored?.let { DateRestore(it.id, it.dueDate, it.reminderAt) },
            )
            shoppingItemDao.restoreReset(ShoppingReset.taskKey(logId))
            val task = restored ?: current ?: return@withLock
            if (!isFinished(task)) scheduleNext(task)
        }
    }

    /**
     * Desfazer a conclusão ADIANTADA depois que o dia virou (A2 do Esquadro na E2): se a repetida tem uma
     * ocorrência consumida adiantada ([TaskRepetition.undoableAhead]: a próxima, ou a de hoje satisfeita
     * sem registro de hoje), apaga o registro MAIS RECENTE da tarefa pelo [undoCompletion] de sempre (a
     * ocorrência e o lembrete voltam). Devolve o id apagado, ou `null` se não havia o que desfazer.
     */
    suspend fun undoAheadCompletion(taskId: Long, now: Long = clock.nowMillis()): Long? {
        val task = taskDao.byId(taskId)?.takeIf(TaskRepetition::applies) ?: return null
        val zone = clock.zone()
        val today = dayOf(now, zone)
        if (TaskRepetition.undoableAhead(task, today, completedAtFor(task, today), zone) == null) return null
        val latest = completionLogDao.latestForTask(taskId) ?: return null
        undoCompletion(latest.id)
        return latest.id
    }

    /**
     * Trava das gravações que mexem em alarme de tarefa (concluir, desfazer, criar, editar, restaurar,
     * excluir) e do reagendamento geral do catch-up ([rescheduleReminders]): quem lê tarefas e conclusões
     * para marcar alarmes faz isso sem outra gravação no meio (NB-E1-B da v1.8.0).
     *
     * ORDEM DAS TRAVAS: a do [com.kalendrys.app.reminder.ReminderCatchUpRunner] por FORA, esta por DENTRO,
     * nunca o contrário. Por isso o fechamento da janela do catch-up ([closeReminderWindow], que entra
     * no runner) é chamado SEMPRE antes e fora desta trava. Não é reentrante: só os pontos de entrada
     * públicos a pegam; o [scheduleNext] privado (chamado de dentro deles) não.
     */
    private val alarmLock = Mutex()

    /**
     * A tarefa DONA da lista [listId] (v1.10.0: a lista é de uma tarefa só), ou `null` se a lista não
     * existe ou não tem dona. O link de lista abre a lista sobre o detalhe dela (ADR-0002 16.10.4).
     */
    suspend fun ownerOfList(listId: Long): Task? = taskDao.byShoppingList(listId).firstOrNull()

    /**
     * Tarefas vinculadas à lista [listId] e se cada uma está pendente agora (atrasada, de hoje ou
     * sem data, ainda não concluída), para a oferta "Concluir tarefa" ([ShoppingCompletionOffer]).
     */
    suspend fun linkedTasks(
        listId: Long,
        today: LocalDate = clock.today(),
        zone: ZoneId = clock.zone(),
    ): List<ShoppingCompletionOffer.LinkedTask> {
        val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return taskDao.byShoppingList(listId).map { task ->
            // A mesma função das outras superfícies (16.5): repetida pela regra das repetidas.
            val status = TaskRepetition.statusOf(
                task = task,
                today = today,
                doneEver = TaskSchedule.isFinished(task, completionLogDao.lastCompletion(task.id), zone),
                doneToday = completionLogDao.isCompletedBetween(task.id, start, end),
                completedAt = completedAtFor(task, today),
                zone = zone,
            )
            ShoppingCompletionOffer.LinkedTask(task.id, pending = ShoppingCompletionOffer.isPending(status, task.repeat))
        }
    }

    /**
     * Conclusões de cada tarefa que se repete, desde [TaskRepetition.recordsSince] dela em [today]
     * (taskId → instantes; C3): o que as telas passam a [TaskRepetition.statusOf] e
     * [TaskRepetition.occurrenceToComplete]. Uma consulta para a lista inteira (16.4), refeita quando as
     * tarefas mudam (data e repetição mudam o "desde").
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observeRepeatCompletions(today: LocalDate): Flow<Map<Long, List<Long>>> {
        val zone = clock.zone()
        return tasks.map { list ->
            list.filter(TaskRepetition::applies).associate { it.id to TaskRepetition.recordsSince(it, today) }
        }.distinctUntilChanged().flatMapLatest { since ->
            val earliest = since.values.minOrNull() ?: return@flatMapLatest flowOf(emptyMap())
            completionLogDao.observeBetween(earliest.atStartOfDay(zone).toInstant().toEpochMilli(), Long.MAX_VALUE).map { logs ->
                logs.filter { log ->
                    val from = since[log.taskId] ?: return@filter false
                    log.completedAt >= from.atStartOfDay(zone).toInstant().toEpochMilli()
                }.groupBy({ it.taskId }) { it.completedAt }
            }
        }
    }

    /**
     * Plano do catch-up de lembretes em `(lastSeen, now]` ([ReminderCatchUp.plan]), com as tarefas
     * de cada ocorrência atrasada. Só lê o banco; quem mostra, reagenda e grava a marca é o runner.
     */
    suspend fun reminderCatchUpPlan(lastSeen: Long, now: Long, zone: ZoneId): Pair<ReminderCatchUp.Plan, Map<Long, Task>> {
        if (now <= lastSeen) return ReminderCatchUp.Plan.EMPTY to emptyMap()
        val tasks = taskDao.all().filter { it.reminderAt != null }
        val last = completionLogDao.lastCompletions().associate { it.taskId to it.completedAt }
        val firstDay = Instant.ofEpochMilli(lastSeen).atZone(zone).toLocalDate()
        // Desde a anterior à ocorrência mais antiga da janela (C3): a pergunta "satisfeita?" lê isso.
        val completionDays = completionDaysSince(tasks, firstDay, zone)
        val plan = ReminderCatchUp.plan(tasks, last, completionDays, lastSeen, now, zone)
        val byId = tasks.associateBy { it.id }
        return plan to plan.late.mapNotNull { byId[it.taskId] }.associateBy { it.id }
    }

    /** Cancela o alarme pendente da tarefa, sem mexer na notificação já exibida (higiene do catch-up). */
    fun cancelReminderAlarm(taskId: Long) {
        scheduler.cancel(taskId)
    }

    /**
     * Agenda a próxima ocorrência de cada tarefa estritamente depois de [now]. Chamado só pelo
     * catch-up de lembretes (ADR-0003, passo 4, depois da entrega) e pela linha de base do restauro.
     */
    suspend fun rescheduleReminders(now: Long = clock.nowMillis()) = alarmLock.withLock {
        // Lê tarefas e conclusões e marca DENTRO da trava (NB-E1-B): um concluir ou desfazer no meio não
        // vê seu alarme sobrescrito por uma leitura anterior a ele.
        val zone = clock.zone()
        val tasks = tasksToRemind(now)
        val doneDays = completionDaysSince(tasks, dayOf(now, zone), zone)
        scheduler.rescheduleAll(
            tasks.mapNotNull { task -> nextDelivered(task, now, zone, doneDays[task.id].orEmpty())?.let { ReminderAlarm(task, it) } },
        )
    }

    /**
     * Marca o alarme de [task] na próxima ocorrência que será ENTREGUE depois de [now] (ADR-0002,
     * 14.3): a mesma conta do [nextReminderToDeliver]. Sem ocorrência a entregar, CANCELA o alarme da
     * tarefa (NB-1 da revisão da E1): não fica um alarme marcado que a conta já não prevê.
     */
    private suspend fun scheduleNext(task: Task, now: Long = clock.nowMillis()) {
        val zone = clock.zone()
        val doneDays = completionDaysSince(listOf(task), dayOf(now, zone), zone)[task.id].orEmpty()
        val at = nextDelivered(task, now, zone, doneDays)
        if (at != null) scheduler.schedule(task, at) else scheduler.cancel(task.id)
    }

    /**
     * O dia de cada conclusão (um por registro: dois no mesmo dia contam dois) de cada tarefa que se
     * repete em [tasks], desde [TaskRepetition.recordsSince] DELA em [day] (C3 do Esquadro na E2): é o
     * que a pergunta "ocorrência satisfeita?" lê para as ocorrências de [day] em diante. Uma consulta só
     * para a lista inteira (16.4), cortada por tarefa.
     */
    private suspend fun completionDaysSince(tasks: List<Task>, day: LocalDate, zone: ZoneId): Map<Long, List<LocalDate>> {
        val since = tasks.filter(TaskRepetition::applies).associate { it.id to TaskRepetition.recordsSince(it, day) }
        val earliest = since.values.minOrNull() ?: return emptyMap()
        return completionLogDao.between(start = earliest.atStartOfDay(zone).toInstant().toEpochMilli(), end = Long.MAX_VALUE)
            .filter { it.taskId in since }
            .groupBy({ it.taskId }) { dayOf(it.completedAt, zone) }
            .mapValues { (taskId, days) -> days.filterNot { it.isBefore(since.getValue(taskId)) } }
    }

    /** Instantes das conclusões de [task] desde [TaskRepetition.recordsSince] dela em [day] (C3). */
    private suspend fun completedAtFor(task: Task, day: LocalDate): List<Long> {
        if (!TaskRepetition.applies(task)) return emptyList()
        val since = TaskRepetition.recordsSince(task, day)
        return completionLogDao.completedAtSince(task.id, since.atStartOfDay(clock.zone()).toInstant().toEpochMilli())
    }

    private fun dayOf(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    /**
     * As tarefas cujo lembrete o app mantém agendado em [now]: com lembrete pendente e não
     * encerradas. Um conjunto só para o [rescheduleReminders] e para o diagnóstico de alarmes.
     * Só leitura.
     */
    suspend fun tasksToRemind(now: Long = clock.nowMillis()): List<Task> {
        val zone = clock.zone()
        val last = completionLogDao.lastCompletions().associate { it.taskId to it.completedAt }
        return taskDao.withPendingReminder(now).filterNot { TaskSchedule.isFinished(it, last[it.id], zone) }
    }

    /**
     * Próximo lembrete de tarefa que de fato CHEGA depois de [now] (epoch millis), para o diagnóstico
     * de alarmes; `null` sem nenhum. Pula a ocorrência que o catch-up descartaria
     * ([ReminderCatchUp.isDiscarded]: repetida já concluída no dia), avançando no máximo
     * [MAX_DISCARDED_OCCURRENCES] vezes por tarefa. Desde a v1.8.0 (E1) é a MESMA conta que o
     * agendador usa ([scheduleNext], [rescheduleReminders]): o diagnóstico mostra o alarme marcado. Só leitura.
     */
    suspend fun nextReminderToDeliver(now: Long = clock.nowMillis(), zone: ZoneId = clock.zone()): Long? {
        val tasks = tasksToRemind(now)
        if (tasks.isEmpty()) return null
        val doneDays = completionDaysSince(tasks, dayOf(now, zone), zone)
        return tasks.mapNotNull { nextDelivered(it, now, zone, doneDays[it.id].orEmpty()) }.minOrNull()
    }

    /**
     * Próximo toque que será ENTREGUE: pula a ocorrência já satisfeita ([ReminderCatchUp.isDiscarded],
     * a pergunta única do ADR-0003, seção 9), inclusive a consumida adiantada (P3).
     */
    private fun nextDelivered(task: Task, now: Long, zone: ZoneId, doneDays: List<LocalDate>): Long? {
        var at = TaskSchedule.nextReminderMillis(task, now, zone) ?: return null
        repeat(MAX_DISCARDED_OCCURRENCES) {
            if (!ReminderCatchUp.isDiscarded(task, at, doneDays, zone)) return at
            at = TaskSchedule.nextReminderMillis(task, at, zone) ?: return null
        }
        return null
    }

    /**
     * Fecha a janela do catch-up antes de uma alteração ([beforeReminderChange]). Uma falha nele é
     * registrada e a alteração segue: perder a gravação da tarefa por causa de uma notificação seria
     * pior. No catch-up dos pontos de entrada a falha continua propagando.
     */
    private suspend fun closeReminderWindow() {
        try {
            beforeReminderChange()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Log.w(TAG, "Catch-up de lembretes falhou antes da alteração; a alteração segue", error)
        }
    }

    /** Sem repetição e já concluída (no dia dela ou depois): não lembra mais. */
    private suspend fun isFinished(task: Task): Boolean =
        TaskSchedule.isFinished(task, completionLogDao.lastCompletion(task.id), clock.zone())

    private companion object {
        const val TAG = "TaskRepository"
        /**
         * Limite de ocorrências puladas por tarefa no [nextReminderToDeliver]. Cada uma é um dia com
         * conclusão a partir de hoje; na prática é uma (a de hoje).
         */
        const val MAX_DISCARDED_OCCURRENCES = 32
    }
}
