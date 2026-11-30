package com.kalendrys.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.entity.CompletionLog
import com.kalendrys.app.data.local.entity.Task
import com.kalendrys.app.domain.RecurrenceUnit
import com.kalendrys.app.domain.ReminderRepeat
import com.kalendrys.app.domain.TaskSchedule
import com.kalendrys.app.domain.TaskTiming
import com.kalendrys.app.reminder.ReminderAlarm
import com.kalendrys.app.testutil.FakeAppClock
import com.kalendrys.app.testutil.FakeReminderScheduler
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Casos extras das repetidas no [TaskRepository] (v1.11.0, E2; ADR-0002 16.4, 16.5 e 17.5; ADR-0003,
 * seção 9), além do [TaskRepositoryRepetitionTest]:
 *
 * - C1 por superfície (Hoje, aba Tarefas, widget e notificação pedindo a mesma ocorrência, em
 *   qualquer ordem e ao mesmo tempo) e na virada do dia;
 * - C2: o desfazer apaga o registro pedido, mesmo não sendo o último, e devolve o lembrete; o desfazer
 *   do adiantado (A2) só apaga quando há ocorrência consumida, e uma vez;
 * - lembrete: só UMA ocorrência fica calada, o catch-up e o reagendamento contam dois registros do
 *   mesmo dia e do mesmo instante (lista, não conjunto);
 * - a oferta de concluir pela lista ([TaskRepository.linkedTasks]);
 * - uma simulação de 46 dias em oito tipos de repetição (semente fixa) conferida contra um modelo
 *   que lê TODOS os registros: o que grava, o alarme marcado, o catch-up e a pergunta da notificação.
 *
 * Inclui os ajustes da revisão da E2: sem ocorrência informada nunca se adianta (A1) e o desfazer do
 * adiantado depois que o dia vira ([TaskRepository.undoAheadCompletion], A2); e a ocorrência informada
 * NÃO futura que o registro não conclui cai na em aberto do dia do registro, a futura nunca (A3, ADR-0002 17.6).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TaskRepositoryRepetitionExtrasTest {

    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")

    // Segunda, 02/11/2026.
    private val monday = LocalDate.of(2026, 11, 2)
    private val tuesday = monday.plusDays(1)
    private val wednesday = monday.plusDays(2)
    private val thursday = monday.plusDays(3)
    private val sunday = monday.plusDays(6)
    private val nextMonday = monday.plusDays(7)
    private val nine: LocalTime = LocalTime.of(9, 0)

    /** O alarme que está marcado para cada tarefa agora (o último agendar, cancelar ou reagendar tudo). */
    private class TrackingScheduler(context: Context) : FakeReminderScheduler(context) {
        val current = ConcurrentHashMap<Long, Long>()

        override fun schedule(task: Task, triggerAt: Long) {
            super.schedule(task, triggerAt)
            current[task.id] = triggerAt
        }

        override fun cancel(taskId: Long) {
            super.cancel(taskId)
            current.remove(taskId)
        }

        override fun rescheduleAll(alarms: List<ReminderAlarm>) {
            super.rescheduleAll(alarms)
            current.clear()
            alarms.forEach { current[it.task.id] = it.triggerAt }
        }
    }

    private data class Kind(
        val name: String,
        val start: LocalDate,
        val repeat: ReminderRepeat,
        val every: Int = 1,
        val unit: RecurrenceUnit? = null,
        val byWeekdays: Int = 0,
    )

    private val daily = Kind("diária", monday, ReminderRepeat.DAILY)
    private val weekly = Kind("semanal", monday, ReminderRepeat.WEEKLY)

    private val kinds = listOf(
        daily,
        Kind("dias úteis", monday, ReminderRepeat.WEEKDAYS),
        weekly,
        Kind("mensal", monday, ReminderRepeat.MONTHLY),
        Kind("mensal do dia 31", LocalDate.of(2026, 10, 31), ReminderRepeat.MONTHLY),
        Kind("a cada 2 dias", monday, ReminderRepeat.CUSTOM, every = 2, unit = RecurrenceUnit.DAYS),
        Kind("a cada 2 semanas", monday, ReminderRepeat.CUSTOM, every = 2, unit = RecurrenceUnit.WEEKS),
        // Segunda e quinta.
        Kind("segunda e quinta", monday, ReminderRepeat.CUSTOM, byWeekdays = 0b0001001),
    )

    private lateinit var db: AppDatabase
    private lateinit var scheduler: TrackingScheduler
    private lateinit var clock: FakeAppClock
    private lateinit var repository: TaskRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        scheduler = TrackingScheduler(context)
        clock = FakeAppClock.at(monday.atTime(8, 0), zone)
        repository = TaskRepository(db.taskDao(), db.completionLogDao(), scheduler, db.shoppingItemDao(), clock = clock)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun millis(at: LocalDateTime) = at.atZone(zone).toInstant().toEpochMilli()

    private fun dayOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    private fun timeOf(millis: Long): LocalTime = Instant.ofEpochMilli(millis).atZone(zone).toLocalTime()

    /** Cria a tarefa às 8h do primeiro dia dela, com lembrete às 9h. */
    private suspend fun add(kind: Kind, listName: String? = null): Task {
        clock.setLocal(kind.start.atTime(8, 0))
        return repository.addTask(
            kind.name,
            timing = TaskTiming(
                date = kind.start,
                time = nine,
                repeat = kind.repeat,
                intervalEvery = kind.every,
                intervalUnit = kind.unit,
                byWeekdays = kind.byWeekdays,
            ),
            newListName = listName,
        )
    }

    private suspend fun logs(task: Task): List<CompletionLog> = db.completionLogDao().all().filter { it.taskId == task.id }

    private fun alarm(task: Task): Long? = scheduler.current[task.id]

    /**
     * Modelo da regra, independente do repositório: as ocorrências por varredura dia a dia, a janela
     * de cada uma contada sobre TODOS os registros (o repositório lê só a partir de uma data).
     */
    private inner class Model(task: Task) {
        val occurrences: List<LocalDate> =
            TaskSchedule.dueDate(task)!!.let { due -> (0L..500L).map(due::plusDays).filter { TaskSchedule.occursOn(task, it) } }

        private fun count(days: List<LocalDate>, from: LocalDate, until: LocalDate?) =
            days.count { !it.isBefore(from) && (until == null || it.isBefore(until)) }

        fun satisfied(occurrence: LocalDate, records: List<Long>): Boolean {
            val i = occurrences.indexOf(occurrence)
            if (i < 0) return false
            val days = records.map { dayOf(it) }
            return count(days, occurrences[i], occurrences.getOrNull(i + 1)) >= 1 ||
                (i > 0 && count(days, occurrences[i - 1], occurrences[i]) >= 2)
        }

        /** Há ocorrência consumida adiantada a devolver: a próxima, ou a de hoje sem registro na janela dela. */
        fun undoableAhead(today: LocalDate, records: List<Long>): Boolean {
            val i = occurrences.indexOfLast { !it.isAfter(today) }
            if (i < 0) return false
            val own = count(records.map { dayOf(it) }, occurrences[i], occurrences.getOrNull(i + 1))
            return own >= 2 || (occurrences[i] == today && own == 0 && satisfied(today, records))
        }

        /** Um registro em [at] conclui [occurrence]: não estava satisfeita e passa a estar. */
        fun completes(occurrence: LocalDate, at: Long, records: List<Long>): Boolean =
            !satisfied(occurrence, records) && satisfied(occurrence, records + at)

        /**
         * O que o repositório grava quando a superfície informa [occurrence] (A3, ADR-0002 17.6): se o
         * registro em [at] a conclui, é ela; senão, sendo ela NÃO futura para o dia do registro, a
         * reserva é a ocorrência EM ABERTO nesse dia (a mais recente até ele, ainda não satisfeita); a
         * futura que o registro não conclui não grava nada.
         */
        fun writes(occurrence: LocalDate, at: Long, records: List<Long>): Boolean {
            if (completes(occurrence, at, records)) return true
            val day = dayOf(at)
            if (occurrence.isAfter(day)) return false
            val open = current(day) ?: return false
            return completes(open, at, records)
        }

        fun current(today: LocalDate): LocalDate? = occurrences.lastOrNull { !it.isAfter(today) }

        fun next(today: LocalDate): LocalDate = occurrences.first { it.isAfter(today) }

        private fun reminder(occurrence: LocalDate) = millis(occurrence.atTime(nine))

        /** O próximo toque que tem de chegar: o primeiro depois de [now] de ocorrência não satisfeita. */
        fun nextAlarm(now: Long, records: List<Long>): Long? =
            occurrences.firstOrNull { reminder(it) > now && !satisfied(it, records) }?.let { reminder(it) }

        /** Toques vencidos em `(lastSeen, now]` de ocorrência não satisfeita. */
        fun dueReminders(lastSeen: Long, now: Long, records: List<Long>): List<Long> =
            occurrences.filter { reminder(it) > lastSeen && reminder(it) <= now && !satisfied(it, records) }.map { reminder(it) }
    }

    // ---- C1: por superfície ----

    // Como cada superfície chama o repositório para concluir a ocorrência que mostra.

    /** Hoje, na linha de hoje: o instante é o agora do relógio da tela. */
    private val fromToday: suspend (Task, LocalDate) -> Boolean = { task, occurrence ->
        repository.logCompletion(task.id, completedAt = clock.nowMillis(), now = clock.nowMillis(), occurrence = occurrence) != null
    }

    /** Aba Tarefas e widget: a ocorrência da linha, agora. */
    private val fromList: suspend (Task, LocalDate) -> Boolean = { task, occurrence ->
        repository.logCompletion(task.id, occurrence = occurrence) != null
    }

    /** Notificação: o dia em que ela tocou. */
    private val fromNotification: suspend (Task, LocalDate) -> Boolean = { task, occurrence ->
        repository.completeFromReminder(task.id, occurrence)
    }

    private val surfaces: List<Pair<String, suspend (Task, LocalDate) -> Boolean>> = listOf(
        Pair("Hoje", fromToday),
        Pair("aba Tarefas", fromList),
        Pair("widget", fromList),
        Pair("notificação", fromNotification),
    )

    private fun rotated(first: Int) = surfaces.drop(first) + surfaces.take(first)

    @Test
    fun `atrasada pedida pelas quatro superficies, em qualquer ordem - so a primeira grava e a proxima continua tocando`() = runBlocking {
        for (first in surfaces.indices) {
            val task = add(weekly)
            clock.setLocal(thursday.atTime(10, 0))
            // O que o catch-up já fez quando o lembrete de segunda tocou: o alarme é o da próxima.
            repository.rescheduleReminders()
            val order = rotated(first)

            val wrote = order.map { (_, complete) -> complete(task, monday) }

            assertEquals(order.map { it.first }.toString(), listOf(true, false, false, false), wrote)
            assertEquals(1, logs(task).size)
            assertNull("a notificação da atrasada não reaparece", repository.taskForReminder(task.id, occurrenceDay = monday))
            assertEquals("a de 09/11 não foi consumida", millis(nextMonday.atTime(nine)), alarm(task))
            repository.deleteTask(task)
        }
    }

    @Test
    fun `a de hoje, ja com a notificacao na tela, pedida pelas quatro superficies - so a primeira grava`() = runBlocking {
        for (first in surfaces.indices) {
            val task = add(weekly)
            clock.setLocal(monday.atTime(10, 0))
            val order = rotated(first)

            val wrote = order.map { (_, complete) -> complete(task, monday) }

            assertEquals(order.map { it.first }.toString(), listOf(true, false, false, false), wrote)
            assertEquals(listOf(clock.nowMillis()), logs(task).map { it.completedAt })
            assertEquals(millis(nextMonday.atTime(nine)), alarm(task))
            repository.deleteTask(task)
        }
    }

    @Test
    fun `quatro superficies ao mesmo tempo na mesma atrasada, vinte rodadas - um registro e a proxima nao e consumida`() = runBlocking {
        repeat(20) { round ->
            val task = add(weekly)
            clock.setLocal(thursday.atTime(10, 0))
            repository.rescheduleReminders()

            val wrote = (0 until 12).map { i -> async(Dispatchers.Default) { surfaces[i % surfaces.size].second(task, monday) } }.awaitAll()

            assertEquals("rodada $round", 1, wrote.count { it })
            assertEquals("rodada $round", 1, logs(task).size)
            assertEquals("rodada $round", millis(nextMonday.atTime(nine)), alarm(task))
            repository.deleteTask(task)
        }
    }

    @Test
    fun `widget na atrasada e detalhe na proxima ao mesmo tempo - a atrasada fica feita e o alarme segue os registros`() = runBlocking {
        repeat(20) { round ->
            val task = add(weekly)
            val model = Model(task)
            clock.setLocal(thursday.atTime(10, 0))

            val ids = listOf(monday, nextMonday, monday, nextMonday)
                .map { occurrence -> async(Dispatchers.Default) { repository.logCompletion(task.id, occurrence = occurrence) } }
                .awaitAll()

            val records = logs(task).map { it.completedAt }
            assertEquals("rodada $round: um registro por chamada que gravou", ids.count { it != null }, records.size)
            assertTrue("rodada $round: $records", records.size in 1..2)
            assertTrue("rodada $round", model.satisfied(monday, records))
            // Com dois registros a de 09/11 foi adiantada (o detalhe chegou depois do widget); com um, não.
            assertEquals("rodada $round", model.nextAlarm(clock.nowMillis(), records), alarm(task))
            repository.deleteTask(task)
        }
    }

    @Test
    fun `diaria - notificacao de ontem e widget de hoje ao mesmo tempo gravam um registro em cada dia`() = runBlocking {
        repeat(10) { round ->
            val task = add(daily)
            clock.setLocal(tuesday.atTime(8, 0))

            (0 until 6).map { i ->
                async(Dispatchers.Default) {
                    if (i % 2 == 0) repository.completeFromReminder(task.id, monday) else repository.logCompletion(task.id, occurrence = tuesday) != null
                }
            }.awaitAll()

            assertEquals("rodada $round", listOf(monday, tuesday), logs(task).map { dayOf(it.completedAt) })
            // A de hoje (9h, ainda não tocou) está feita: o alarme é o de amanhã.
            assertEquals("rodada $round", millis(wednesday.atTime(nine)), alarm(task))
            repository.deleteTask(task)
        }
    }

    // ---- C1: virada do dia ----

    @Test
    fun `diaria na virada - a de ontem ja feita e a de hoje sao ocorrencias diferentes, uma gravacao cada`() = runBlocking {
        val task = add(daily)
        clock.setLocal(tuesday.atTime(23, 59, 59, 999_000_000))
        assertNotNull(repository.logCompletion(task.id, occurrence = tuesday))
        assertNull(repository.logCompletion(task.id, occurrence = tuesday))

        clock.setLocal(wednesday.atStartOfDay())
        // A notificação de ontem, já feita, só dispensa o aviso.
        assertFalse(repository.completeFromReminder(task.id, tuesday))
        assertEquals(1, logs(task).size)
        // Tela que ainda mostra a linha de ontem, tocada depois da meia-noite: o toque não se perde,
        // conclui a em aberto de hoje (A3), uma vez só.
        assertNotNull(repository.logCompletion(task.id, occurrence = tuesday))
        assertNull(repository.logCompletion(task.id, occurrence = tuesday))
        assertNull(repository.logCompletion(task.id, occurrence = wednesday))

        assertEquals(listOf(tuesday, wednesday), logs(task).map { dayOf(it.completedAt) })
        assertEquals(millis(thursday.atTime(nine)), alarm(task))
    }

    @Test
    fun `diaria na virada - tela de ontem tocada hoje conclui a em aberto de hoje, e o registro e de hoje`() = runBlocking {
        val task = add(daily)
        clock.setLocal(wednesday.atStartOfDay())
        repository.rescheduleReminders()

        // A linha mostrava a ocorrência de terça; um registro agora (quarta) não a satisfaz: vale a de hoje (A3).
        assertNotNull(repository.logCompletion(task.id, occurrence = tuesday))

        assertEquals(listOf(clock.nowMillis()), logs(task).map { it.completedAt })
        assertNull("a de hoje ficou feita", repository.taskForReminder(task.id, occurrenceDay = wednesday))
        assertNotNull("a de terça não foi feita por esse registro", repository.taskForReminder(task.id, occurrenceDay = tuesday))
        assertEquals("o lembrete de hoje sai; o de amanhã fica", millis(thursday.atTime(nine)), alarm(task))
    }

    @Test
    fun `ocorrencia futura que o registro nao conclui nunca cai na em aberto`() = runBlocking {
        for (kind in kinds) {
            val task = add(kind)
            val model = Model(task)
            // Dia da primeira ocorrência, em aberto: pedir a seguinte não grava nada, nem a de hoje.
            assertNull(kind.name, repository.logCompletion(task.id, occurrence = model.next(kind.start)))
            assertFalse(kind.name, repository.completeFromReminder(task.id, model.next(kind.start)))
            assertTrue(kind.name, logs(task).isEmpty())
            repository.deleteTask(task)
        }
    }

    @Test
    fun `notificacao cujo dia nao e dia da tarefa conclui a em aberto - sem dia, data editada e dia qualquer`() = runBlocking {
        // Notificação antiga, sem o dia, tocada na quinta: a atrasada de segunda.
        val noDay = add(weekly)
        clock.setLocal(thursday.atTime(10, 0))
        assertTrue(repository.completeFromReminder(noDay.id, null))
        assertFalse(repository.completeFromReminder(noDay.id, null))
        assertEquals(listOf(clock.nowMillis()), logs(noDay).map { it.completedAt })
        assertNull(repository.taskForReminder(noDay.id, occurrenceDay = monday))
        repository.deleteTask(noDay)

        // Notificação de quarta (não é dia da tarefa), tocada na quinta: grava na quarta, na janela da de segunda.
        val otherDay = add(weekly)
        clock.setLocal(thursday.atTime(10, 0))
        assertTrue(repository.completeFromReminder(otherDay.id, wednesday))
        assertFalse(repository.completeFromReminder(otherDay.id, wednesday))
        assertEquals(listOf(millis(wednesday.atTime(10, 0))), logs(otherDay).map { it.completedAt })
        assertNull(repository.taskForReminder(otherDay.id, occurrenceDay = monday))
        assertNotNull("a seguinte não foi consumida", repository.taskForReminder(otherDay.id, occurrenceDay = nextMonday))
    }

    @Test
    fun `semanal - tela de segunda tocada na terca conclui a de segunda, e nao a seguinte`() = runBlocking {
        val task = add(weekly)
        clock.setLocal(tuesday.atTime(0, 0, 1))

        assertNotNull(repository.logCompletion(task.id, occurrence = monday))

        assertNull(repository.taskForReminder(task.id, occurrenceDay = monday))
        assertNotNull(repository.taskForReminder(task.id, occurrenceDay = nextMonday))
        assertEquals(millis(nextMonday.atTime(nine)), alarm(task))
    }

    // ---- C2: desfazer ----

    @Test
    fun `desfazer apaga o registro pedido mesmo nao sendo o ultimo, e a ocorrencia adiantada volta a tocar`() = runBlocking {
        val task = add(weekly)
        val first = repository.logCompletion(task.id, occurrence = monday)!!
        clock.setLocal(sunday.atTime(10, 0))
        val ahead = repository.logCompletion(task.id, occurrence = nextMonday)!!
        assertEquals(millis(monday.plusDays(14).atTime(nine)), alarm(task))

        // Desfaz o PRIMEIRO: sobra um registro na janela de 02/11, que só satisfaz a de 02/11.
        repository.undoCompletion(first)

        assertEquals(listOf(ahead), logs(task).map { it.id })
        assertNull(repository.taskForReminder(task.id, occurrenceDay = monday))
        assertNotNull(repository.taskForReminder(task.id, occurrenceDay = nextMonday))
        assertEquals(millis(nextMonday.atTime(nine)), alarm(task))

        // Desfazer de novo o mesmo registro, ou um que não existe, não apaga outro.
        repository.undoCompletion(first)
        repository.undoCompletion(987_654L)
        assertEquals(listOf(ahead), logs(task).map { it.id })

        repository.undoCompletion(ahead)
        assertTrue(logs(task).isEmpty())
        assertNotNull("a de 02/11 volta a ficar em aberto", repository.taskForReminder(task.id, occurrenceDay = monday))
        assertEquals(millis(nextMonday.atTime(nine)), alarm(task))
    }

    @Test
    fun `desfazer o adiantado no dia da ocorrencia, antes do horario, devolve o lembrete de hoje`() = runBlocking {
        val task = add(weekly)
        repository.logCompletion(task.id, occurrence = monday)
        clock.setLocal(sunday.atTime(10, 0))
        val ahead = repository.logCompletion(task.id, occurrence = nextMonday)!!
        clock.setLocal(nextMonday.atTime(8, 0))
        repository.rescheduleReminders()
        assertEquals("consumida: hoje não toca", millis(monday.plusDays(14).atTime(nine)), alarm(task))

        repository.undoCompletion(ahead)

        assertEquals(millis(nextMonday.atTime(nine)), alarm(task))
        assertEquals(millis(nextMonday.atTime(nine)), repository.nextReminderToDeliver())
    }

    @Test
    fun `desfazer o adiantado depois do horario da ocorrencia - ela volta a ficar em aberto e o alarme e o da seguinte`() = runBlocking {
        val task = add(weekly)
        repository.logCompletion(task.id, occurrence = monday)
        clock.setLocal(sunday.atTime(10, 0))
        val ahead = repository.logCompletion(task.id, occurrence = nextMonday)!!
        clock.setLocal(nextMonday.atTime(10, 0))
        assertNull(repository.taskForReminder(task.id, occurrenceDay = nextMonday))

        repository.undoCompletion(ahead)

        assertNotNull(repository.taskForReminder(task.id, occurrenceDay = nextMonday))
        assertEquals(millis(monday.plusDays(14).atTime(nine)), alarm(task))
        // E pode ser concluída de novo, uma vez.
        assertNotNull(repository.logCompletion(task.id, occurrence = nextMonday))
        assertNull(repository.logCompletion(task.id, occurrence = nextMonday))
    }

    @Test
    fun `desfazer o adiantado no dia consumido apaga so o registro que adiantou, uma vez, e o lembrete de hoje volta`() = runBlocking {
        val task = add(weekly)
        val first = repository.logCompletion(task.id, occurrence = monday)!!
        clock.setLocal(sunday.atTime(10, 0))
        val ahead = repository.logCompletion(task.id, occurrence = nextMonday)!!
        clock.setLocal(nextMonday.atTime(8, 0))
        repository.rescheduleReminders()

        assertEquals(ahead, repository.undoAheadCompletion(task.id))

        assertEquals(listOf(first), logs(task).map { it.id })
        assertEquals(millis(nextMonday.atTime(nine)), alarm(task))
        // Nada mais consumido: outro toque não apaga a conclusão de 02/11.
        assertNull(repository.undoAheadCompletion(task.id))
        assertEquals(listOf(first), logs(task).map { it.id })
    }

    @Test
    fun `desfazer o adiantado sem ocorrencia consumida nao apaga nada`() = runBlocking {
        val task = add(weekly)
        repository.logCompletion(task.id, occurrence = monday)
        clock.setLocal(wednesday.atTime(10, 0))

        assertNull("feita na janela, nada adiantado", repository.undoAheadCompletion(task.id))
        assertEquals(1, logs(task).size)

        // Tarefa única concluída: não é com este desfazer.
        val single = repository.addTask("Única", timing = TaskTiming(date = wednesday))
        repository.logCompletion(single.id)
        assertNull(repository.undoAheadCompletion(single.id))
        assertEquals(1, logs(single).size)
    }

    @Test
    fun `sem ocorrencia informada nunca adianta - tres toques na atrasada gravam um registro`() = runBlocking {
        for (kind in kinds) {
            val task = add(kind)
            val model = Model(task)
            val (first, second) = model.occurrences
            clock.setLocal(second.atTime(7, 0).minusDays(if (first.plusDays(1) == second) 0 else 1))
            val today = dayOf(clock.nowMillis())
            val open = model.current(today)!!

            val ids = List(3) { repository.logCompletion(task.id) }

            assertEquals(kind.name, 1, ids.count { it != null })
            val records = logs(task).map { it.completedAt }
            assertEquals(kind.name, 1, records.size)
            assertTrue(kind.name, model.satisfied(open, records))
            assertFalse("${kind.name}: a seguinte não foi consumida", model.satisfied(model.next(today), records))
            repository.deleteTask(task)
        }
    }

    // ---- Lembrete e catch-up ----

    @Test
    fun `so uma ocorrencia fica calada - a seguinte a consumida toca e entra no catch-up`() = runBlocking {
        val task = add(weekly)
        repository.logCompletion(task.id, occurrence = monday)
        clock.setLocal(sunday.atTime(10, 0))
        repository.logCompletion(task.id, occurrence = nextMonday)
        val in2Weeks = monday.plusDays(14)

        val (plan, tasks) = repository.reminderCatchUpPlan(millis(sunday.atTime(20, 0)), millis(in2Weeks.atTime(9, 10)), zone)

        assertEquals(listOf(millis(in2Weeks.atTime(nine))), plan.late.map { it.firedAt })
        assertEquals("a de 09/11, consumida, não conta como perdida", 0, plan.missedCount)
        assertEquals(setOf(task.id), tasks.keys)
    }

    @Test
    fun `desfeito o adiantado, a ocorrencia volta ao catch-up`() = runBlocking {
        val task = add(weekly)
        repository.logCompletion(task.id, occurrence = monday)
        clock.setLocal(sunday.atTime(10, 0))
        val ahead = repository.logCompletion(task.id, occurrence = nextMonday)!!
        val lastSeen = millis(sunday.atTime(20, 0))
        val now = millis(nextMonday.atTime(9, 10))
        assertTrue(repository.reminderCatchUpPlan(lastSeen, now, zone).first.isEmpty)

        repository.undoCompletion(ahead)

        val (plan, _) = repository.reminderCatchUpPlan(lastSeen, now, zone)
        assertEquals(listOf(task.id to millis(nextMonday.atTime(nine))), plan.late.map { it.taskId to it.firedAt })
    }

    @Test
    fun `dois registros no mesmo instante contam dois - catch-up, reagendamento e diagnostico`() = runBlocking {
        val task = add(weekly)
        // Mesmo relógio parado: os dois registros têm o MESMO instante (um conjunto de instantes guardaria um).
        assertNotNull(repository.logCompletion(task.id, occurrence = monday))
        assertNotNull(repository.logCompletion(task.id, occurrence = nextMonday))
        assertNull(repository.logCompletion(task.id, occurrence = nextMonday))
        val records = logs(task)
        assertEquals(2, records.size)
        assertEquals(1, records.map { it.completedAt }.distinct().size)
        val in2Weeks = millis(monday.plusDays(14).atTime(nine))
        assertEquals(in2Weeks, alarm(task))

        assertTrue(repository.reminderCatchUpPlan(millis(sunday.atTime(20, 0)), millis(nextMonday.atTime(12, 0)), zone).first.isEmpty)
        assertNull(repository.taskForReminder(task.id, occurrenceDay = nextMonday))

        clock.setLocal(tuesday.atTime(10, 0))
        repository.rescheduleReminders()
        assertEquals(in2Weeks, alarm(task))
        assertEquals(in2Weeks, repository.nextReminderToDeliver())
    }

    @Test
    fun `atrasada concluida dias depois - o lembrete da proxima nao e calado`() = runBlocking {
        for (kind in kinds.filterNot { it == daily }) {
            val task = add(kind)
            val model = Model(task)
            val (first, second) = model.occurrences
            // Dia útil e "a cada 2 dias" têm ocorrências coladas ou a um dia: aí não há dia de atraso.
            val late = first.plusDays(1).takeIf { it.isBefore(second) }
            if (late == null) {
                repository.deleteTask(task)
                continue
            }
            clock.setLocal(late.atTime(18, 0))

            assertNotNull(kind.name, repository.logCompletion(task.id, occurrence = first))

            assertEquals(kind.name, millis(second.atTime(nine)), alarm(task))
            assertNull(kind.name, repository.taskForReminder(task.id, occurrenceDay = first))
            assertNotNull(kind.name, repository.taskForReminder(task.id, occurrenceDay = second))
            repository.deleteTask(task)
        }
    }

    // ---- Oferta de concluir pela lista ----

    @Test
    fun `oferta da lista - pendente so com ocorrencia em aberto, e o aceite conclui a atrasada`() = runBlocking {
        val task = add(weekly, listName = "Feira")
        val listId = task.shoppingListId!!
        suspend fun pending() = repository.linkedTasks(listId).single().pending

        assertTrue("hoje é dia dela", pending())
        clock.setLocal(thursday.atTime(10, 0))
        assertTrue("atrasada", pending())

        // O aceite da oferta não diz a ocorrência: conclui a que está em aberto.
        assertNotNull(repository.logCompletion(task.id))
        assertFalse("feita na janela", pending())
        assertNull(repository.taskForReminder(task.id, occurrenceDay = monday))

        clock.setLocal(sunday.atTime(10, 0))
        assertNotNull(repository.logCompletion(task.id, occurrence = nextMonday))
        clock.setLocal(nextMonday.atTime(10, 0))
        assertFalse("ocorrência de hoje consumida adiantada", pending())
        clock.setLocal(monday.plusDays(14).atTime(8, 0))
        assertTrue("só uma foi consumida", pending())
    }

    @Test
    fun `oferta da lista - repetida antes da primeira ocorrencia nao e oferecida`() = runBlocking {
        val later = add(weekly.copy(start = nextMonday), listName = "Depois")
        clock.setLocal(thursday.atTime(10, 0))

        assertFalse(repository.linkedTasks(later.shoppingListId!!).single().pending)
    }

    // ---- Simulação contra o modelo ----

    @Test
    fun `simulacao de 46 dias em oito tipos - gravacao, alarme, catch-up e notificacao conferem com o modelo`() = runBlocking {
        val random = Random(1116)
        for (kind in kinds) {
            val task = add(kind)
            val model = Model(task)
            var lastSeen = clock.nowMillis()
            assertEquals(kind.name, model.nextAlarm(lastSeen, emptyList()), alarm(task))
            for (offset in 0L..45L) {
                val day = kind.start.plusDays(offset)
                val moments = listOf(LocalTime.of(8, 30), nine, LocalTime.of(12, 15), LocalTime.of(23, 59)).filter { random.nextInt(3) == 0 }
                for (time in moments) {
                    clock.setLocal(day.atTime(time))
                    val now = clock.nowMillis()
                    val where = "${kind.name} em $day $time"

                    // O que venceu desde a última olhada e não está satisfeito é o que o catch-up vê.
                    val due = model.dueReminders(lastSeen, now, logs(task).map { it.completedAt })
                    val (plan, _) = repository.reminderCatchUpPlan(lastSeen, now, zone)
                    assertEquals("catch-up vazio, $where", due.isEmpty(), plan.isEmpty)
                    plan.late.singleOrNull()?.let { assertEquals("catch-up, $where", due.last(), it.firedAt) }
                    lastSeen = now
                    repository.rescheduleReminders()
                    assertAlarm(where, task, model)

                    repeat(random.nextInt(4)) { act(random, task, model, where) }

                    val records = logs(task).map { it.completedAt }
                    for (asked in listOfNotNull(day, day.minusDays(1), model.current(day), model.next(day))) {
                        assertEquals(
                            "notificação de $asked, $where",
                            model.satisfied(asked, records),
                            repository.taskForReminder(task.id, occurrenceDay = asked) == null,
                        )
                    }
                }
            }
            repository.deleteTask(task)
        }
    }

    private suspend fun assertAlarm(where: String, task: Task, model: Model) {
        val expected = model.nextAlarm(clock.nowMillis(), logs(task).map { it.completedAt })
        assertEquals("alarme marcado, $where", expected, alarm(task))
        assertEquals("diagnóstico, $where", expected, repository.nextReminderToDeliver())
    }

    /** Uma ação sorteada de uma superfície, conferida contra o [model] com todos os registros. */
    private suspend fun act(random: Random, task: Task, model: Model, where: String) {
        val now = clock.nowMillis()
        val today = dayOf(now)
        val before = logs(task)
        val records = before.map { it.completedAt }
        when (random.nextInt(6)) {
            // Aba Tarefas, widget, linha de hoje da Hoje: a ocorrência da tela (às vezes velha), agora.
            0 -> {
                val target = target(random, model, today)
                val id = repository.logCompletion(task.id, occurrence = target)
                assertWrote("$where, concluir $target", model.writes(target, now, records), id != null, id, now, before, task)
                assertNull("$where, repetir $target", repository.logCompletion(task.id, occurrence = target))
            }
            // Notificação: o dia em que ela tocou; dia passado grava naquele dia, na hora de agora.
            1 -> {
                val day = target(random, model, today)
                val at = if (day.isBefore(today)) millis(day.atTime(timeOf(now))) else now
                val wrote = repository.completeFromReminder(task.id, day)
                // A ocorrência da notificação já satisfeita só dispensa o aviso; senão vale a regra de sempre (com a reserva).
                val expected = !model.satisfied(day, records) && model.writes(day, at, records)
                assertWrote("$where, notificação de $day", expected, wrote, null, at, before, task)
                assertFalse("$where, repetir a notificação de $day", repository.completeFromReminder(task.id, day))
            }
            // Hoje, linha de um dia passado: grava naquele dia.
            2 -> {
                val day = today.minusDays(random.nextLong(1, 9))
                val at = millis(day.atTime(timeOf(now)))
                val id = repository.logCompletion(task.id, completedAt = at, now = now, occurrence = day)
                assertWrote("$where, Hoje no dia $day", model.writes(day, at, records), id != null, id, at, before, task)
                assertNull("$where, repetir a Hoje no dia $day", repository.logCompletion(task.id, completedAt = at, now = now, occurrence = day))
            }
            // Detalhe e oferta da lista: sem ocorrência. Com a ocorrência em aberto por fazer, é ela.
            3 -> {
                val open = model.current(today)?.takeUnless { model.satisfied(it, records) }
                val id = repository.logCompletion(task.id)
                // Sem nada em aberto não grava: sem ocorrência informada nunca se adianta (A1).
                assertWrote("$where, sem ocorrência com $open em aberto", open != null, id != null, id, now, before, task)
                assertNull("$where, repetir sem ocorrência", repository.logCompletion(task.id))
            }
            // Desfazer do adiantado (detalhe e Hoje, A2): só com ocorrência consumida; apaga o mais recente.
            4 -> {
                val latest = before.maxWithOrNull(compareBy<CompletionLog> { it.completedAt }.thenBy { it.id })
                val expected = latest?.id?.takeIf { model.undoableAhead(today, records) }
                assertEquals("$where, desfazer o adiantado", expected, repository.undoAheadCompletion(task.id))
                assertEquals(
                    "$where, desfazer o adiantado",
                    before.filterNot { it.id == expected }.map { it.id }.toSet(),
                    logs(task).map { it.id }.toSet(),
                )
            }
            else -> {
                val victim = before.randomOrNull(random)
                repository.undoCompletion(victim?.id ?: 987_654L)
                assertEquals("$where, desfazer", before.filterNot { it.id == victim?.id }.map { it.id }.toSet(), logs(task).map { it.id }.toSet())
            }
        }
        assertAlarm(where, task, model)
    }

    private fun target(random: Random, model: Model, today: LocalDate): LocalDate = when (random.nextInt(6)) {
        0, 1 -> model.current(today) ?: today
        2 -> model.next(today)
        3 -> model.current(today)?.let { current -> model.occurrences.lastOrNull { it.isBefore(current) } } ?: today
        4 -> today
        else -> today.plusDays(random.nextLong(-10, 11))
    }

    /** Gravou se, e só se, era esperado; e gravou UM registro, no instante [at] (com o id devolvido, se houver). */
    private suspend fun assertWrote(
        message: String,
        expected: Boolean,
        wrote: Boolean,
        id: Long?,
        at: Long,
        before: List<CompletionLog>,
        task: Task,
    ) {
        assertEquals(message, expected, wrote)
        val old = before.map { it.id }.toSet()
        val added = logs(task).filterNot { it.id in old }
        assertEquals("$message: nenhum registro some", old.size + added.size, logs(task).size)
        if (!wrote) {
            assertTrue("$message: nada gravado", added.isEmpty())
            return
        }
        assertEquals("$message: um registro", 1, added.size)
        assertEquals("$message: instante", at, added.single().completedAt)
        if (id != null) assertEquals("$message: id devolvido", id, added.single().id)
    }
}
