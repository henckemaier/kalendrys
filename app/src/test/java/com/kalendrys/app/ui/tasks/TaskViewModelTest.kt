package com.kalendrys.app.ui.tasks

import com.kalendrys.app.data.repository.SystemAppClock
import com.kalendrys.app.testutil.deletedTaskTarget
import com.kalendrys.app.testutil.TEST_CREATED_AT
import java.time.ZoneId
import com.kalendrys.app.domain.TodayOverview
import com.kalendrys.app.domain.TaskChange
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.kalendrys.app.UndoOffers
import com.kalendrys.app.UndoTarget
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.entity.Task
import com.kalendrys.app.data.repository.ShoppingRepository
import com.kalendrys.app.data.repository.TaskRepository
import com.kalendrys.app.domain.ShoppingProgress
import com.kalendrys.app.domain.ReminderRepeat
import com.kalendrys.app.domain.TaskTiming
import java.time.LocalDate
import com.kalendrys.app.testutil.FakeReminderScheduler
import com.kalendrys.app.testutil.ViewModelTestDatabase
import com.kalendrys.app.testutil.testUndoOffers
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Lista de compras na lista de tarefas (ADR-0001, v1.6.0): progresso 3/8 na linha e anexar ao criar.
 * Desfazer de concluir e excluir pela lista é a oferta do app (v1.8.0, E5).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TaskViewModelTest {

    private lateinit var testDb: ViewModelTestDatabase
    private lateinit var db: AppDatabase
    private lateinit var taskRepository: TaskRepository
    private lateinit var shoppingRepository: ShoppingRepository
    private lateinit var undoOffers: UndoOffers

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        testDb = ViewModelTestDatabase(context)
        db = testDb.db
        taskRepository = TaskRepository(db.taskDao(), db.completionLogDao(), FakeReminderScheduler(context), db.shoppingItemDao(), clock = SystemAppClock)
        shoppingRepository = ShoppingRepository(db, clock = SystemAppClock)
        undoOffers = testUndoOffers(testDb, tasks = taskRepository)
    }

    @After
    fun tearDown() {
        testDb.close()
        Dispatchers.resetMain()
    }

    private fun viewModel() = testDb.track(TaskViewModel(taskRepository, shoppingRepository, undoOffers, clock = SystemAppClock))

    private suspend fun ReceiveTurbine<TaskViewModel.UiState>.awaitState(
        predicate: (TaskViewModel.UiState) -> Boolean,
    ): TaskViewModel.UiState {
        var state = awaitItem()
        while (!predicate(state)) state = awaitItem()
        return state
    }

    private fun TaskViewModel.UiState.item(title: String): TaskViewModel.Item =
        (overdue + dueToday + upcoming + noDate + doneToday).single { it.task.title == title }

    @Test
    fun `linha da tarefa leva o progresso da lista e acompanha as marcacoes`() = runTest {
        val listId = shoppingRepository.createList("Feira")
        shoppingRepository.add(listId, "Arroz", quantity = 1, priceCents = null)
        shoppingRepository.add(listId, "Feijão", quantity = 1, priceCents = null)
        db.taskDao().insert(Task(title = "Feira", shoppingListId = listId, createdAt = TEST_CREATED_AT))

        viewModel().uiState.test {
            awaitState { it.isLoaded && it.item("Feira").listProgress == ShoppingProgress(0, 2) }
            val arroz = shoppingRepository.observeItems(listId).first().first { it.name == "Arroz" }
            shoppingRepository.setPicked(arroz, picked = true)
            awaitState { it.item("Feira").listProgress == ShoppingProgress(1, 2) }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `sem lista, lista vazia ou vinculo orfao nao mostram progresso`() = runTest {
        val empty = shoppingRepository.createList("Vazia")
        db.taskDao().insert(Task(title = "Sem lista", createdAt = TEST_CREATED_AT))
        db.taskDao().insert(Task(title = "Lista vazia", shoppingListId = empty, createdAt = TEST_CREATED_AT))
        db.taskDao().insert(Task(title = "Órfã", shoppingListId = 999, createdAt = TEST_CREATED_AT))

        viewModel().uiState.test {
            val state = awaitState { it.isLoaded && it.noDate.size == 3 }
            assertNull(state.item("Sem lista").listProgress)
            assertNull(state.item("Lista vazia").listProgress)
            assertNull(state.item("Órfã").listProgress)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // --- E5 (v1.8.0): Desfazer da lista é a oferta do app ---

    /** A oferta do app publicada pela ação (no escopo do app, tempo real). */
    private suspend fun awaitOffer() = withContext(Dispatchers.Default) {
        withTimeoutOrNull(5_000) { undoOffers.pending.first { it != null } }
    }

    @Test
    fun `concluir pelo circulo publica a oferta do app e o Desfazer apaga o registro e a tarefa volta a pendente`() = runTest {
        val task = taskRepository.addTask("Pagar conta")
        val vm = viewModel()

        vm.complete(TaskViewModel.Item(task, date = null, reminderTime = null))

        val offer = awaitOffer()!!
        val logId = (offer.target as UndoTarget.CompletedTask).logId
        assertEquals(task.id, db.completionLogDao().byId(logId)?.taskId)
        vm.uiState.test {
            awaitState { it.isLoaded && it.doneToday.any { item -> item.task.id == task.id } }
            undoOffers.undo(offer).join()
            awaitState { it.noDate.any { item -> item.task.id == task.id } && it.doneToday.isEmpty() }
            cancelAndIgnoreRemainingEvents()
        }
        assertNull("registro apagado", db.completionLogDao().byId(logId))
        assertNull(undoOffers.pending.value)
    }

    @Test
    fun `excluir pelo deslize publica a oferta do app e o Desfazer devolve a tarefa`() = runTest {
        val task = taskRepository.addTask("Pagar conta")

        viewModel().delete(task)

        val offer = awaitOffer()!!
        assertEquals(deletedTaskTarget(task), offer.target)
        assertNull(db.taskDao().byId(task.id))
        undoOffers.undo(offer).join()
        assertEquals(task, db.taskDao().byId(task.id))
    }

    @Test
    fun `escopo da tela cancelado logo depois de concluir ainda conclui e publica a oferta`() = runTest {
        val task = taskRepository.addTask("Pagar conta")
        val vm = viewModel()

        vm.complete(TaskViewModel.Item(task, date = null, reminderTime = null))
        vm.viewModelScope.cancel()

        val logId = (awaitOffer()!!.target as UndoTarget.CompletedTask).logId
        assertEquals(task.id, db.completionLogDao().byId(logId)?.taskId)
    }

    @Test
    fun `escopo da tela cancelado logo depois de excluir ainda exclui e publica a oferta`() = runTest {
        val task = taskRepository.addTask("Pagar conta")
        val vm = viewModel()

        vm.delete(task)
        vm.viewModelScope.cancel()

        assertEquals(deletedTaskTarget(task), awaitOffer()!!.target)
        assertNull(db.taskDao().byId(task.id))
    }

    @Test
    fun `excluir e depois concluir outra pela lista - a conclusao substitui e o Desfazer desfaz so ela`() = runTest {
        val deleted = taskRepository.addTask("Excluída")
        val done = taskRepository.addTask("Concluída")
        val vm = viewModel()

        vm.delete(deleted)
        val deleteOffer = awaitOffer()!!
        vm.complete(TaskViewModel.Item(done, date = null, reminderTime = null))
        val completeOffer = withContext(Dispatchers.Default) {
            withTimeoutOrNull(5_000) { undoOffers.pending.first { it != null && it != deleteOffer } }
        }!!
        val logId = (completeOffer.target as UndoTarget.CompletedTask).logId

        undoOffers.undo(completeOffer).join()

        assertNull("só a conclusão é desfeita", db.completionLogDao().byId(logId))
        assertNull("a excluída continua excluída", db.taskDao().byId(deleted.id))
        assertTrue(db.taskDao().byId(done.id) != null)
        assertNull(undoOffers.pending.value)
    }

    // --- C-1 (v1.8.0): repetida nunca fica atrasada na lista ---

    @Test
    fun `repetida com a anterior em aberto vai para Atrasadas com a data dela - a diaria fica em Hoje`() = runTest {
        // v1.11.0 (ADR-0002 16.4): antes a repetida nunca ficava atrasada.
        val today = LocalDate.now()
        // 10 dias atrás: a semanal não cai hoje (10 não é múltiplo de 7); a diária cai todo dia.
        val weekly = taskRepository.addTask("Semanal", timing = TaskTiming(date = today.minusDays(10), repeat = ReminderRepeat.WEEKLY))
        taskRepository.addTask("Diária", timing = TaskTiming(date = today.minusDays(10), repeat = ReminderRepeat.DAILY))

        viewModel().uiState.test {
            val state = awaitState { it.isLoaded && it.overdue.size + it.dueToday.size == 2 }

            val overdue = state.overdue.single()
            assertEquals(weekly.id, overdue.task.id)
            assertEquals("a ocorrência em aberto", today.minusDays(3), overdue.date)
            assertEquals("concluir conclui a atrasada", today.minusDays(3), overdue.occurrence)
            assertEquals(listOf("Diária"), state.dueToday.map { it.task.title })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `repetida feita na janela fica em Proximas com a proxima data`() = runTest {
        val today = LocalDate.now()
        val weekly = taskRepository.addTask("Semanal", timing = TaskTiming(date = today.minusDays(10), repeat = ReminderRepeat.WEEKLY))
        taskRepository.logCompletion(weekly.id, occurrence = today.minusDays(3))

        viewModel().uiState.test {
            val state = awaitState { it.isLoaded && it.upcoming.isNotEmpty() }
            assertTrue(state.overdue.isEmpty())
            assertEquals(today.plusDays(4), state.upcoming.single { it.task.id == weekly.id }.date)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // --- P5 (v1.9.0, E4): "Concluídas hoje" pelo registro do dia, a mesma função da Hoje ----------

    @Test
    fun `repetida concluida adiantada aparece em Concluidas hoje e em Proximas com a proxima data`() = runTest {
        val today = LocalDate.now()
        // v1.11.0 (P3): a atual (há 3 dias) feita no dia dela; hoje conclui a próxima adiantada (em 4 dias).
        val start = today.minusDays(3)
        val weekly = taskRepository.addTask("Semanal", timing = TaskTiming(date = start, repeat = ReminderRepeat.WEEKLY))
        val startNoon = start.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        taskRepository.logCompletion(weekly.id, completedAt = startNoon, occurrence = start)
        assertTrue(taskRepository.logCompletion(weekly.id, occurrence = start.plusDays(7)) != null)

        viewModel().uiState.test {
            val state = awaitState { it.isLoaded && it.doneToday.isNotEmpty() }
            assertEquals(listOf("Semanal"), state.doneToday.map { it.task.title })
            val upcoming = state.upcoming.single { it.task.id == weekly.id }
            // A de daqui a 4 dias está consumida: a próxima em aberto é a de daqui a 11.
            assertEquals(today.plusDays(11), upcoming.date)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `unica concluida hoje e reaberta para outra data aparece em Concluidas hoje e na secao da data nova`() = runTest {
        // Caso da 14.10 pedido pelo Esquadro.
        val today = LocalDate.now()
        val task = taskRepository.addTask("Consulta", timing = TaskTiming(date = today))
        taskRepository.logCompletion(task.id)
        taskRepository.edit(task.id, TaskChange.Timing(TaskTiming(date = today.plusDays(3))))

        viewModel().uiState.test {
            val state = awaitState { it.isLoaded && it.doneToday.isNotEmpty() && it.upcoming.isNotEmpty() }
            assertEquals(listOf(task.id), state.doneToday.map { it.task.id })
            assertEquals(today.plusDays(3), state.upcoming.single { it.task.id == task.id }.date)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `unica concluida hoje so aparece em Concluidas hoje`() = runTest {
        val task = taskRepository.addTask("Pagar conta", timing = TaskTiming(date = LocalDate.now()))
        taskRepository.logCompletion(task.id)

        viewModel().uiState.test {
            val state = awaitState { it.isLoaded && it.doneToday.isNotEmpty() }
            assertEquals(listOf(task.id), state.doneToday.map { it.task.id })
            assertTrue(state.overdue.isEmpty() && state.dueToday.isEmpty() && state.upcoming.isEmpty() && state.noDate.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `Concluidas hoje bate com o TodayOverview e conclusao retroativa nao conta hoje`() = runTest {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val a = taskRepository.addTask("Hoje")
        val b = taskRepository.addTask("Diária", timing = TaskTiming(date = today.minusDays(5), repeat = ReminderRepeat.DAILY))
        val c = taskRepository.addTask("Ontem", timing = TaskTiming(date = today.minusDays(1)))
        taskRepository.logCompletion(a.id)
        taskRepository.logCompletion(b.id)
        // Retroativa: registro gravado ONTEM (a Hoje num dia passado).
        val yesterday = today.minusDays(1).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        taskRepository.logCompletion(c.id, completedAt = yesterday)

        viewModel().uiState.test {
            val state = awaitState { it.isLoaded && it.doneToday.size >= 2 }
            val expected = TodayOverview.doneTodayIds(
                tasks = db.taskDao().all(),
                completions = db.completionLogDao().all(),
                today = today,
                zone = zone,
            )
            assertEquals(expected, state.doneToday.map { it.task.id }.toSet())
            assertTrue("a retroativa de ontem não conta hoje", c.id !in expected)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
