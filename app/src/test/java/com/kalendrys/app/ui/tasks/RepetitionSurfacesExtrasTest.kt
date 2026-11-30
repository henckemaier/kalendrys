package com.kalendrys.app.ui.tasks

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import com.kalendrys.app.UndoOffers
import com.kalendrys.app.UndoTarget
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.entity.CompletionLog
import com.kalendrys.app.data.local.entity.Task
import com.kalendrys.app.data.repository.RoutineRepository
import com.kalendrys.app.data.repository.ShoppingRepository
import com.kalendrys.app.data.repository.TaskRepository
import com.kalendrys.app.data.repository.TodayRepository
import com.kalendrys.app.domain.DayTimeline
import com.kalendrys.app.domain.RecurrenceUnit
import com.kalendrys.app.domain.ReminderRepeat
import com.kalendrys.app.testutil.FakeAppClock
import com.kalendrys.app.testutil.FakeReminderScheduler
import com.kalendrys.app.testutil.ViewModelTestDatabase
import com.kalendrys.app.testutil.testRoutineRepository
import com.kalendrys.app.ui.today.TodayViewModel
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * As superfícies leem a regra das repetidas da mesma função (v1.11.0, E2; ADR-0002 16.5, condição C3):
 * para os MESMOS dados no banco, a aba Tarefas ([TaskViewModel]), o retrato da Hoje, do widget e do
 * resumo ([TodayRepository]), a tela Hoje ([TodayViewModel]) e a oferta da lista
 * ([TaskRepository.linkedTasks]) dão as mesmas atrasadas, as mesmas de hoje e as mesmas feitas hoje, e
 * a linha de uma repetida fala da mesma ocorrência (a data mostrada e a que o círculo conclui).
 *
 * Os dados entram direto no banco, inclusive combinações que as telas não gravariam.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class RepetitionSurfacesExtrasTest {

    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")

    // Quinta, 19/11/2026, 10h.
    private val today = LocalDate.of(2026, 11, 19)
    private val monday = LocalDate.of(2026, 11, 16)

    private lateinit var testDb: ViewModelTestDatabase
    private lateinit var db: AppDatabase
    private lateinit var clock: FakeAppClock
    private lateinit var tasks: TaskRepository
    private lateinit var shopping: ShoppingRepository
    private lateinit var routines: RoutineRepository
    private lateinit var todayRepository: TodayRepository
    private lateinit var appScope: CoroutineScope
    private lateinit var undoOffers: UndoOffers

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        testDb = ViewModelTestDatabase(context)
        db = testDb.db
        clock = FakeAppClock.at(today.atTime(10, 0), zone)
        tasks = TaskRepository(db.taskDao(), db.completionLogDao(), FakeReminderScheduler(context), db.shoppingItemDao(), clock = clock)
        shopping = ShoppingRepository(db, clock = clock)
        routines = testRoutineRepository(db)
        todayRepository = TodayRepository(tasks, routines, shopping, clock)
        appScope = testDb.appScope()
        undoOffers = UndoOffers(tasks, routines, appScope, clock)
    }

    @After
    fun tearDown() {
        testDb.close()
        Dispatchers.resetMain()
    }

    private fun at(day: LocalDate, time: LocalTime = LocalTime.NOON) = day.atTime(time).atZone(zone).toInstant().toEpochMilli()

    /** Tarefa direto no banco; [reminder] = lembrete às 9h no dia da data. [list] = com lista anexada. */
    private suspend fun insert(
        title: String,
        due: LocalDate?,
        repeat: ReminderRepeat = ReminderRepeat.NONE,
        reminder: Boolean = false,
        list: Boolean = false,
        every: Int = 1,
        unit: RecurrenceUnit? = null,
        byWeekdays: Int = 0,
        records: List<Long> = emptyList(),
    ): Long {
        val id = db.taskDao().insert(
            Task(
                title = title,
                createdAt = 0L,
                dueDate = due?.toEpochDay(),
                reminderAt = if (reminder && due != null) at(due, LocalTime.of(9, 0)) else null,
                repeat = repeat,
                intervalEvery = every,
                intervalUnit = unit,
                byWeekdays = byWeekdays,
                shoppingListId = if (list) shopping.createList(title) else null,
            ),
        )
        for (record in records) db.completionLogDao().insert(CompletionLog(taskId = id, completedAt = record))
        return id
    }

    private fun taskViewModel() = testDb.track(TaskViewModel(tasks, shopping, undoOffers, clock = clock))

    private fun todayViewModel() =
        testDb.track(TodayViewModel(routines, tasks, DayOfWeek.MONDAY, shopping, todayRepository, undoOffers, clock = clock))

    private suspend fun records(taskId: Long) = db.completionLogDao().all().filter { it.taskId == taskId }

    private suspend fun awaitAppWork() {
        appScope.coroutineContext[Job]!!.children.toList().joinAll()
    }

    private fun ids(items: List<TaskViewModel.Item>) = items.map { it.task.id }.toSet()

    /** As quatro leituras dos mesmos dados dão os mesmos conjuntos e falam da mesma ocorrência. */
    private suspend fun assertSameEverywhere(label: String): Pair<TaskViewModel.UiState, com.kalendrys.app.domain.TodayOverview> {
        val overview = todayRepository.current()
        val list = taskViewModel().uiState.first { it.isLoaded }
        val screen = todayViewModel().uiState.first { it.isLoaded && it.overview != null }
        val pendingIds = overview.pending.map { it.taskId }.toSet()

        assertEquals("$label: o retrato é de hoje", today, overview.date)
        assertEquals("$label: atrasadas, aba Tarefas x retrato", overview.pending.filter { it.overdue }.map { it.taskId }.toSet(), ids(list.overdue))
        assertEquals(
            "$label: de hoje, aba Tarefas x retrato",
            overview.pending.filter { !it.overdue && it.dated }.map { it.taskId }.toSet(),
            ids(list.dueToday),
        )
        assertEquals("$label: sem data, aba Tarefas x retrato", overview.pending.filter { !it.dated }.map { it.taskId }.toSet(), ids(list.noDate))
        assertEquals("$label: pendentes sem repetir linha", overview.pending.size, list.overdue.size + list.dueToday.size + list.noDate.size)
        assertEquals("$label: feitas hoje, aba Tarefas x retrato", overview.doneTaskIds, ids(list.doneToday))
        assertEquals("$label: número de feitas hoje", overview.doneCount, list.doneToday.size)

        // A linha da repetida pendente fala da mesma ocorrência nas duas: a data mostrada e a que o círculo conclui.
        for (pending in overview.pending.filter { it.occurrence != null }) {
            val item = (list.overdue + list.dueToday).single { it.task.id == pending.taskId }
            assertEquals("$label: data da linha de ${pending.title}", pending.occurrence, item.date)
            assertEquals("$label: ocorrência que o círculo conclui em ${pending.title}", pending.occurrence, item.occurrence)
            assertTrue("$label: ${pending.title} pode ser concluída", item.canComplete)
        }

        // Tela Hoje: as mesmas atrasadas e as mesmas feitas (riscadas na trilha + Concluídas).
        assertEquals(
            "$label: atrasadas, tela Hoje x retrato",
            overview.pending.filter { it.overdue }.map { it.taskId }.toSet(),
            screen.overdueTasks.map { it.task.id }.toSet(),
        )
        val doneOnScreen = screen.timeline.filterIsInstance<DayTimeline.TaskItem>().filter { it.done }.map { it.task.id } +
            screen.completedTasks.map { it.task.id }
        assertEquals("$label: feitas, tela Hoje x retrato", overview.doneTaskIds, doneOnScreen.toSet())
        assertEquals("$label: número de feitas na tela Hoje", overview.doneCount, doneOnScreen.size)

        // Oferta da lista: a repetida é oferecida se, e só se, está nas pendentes de hoje.
        for (task in db.taskDao().all().filter { it.shoppingListId != null && it.repeat != ReminderRepeat.NONE }) {
            val linked = tasks.linkedTasks(task.shoppingListId!!).single()
            assertEquals("$label: oferta da lista de ${task.title}", task.id in pendingIds, linked.pending)
        }
        return list to overview
    }

    @Test
    fun `cenarios nomeados - atrasadas, de hoje e feitas hoje sao as mesmas em todas as superficies`() = runTest {
        val thursdays = LocalDate.of(2026, 11, 5)
        val mondays = LocalDate.of(2026, 11, 2)
        val overdueWeekly = insert("Semanal atrasada", mondays, ReminderRepeat.WEEKLY, reminder = true, list = true)
        insert("Semanal feita na janela", mondays, ReminderRepeat.WEEKLY, list = true, records = listOf(at(monday.plusDays(1))))
        val todayWeekly = insert("Semanal de hoje", thursdays, ReminderRepeat.WEEKLY, reminder = true, list = true)
        val doneByRecord = insert("Semanal feita hoje", thursdays, ReminderRepeat.WEEKLY, reminder = true, records = listOf(at(today, LocalTime.of(8, 0))))
        val consumed = insert(
            "Semanal de hoje adiantada na semana passada", thursdays, ReminderRepeat.WEEKLY, reminder = true, list = true,
            records = listOf(at(LocalDate.of(2026, 11, 12)), at(LocalDate.of(2026, 11, 14))),
        )
        val overdueDoneToday = insert(
            "Semanal atrasada feita hoje", mondays, ReminderRepeat.WEEKLY, list = true, records = listOf(at(today, LocalTime.of(9, 30))),
        )
        val aheadToday = insert(
            "Semanal com a próxima adiantada hoje", mondays, ReminderRepeat.WEEKLY, reminder = true,
            records = listOf(at(monday), at(today, LocalTime.of(9, 45))),
        )
        val dailyOpen = insert("Diária", mondays, ReminderRepeat.DAILY, reminder = true)
        val dailyYesterday = insert("Diária feita ontem", mondays, ReminderRepeat.DAILY, records = listOf(at(today.minusDays(1))))
        val singleOverdue = insert("Única atrasada", today.minusDays(2))
        val singleToday = insert("Única de hoje", today)
        val noDate = insert("Sem data", null)
        val singleDone = insert("Única feita hoje", today, records = listOf(at(today, LocalTime.of(7, 0))))
        val beforeFirst = insert(
            "Semanal que começa na segunda, com registro hoje", today.plusDays(4), ReminderRepeat.WEEKLY, list = true,
            records = listOf(at(today, LocalTime.of(6, 0))),
        )
        // 31/08, 30/09, 31/10, 30/11: a de 31/10 está em aberto.
        val monthly31 = insert("Mensal do dia 31", LocalDate.of(2026, 8, 31), ReminderRepeat.MONTHLY, reminder = true)
        val mondayAndThursday = insert(
            "Segunda e quinta", mondays, ReminderRepeat.CUSTOM, byWeekdays = 0b0001001, records = listOf(at(monday)),
        )

        val (list, overview) = assertSameEverywhere("cenários nomeados")

        assertEquals(setOf(overdueWeekly, singleOverdue, monthly31), ids(list.overdue))
        assertEquals(setOf(todayWeekly, dailyOpen, dailyYesterday, singleToday, mondayAndThursday), ids(list.dueToday))
        assertEquals(setOf(noDate), ids(list.noDate))
        assertEquals(setOf(doneByRecord, consumed, overdueDoneToday, aheadToday, singleDone, beforeFirst), ids(list.doneToday))
        assertEquals(6, overview.doneCount)
        // Atrasadas com a data da OCORRÊNCIA em aberto, não a data da tarefa.
        assertEquals(monday, list.overdue.single { it.task.id == overdueWeekly }.date)
        assertEquals(LocalDate.of(2026, 10, 31), list.overdue.single { it.task.id == monthly31 }.date)
        assertEquals(LocalDate.of(2026, 10, 31), overview.pending.single { it.taskId == monthly31 }.occurrence)
        // A consumida adiantada não é oferecida de novo em lugar nenhum.
        assertTrue(list.doneToday.single { it.task.id == consumed }.canComplete.not())
    }

    @Test
    fun `dados sorteados, semente 1 - as superficies dao os mesmos conjuntos`() = runTest { randomScenario(Random(1)) }

    @Test
    fun `dados sorteados, semente 2 - as superficies dao os mesmos conjuntos`() = runTest { randomScenario(Random(2)) }

    @Test
    fun `dados sorteados, semente 3 - as superficies dao os mesmos conjuntos`() = runTest { randomScenario(Random(3)) }

    private suspend fun randomScenario(random: Random) {
        repeat(16) { index ->
            val due = when (random.nextInt(8)) {
                0 -> null
                1 -> today.plusDays(random.nextLong(1, 6))
                2 -> today
                else -> today.minusDays(random.nextLong(1, 45))
            }
            val records = List(random.nextInt(5)) {
                at(today.minusDays(random.nextLong(0, 21)), LocalTime.of(random.nextInt(0, 10), random.nextInt(0, 60)))
            }
            val reminder = random.nextBoolean()
            val list = random.nextBoolean()
            when (random.nextInt(8)) {
                0 -> insert("T$index única", due, reminder = reminder, list = list, records = records.take(1))
                1 -> insert("T$index diária", due, ReminderRepeat.DAILY, reminder, list, records = records)
                2 -> insert("T$index dias úteis", due, ReminderRepeat.WEEKDAYS, reminder, list, records = records)
                3 -> insert("T$index semanal", due, ReminderRepeat.WEEKLY, reminder, list, records = records)
                4 -> insert("T$index mensal", due, ReminderRepeat.MONTHLY, reminder, list, records = records)
                5 -> insert("T$index a cada 3 dias", due, ReminderRepeat.CUSTOM, reminder, list, every = 3, unit = RecurrenceUnit.DAYS, records = records)
                6 -> insert("T$index a cada 2 semanas", due, ReminderRepeat.CUSTOM, reminder, list, every = 2, unit = RecurrenceUnit.WEEKS, records = records)
                else -> insert("T$index terça e quinta", due, ReminderRepeat.CUSTOM, reminder, list, byWeekdays = 0b0001010, records = records)
            }
        }
        assertSameEverywhere("dados sorteados")
    }

    // ---- C1 e C2 pelas telas ----

    @Test
    fun `aba Tarefas - dois toques no circulo da atrasada gravam um registro, e a oferta de Desfazer e a dele`() = runTest {
        val id = insert("Semanal atrasada", LocalDate.of(2026, 11, 2), ReminderRepeat.WEEKLY, reminder = true)
        val viewModel = taskViewModel()
        val item = viewModel.uiState.first { it.isLoaded }.overdue.single()
        assertEquals(monday, item.occurrence)

        viewModel.complete(item)
        viewModel.complete(item)
        awaitAppWork()

        val record = records(id).single()
        assertEquals(clock.nowMillis(), record.completedAt)
        assertEquals(record.id, (undoOffers.pending.value?.target as? UndoTarget.CompletedTask)?.logId)

        // C2: o Desfazer da oferta apaga esse registro, e a tarefa volta a ficar atrasada.
        undoOffers.undo(undoOffers.pending.value!!).join()
        assertTrue(records(id).isEmpty())
        assertEquals(setOf(id), ids(taskViewModel().uiState.first { it.isLoaded }.overdue))
    }

    @Test
    fun `tela Hoje - dois toques no circulo da atrasada gravam um registro so, com a hora de agora`() = runTest {
        val id = insert("Semanal atrasada", LocalDate.of(2026, 11, 2), ReminderRepeat.WEEKLY)
        val viewModel = todayViewModel()
        viewModel.uiState.test {
            var state = awaitItem()
            while (!(state.isLoaded && state.overdueTasks.any { it.task.id == id })) state = awaitItem()
            val task = state.overdueTasks.single { it.task.id == id }.task

            viewModel.toggleTask(task, done = false)
            viewModel.toggleTask(task, done = false)

            while (state.overdueTasks.any { it.task.id == id }) state = awaitItem()
            cancelAndIgnoreRemainingEvents()
        }
        awaitAppWork()

        val record = records(id).single()
        assertEquals(today, Instant.ofEpochMilli(record.completedAt).atZone(zone).toLocalDate())
        assertEquals(clock.nowMillis(), record.completedAt)
    }
}
