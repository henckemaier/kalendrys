package com.kalendrys.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.entity.Task
import com.kalendrys.app.domain.ReminderRepeat
import com.kalendrys.app.domain.TaskTiming
import com.kalendrys.app.testutil.FakeAppClock
import com.kalendrys.app.testutil.FakeReminderScheduler
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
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
 * Repetidas no [TaskRepository] (v1.11.0, ADR-0002 16.4/16.5; ADR-0003, seção 9; condições do Esquadro
 * na E2): concluir idempotente por ocorrência (C1), desfazer só o registro gravado (C2), adiantado antes
 * da primeira ocorrência (L1) e o lembrete da ocorrência consumida adiantada (P3).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TaskRepositoryRepetitionTest {

    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")

    // Segunda, 02/11/2026.
    private val monday = LocalDate.of(2026, 11, 2)
    private val nextMonday = monday.plusDays(7)
    private val sunday = monday.plusDays(6)

    private lateinit var db: AppDatabase
    private lateinit var scheduler: FakeReminderScheduler
    private lateinit var clock: FakeAppClock
    private lateinit var repository: TaskRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        scheduler = FakeReminderScheduler(context)
        clock = FakeAppClock.at(monday.atTime(8, 0), zone)
        repository = TaskRepository(db.taskDao(), db.completionLogDao(), scheduler, db.shoppingItemDao(), clock = clock)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun millis(at: LocalDateTime) = at.atZone(zone).toInstant().toEpochMilli()

    private suspend fun weekly(start: LocalDate = monday): Task =
        repository.addTask("Semanal", timing = TaskTiming(date = start, time = LocalTime.of(9, 0), repeat = ReminderRepeat.WEEKLY))

    private suspend fun records(task: Task) = db.completionLogDao().all().filter { it.taskId == task.id }

    private fun lastAlarm(task: Task) = scheduler.scheduled.last { it.task.id == task.id }.triggerAt

    // ---- C1: idempotente por ocorrência ----

    @Test
    fun `concluir a mesma ocorrencia duas vezes grava um registro so`() = runTest {
        val task = weekly()
        assertNotNull(repository.logCompletion(task.id, occurrence = monday))
        assertNull(repository.logCompletion(task.id, occurrence = monday))
        assertEquals(1, records(task).size)
    }

    @Test
    fun `duas conclusoes simultaneas da mesma ocorrencia gravam uma`() = runTest {
        val task = weekly()
        val ids = (1..2).map { async(Dispatchers.Default) { repository.logCompletion(task.id, occurrence = monday) } }.awaitAll()
        assertEquals(1, ids.count { it != null })
        assertEquals(1, records(task).size)
    }

    @Test
    fun `sem ocorrencia informada conclui a que o estado oferece no dia do registro`() = runTest {
        val task = weekly()
        assertNotNull(repository.logCompletion(task.id))
        // Hoje já concluída: o estado não oferece nada (a próxima adiantada é pelo detalhe, no dia seguinte).
        assertNull(repository.logCompletion(task.id))
        assertEquals(1, records(task).size)
    }

    @Test
    fun `concluir a atrasada grava agora e ela sai das atrasadas`() = runTest {
        val task = weekly()
        clock.setLocal(monday.plusDays(3).atTime(10, 0))
        assertNotNull(repository.logCompletion(task.id, occurrence = monday))
        assertEquals(clock.nowMillis(), records(task).single().completedAt)
    }

    @Test
    fun `tela desatualizada pedindo a proxima com a atual em aberto nao grava`() = runTest {
        val task = weekly()
        clock.setLocal(monday.plusDays(2).atTime(10, 0))
        // A atual (02/11) está atrasada; um registro agora satisfaria ela, não a de 09/11.
        assertNull(repository.logCompletion(task.id, occurrence = nextMonday))
        assertTrue(records(task).isEmpty())
    }

    @Test
    fun `L1 - adiantado antes da primeira ocorrencia nao grava`() = runTest {
        val task = weekly(start = nextMonday)
        assertNull(repository.logCompletion(task.id, occurrence = nextMonday))
        assertNull(repository.logCompletion(task.id))
        assertTrue(records(task).isEmpty())
    }

    @Test
    fun `retroativa de dia passado conclui a ocorrencia daquele dia`() = runTest {
        val daily = repository.addTask("Diária", timing = TaskTiming(date = monday, time = LocalTime.of(9, 0), repeat = ReminderRepeat.DAILY))
        clock.setLocal(monday.plusDays(1).atTime(10, 0))
        val yesterdayAt = millis(monday.atTime(10, 0))
        assertNotNull(repository.logCompletion(daily.id, completedAt = yesterdayAt, occurrence = monday))
        assertNull(repository.logCompletion(daily.id, completedAt = yesterdayAt, occurrence = monday))
        // Hoje continua em aberto.
        assertNotNull(repository.logCompletion(daily.id, occurrence = monday.plusDays(1)))
    }

    // ---- P3 + C2: o lembrete da consumida e o desfazer ----

    @Test
    fun `concluida na vespera a proxima nao toca e desfeita volta a tocar`() = runTest {
        val task = weekly()
        repository.logCompletion(task.id, occurrence = monday)
        clock.setLocal(sunday.atTime(10, 0))
        val ahead = repository.logCompletion(task.id, occurrence = nextMonday)
        assertNotNull(ahead)
        // O alarme pula 09/11 (consumida) e vai para 16/11.
        assertEquals(millis(monday.plusDays(14).atTime(9, 0)), lastAlarm(task))

        repository.undoCompletion(ahead!!)
        // C2: só o registro adiantado sai; o de 02/11 fica.
        assertEquals(listOf(millis(monday.atTime(8, 0))), records(task).map { it.completedAt })
        assertEquals(millis(nextMonday.atTime(9, 0)), lastAlarm(task))
    }

    @Test
    fun `concluida no proprio dia antes do horario - comportamento de sempre`() = runTest {
        val task = weekly()
        repository.logCompletion(task.id, occurrence = monday)
        // A de hoje (9h, ainda não tocou) sai; a próxima é a da semana que vem.
        assertEquals(millis(nextMonday.atTime(9, 0)), lastAlarm(task))
    }

    @Test
    fun `notificacao da ocorrencia consumida nao conclui de novo`() = runTest {
        val task = weekly()
        repository.logCompletion(task.id, occurrence = monday)
        clock.setLocal(sunday.atTime(10, 0))
        repository.logCompletion(task.id, occurrence = nextMonday)
        clock.setLocal(nextMonday.atTime(9, 5))
        assertNull(repository.taskForReminder(task.id, occurrenceDay = nextMonday))
        assertFalse(repository.completeFromReminder(task.id, nextMonday))
        assertEquals(2, records(task).size)
    }

    @Test
    fun `catch-up descarta a ocorrencia consumida adiantada`() = runTest {
        val task = weekly()
        repository.logCompletion(task.id, occurrence = monday)
        clock.setLocal(sunday.atTime(10, 0))
        repository.logCompletion(task.id, occurrence = nextMonday)
        val lastSeen = millis(sunday.atTime(20, 0))
        val now = millis(nextMonday.atTime(12, 0))
        val (plan, _) = repository.reminderCatchUpPlan(lastSeen, now, zone)
        assertTrue(plan.late.isEmpty())
        assertEquals(0, plan.missedCount)
    }

    @Test
    fun `catch-up entrega a ocorrencia nao consumida`() = runTest {
        val task = weekly()
        repository.logCompletion(task.id, occurrence = monday)
        val lastSeen = millis(sunday.atTime(20, 0))
        val now = millis(nextMonday.atTime(9, 30))
        val (plan, _) = repository.reminderCatchUpPlan(lastSeen, now, zone)
        assertEquals(listOf(task.id), plan.late.map { it.taskId })
    }

    // ---- A1 do Esquadro na E2: sem ocorrência informada nunca adianta ----

    @Test
    fun `A1 - atrasada com duas chamadas sem ocorrencia grava um registro`() = runTest {
        val task = weekly()
        clock.setLocal(monday.plusDays(3).atTime(10, 0))
        assertNotNull(repository.logCompletion(task.id))
        // A atrasada foi feita; sem ocorrência informada a próxima não é adiantada.
        assertNull(repository.logCompletion(task.id))
        assertEquals(1, records(task).size)
    }

    @Test
    fun `A1 - sem ocorrencia com a atual feita nao adianta a proxima`() = runTest {
        val task = weekly()
        repository.logCompletion(task.id, occurrence = monday)
        clock.setLocal(monday.plusDays(3).atTime(10, 0))
        assertNull(repository.logCompletion(task.id))
        assertEquals(1, records(task).size)
    }

    @Test
    fun `A1 - adiantar com a ocorrencia explicita duas vezes grava um`() = runTest {
        val task = weekly()
        repository.logCompletion(task.id, occurrence = monday)
        clock.setLocal(monday.plusDays(3).atTime(10, 0))
        assertNotNull(repository.logCompletion(task.id, occurrence = nextMonday))
        assertNull(repository.logCompletion(task.id, occurrence = nextMonday))
        assertEquals(2, records(task).size)
    }

    // ---- A2 do Esquadro na E2: desfazer o adiantado depois que o dia vira ----

    @Test
    fun `A2 - adiantada ontem, desfeita hoje - a ocorrencia e o lembrete voltam`() = runTest {
        val task = weekly()
        repository.logCompletion(task.id, occurrence = monday)
        clock.setLocal(sunday.atTime(10, 0))
        val ahead = repository.logCompletion(task.id, occurrence = nextMonday)
        assertNotNull(ahead)
        // O dia vira: segunda 09/11, antes do horário. A de hoje está consumida, sem registro de hoje.
        clock.setLocal(nextMonday.atTime(8, 0))
        assertEquals(ahead, repository.undoAheadCompletion(task.id))
        assertEquals(listOf(millis(monday.atTime(8, 0))), records(task).map { it.completedAt })
        // A ocorrência de hoje volta (não satisfeita) e o lembrete dela volta a ser agendado.
        assertNotNull(repository.taskForReminder(task.id, occurrenceDay = nextMonday))
        assertEquals(millis(nextMonday.atTime(9, 0)), lastAlarm(task))
    }

    @Test
    fun `A2 - adiantada ontem com a proxima ainda por vir tambem desfaz`() = runTest {
        val task = weekly()
        repository.logCompletion(task.id, occurrence = monday)
        clock.setLocal(monday.plusDays(3).atTime(10, 0))
        val ahead = repository.logCompletion(task.id, occurrence = nextMonday)
        clock.setLocal(monday.plusDays(4).atTime(10, 0))
        assertEquals(ahead, repository.undoAheadCompletion(task.id))
        assertEquals(millis(nextMonday.atTime(9, 0)), lastAlarm(task))
    }

    @Test
    fun `A2 - sem adiantado nao ha o que desfazer`() = runTest {
        val task = weekly()
        repository.logCompletion(task.id, occurrence = monday)
        clock.setLocal(monday.plusDays(2).atTime(10, 0))
        assertNull(repository.undoAheadCompletion(task.id))
        assertEquals(1, records(task).size)
    }

    // ---- A3 do Esquadro na E2 (OB1 do Lince): o toque não se perde em silêncio ----

    private suspend fun weeklyAt(time: LocalTime, start: LocalDate = monday): Task =
        repository.addTask("Semanal", timing = TaskTiming(date = start, time = time, repeat = ReminderRepeat.WEEKLY))

    @Test
    fun `A3 - fuso trocado Sao Paulo para Lisboa - a notificacao do dia local seguinte conclui a em aberto`() = runTest {
        // Segunda 22h30 em São Paulo = terça 01h30 em Lisboa: a notificação, tocada em Lisboa, é "de terça".
        val task = weeklyAt(LocalTime.of(22, 30))
        val lisbon = ZoneId.of("Europe/Lisbon")
        val tuesday = monday.plusDays(1)
        clock.zoneId = lisbon
        clock.advanceTo(tuesday.atTime(1, 35).atZone(lisbon).toInstant().toEpochMilli())

        assertTrue(repository.completeFromReminder(task.id, tuesday))
        // Toque duplo: a de segunda já está feita, nada mais grava.
        assertFalse(repository.completeFromReminder(task.id, tuesday))
        assertEquals(1, records(task).size)
        assertNull("a de segunda ficou feita", repository.taskForReminder(task.id, occurrenceDay = monday))
    }

    @Test
    fun `A3 - data editada com a notificacao na tela - concluir conclui a em aberto`() = runTest {
        // Notificação da segunda na tela; a data muda para o domingo anterior: segunda deixa de ser dia dela.
        val task = weeklyAt(LocalTime.of(9, 0))
        clock.setLocal(monday.atTime(9, 5))
        val previousSunday = monday.minusDays(1)
        repository.edit(
            task.id,
            com.kalendrys.app.domain.TaskChange.Timing(TaskTiming(date = previousSunday, time = LocalTime.of(9, 0), repeat = ReminderRepeat.WEEKLY)),
        )

        assertTrue(repository.completeFromReminder(task.id, monday))
        assertFalse(repository.completeFromReminder(task.id, monday))
        assertEquals(1, records(task).size)
        // A em aberto era a de domingo: feita pelo registro de hoje.
        assertNull(repository.taskForReminder(task.id, occurrenceDay = previousSunday))
    }

    @Test
    fun `A3 - notificacao antiga sem dia tocada fora do dia da tarefa conclui a atrasada`() = runTest {
        val task = weeklyAt(LocalTime.of(9, 0))
        clock.setLocal(monday.plusDays(1).atTime(10, 0))

        assertTrue(repository.completeFromReminder(task.id, occurrenceDay = null))
        assertFalse(repository.completeFromReminder(task.id, occurrenceDay = null))
        assertEquals(1, records(task).size)
        assertNull(repository.taskForReminder(task.id, occurrenceDay = monday))
    }

    @Test
    fun `A3 N1 - diaria com a tela de ontem tocada depois da meia-noite grava a de hoje`() = runTest {
        val daily = repository.addTask("Diária", timing = TaskTiming(date = monday, time = LocalTime.of(9, 0), repeat = ReminderRepeat.DAILY))
        val tuesday = monday.plusDays(1)
        clock.setLocal(tuesday.atTime(0, 5))

        assertNotNull(repository.logCompletion(daily.id, occurrence = monday))
        assertNull("toque duplo", repository.logCompletion(daily.id, occurrence = monday))
        assertEquals(listOf(millis(tuesday.atTime(0, 5))), records(daily).map { it.completedAt })
        assertNull("a de hoje ficou feita", repository.taskForReminder(daily.id, occurrenceDay = tuesday))
    }

    @Test
    fun `T1 no repositorio - dois registros no mesmo dia consomem a proxima`() = runTest {
        val task = weekly()
        repository.logCompletion(task.id, occurrence = monday)
        clock.setLocal(monday.atTime(18, 0))
        // A próxima, pedida explicitamente no mesmo dia (o detalhe não oferece; aqui é a regra).
        assertNotNull(repository.logCompletion(task.id, occurrence = nextMonday))
        assertEquals(millis(monday.plusDays(14).atTime(9, 0)), lastAlarm(task))
    }
}
