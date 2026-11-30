package com.kalendrys.app.ui.workout

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.UndoOffers
import com.kalendrys.app.UndoTarget
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.Routine
import com.kalendrys.app.data.repository.ExerciseRepository
import com.kalendrys.app.data.repository.RoutineRepository
import com.kalendrys.app.data.repository.WorkoutRepository
import com.kalendrys.app.domain.RoutineKind
import com.kalendrys.app.testutil.FakeAppClock
import com.kalendrys.app.testutil.FakeRestAlerts
import com.kalendrys.app.testutil.TEST_CREATED_AT
import com.kalendrys.app.testutil.ViewModelTestDatabase
import com.kalendrys.app.testutil.testRoutineRepository
import com.kalendrys.app.testutil.testUndoOffers
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
 * Os ViewModels do treino (v1.12.0, W3): aba (treinos de hoje primeiro, só os do tipo Exercício e
 * não excluídos, contagem, último treino, em andamento), treino (iniciar, um por vez com a pergunta) e
 * modo treino (marcar e desmarcar, concluir com Desfazer, descartar).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WorkoutViewModelsTest {

    private lateinit var testDb: ViewModelTestDatabase
    private lateinit var db: AppDatabase
    private lateinit var routines: RoutineRepository
    private lateinit var exercises: ExerciseRepository
    private lateinit var workouts: WorkoutRepository
    private lateinit var undoOffers: UndoOffers
    private val start = LocalDateTime.of(2026, 11, 30, 10, 0)
    private val clock = FakeAppClock.at(start)
    private val alerts = FakeRestAlerts()
    private lateinit var appScope: kotlinx.coroutines.CoroutineScope

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        testDb = ViewModelTestDatabase(context)
        db = testDb.db
        routines = testRoutineRepository(db)
        exercises = ExerciseRepository(db.exerciseItemDao(), clock)
        workouts = WorkoutRepository(db, routines, clock)
        undoOffers = testUndoOffers(testDb, routines, clock = { clock.nowMillis() }, workouts = workouts)
        appScope = testDb.appScope()
    }

    @After
    fun tearDown() {
        testDb.close()
        Dispatchers.resetMain()
    }

    private suspend fun routine(
        title: String,
        startMinute: Int = 600,
        kind: RoutineKind = RoutineKind.EXERCISE,
        archivedAt: Long? = null,
        pausedAt: Long? = null,
        endEpochDay: Long? = null,
    ): Long = db.routineDao().insert(
        Routine(
            title = title, startMinute = startMinute, kind = kind.name, createdAt = TEST_CREATED_AT,
            archivedAt = archivedAt, pausedAt = pausedAt, endEpochDay = endEpochDay,
        ),
    )

    private suspend fun exercise(routineId: Long, name: String, sets: Int = 2, rest: Int? = 60, position: Int = 0): Long =
        db.exerciseItemDao().insert(
            ExerciseItem(routineId = routineId, name = name, sets = sets, reps = 10, restSeconds = rest, position = position, createdAt = 0),
        )

    private suspend fun <T> StateFlow<T>.await(predicate: (T) -> Boolean): T =
        withContext(Dispatchers.Default) { withTimeout(TIMEOUT_MS) { first(predicate) } }

    private suspend fun eventually(condition: suspend () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(TIMEOUT_MS) { while (!condition()) delay(10) }
    }

    private fun TestScope.tab(): WorkoutTabViewModel =
        testDb.track(WorkoutTabViewModel(routines, exercises, workouts, clock, alerts)).also { vm ->
            backgroundScope.launch { vm.uiState.collect {} }
        }

    private fun TestScope.routineVm(routineId: Long): WorkoutRoutineViewModel =
        testDb.track(WorkoutRoutineViewModel(SavedStateHandle(mapOf(WORKOUT_ROUTINE_ID_ARG to routineId)), routines, exercises, workouts, alerts))
            .also { vm -> backgroundScope.launch { vm.uiState.collect {} } }

    private fun TestScope.sessionVm(sessionId: Long, scope: kotlinx.coroutines.CoroutineScope = appScope): WorkoutSessionViewModel =
        testDb.track(
            WorkoutSessionViewModel(SavedStateHandle(mapOf(WORKOUT_SESSION_ID_ARG to sessionId)), workouts, exercises, undoOffers, alerts, scope),
        )
            .also { vm -> backgroundScope.launch { vm.uiState.collect {} } }

    // --- Aba --------------------------------------------------------------------------------------

    @Test
    fun `aba - treinos de hoje primeiro, so Exercicio e nao excluidos, com contagem e ultimo treino`() = runTest {
        val late = routine("Tarde", startMinute = 18 * 60)
        val early = routine("Manhã", startMinute = 7 * 60)
        val ended = routine("Fora de hoje", endEpochDay = start.toLocalDate().minusDays(1).toEpochDay())
        val paused = routine("Pausado", pausedAt = 1)
        routine("Excluído", archivedAt = 1)
        routine("Leitura", kind = RoutineKind.NONE)
        exercise(early, "Supino")
        exercise(early, "Remada", position = 1)
        exercise(late, "Corrida")
        val sessionId = workouts.start(early)!!.session.id
        workouts.markSet(sessionId, db.exerciseItemDao().byRoutine(early).first().id, 1)
        workouts.finish(sessionId)

        val state = tab().uiState.await { it.isLoaded && it.today.isNotEmpty() && it.today.first().lastFinishedAt != null }

        assertEquals(listOf("Manhã", "Tarde"), state.today.map { it.routine.title })
        assertEquals(listOf(2, 1), state.today.map { it.exerciseCount })
        assertEquals(clock.nowMillis(), state.today.first().lastFinishedAt)
        assertNull(state.today[1].lastFinishedAt)
        assertEquals("pausado e fora de hoje ficam em outros", setOf(ended, paused), state.others.map { it.routine.id }.toSet())
        assertNull(state.inProgress)
    }

    @Test
    fun `aba - treino em andamento no topo com as series feitas, e descartar tira`() = runTest {
        val routineId = routine("Força")
        val a = exercise(routineId, "Supino", sets = 3)
        exercise(routineId, "Remada", sets = 2, position = 1)
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.markSet(sessionId, a, 1)
        val vm = tab()

        val inProgress = vm.uiState.await { it.inProgress?.doneSets == 1 }.inProgress!!
        assertEquals(sessionId, inProgress.session.id)
        assertEquals(5, inProgress.totalSets)

        vm.discard(sessionId)
        vm.uiState.await { it.isLoaded && it.inProgress == null }
        assertNull(db.workoutDao().sessionById(sessionId))
    }

    // --- Treino -----------------------------------------------------------------------------------

    @Test
    fun `treino - iniciar cria a sessao e abre o modo treino`() = runTest {
        val routineId = routine("Força")
        exercise(routineId, "Supino")
        val vm = routineVm(routineId)
        vm.uiState.await { it.canStart }

        vm.start()

        val opened = vm.openSession.await { it != null }!!
        assertEquals(opened, db.workoutDao().inProgress()?.id)
        vm.onSessionOpened()
        assertNull(vm.openSession.value)
    }

    @Test
    fun `treino - sem exercicio nao inicia, e rotina excluida ou de outro tipo nao esta disponivel`() = runTest {
        val empty = routineVm(routine("Vazio"))
        val archived = routineVm(routine("Excluído", archivedAt = 1).also { exercise(it, "Supino") })
        val other = routineVm(routine("Leitura", kind = RoutineKind.NONE).also { exercise(it, "Supino") })

        assertFalse(empty.uiState.await { it.isLoaded && it.routine != null }.canStart)
        assertFalse(archived.uiState.await { it.isLoaded && it.routine != null }.isAvailable)
        assertFalse(other.uiState.await { it.isLoaded && it.routine != null }.isAvailable)
    }

    @Test
    fun `treino - com outro em andamento pergunta, e continuar abre o outro`() = runTest {
        val first = routine("A").also { exercise(it, "Supino") }
        val second = routine("B").also { exercise(it, "Remada") }
        val firstSession = workouts.start(first)!!.session.id
        val vm = routineVm(second)
        vm.uiState.await { it.canStart }

        vm.start()
        val conflict = vm.uiState.await { it.conflict != null }.conflict!!
        assertEquals(firstSession, conflict.session.id)
        assertFalse(conflict.hasSets)
        assertEquals("não cria a segunda", 1, db.workoutDao().allSessions().size)

        vm.continueOther()
        assertEquals(firstSession, vm.openSession.await { it != null })
    }

    @Test
    fun `treino - encerrar o atual sem serie descarta e inicia este`() = runTest {
        val first = routine("A").also { exercise(it, "Supino") }
        val second = routine("B").also { exercise(it, "Remada") }
        val firstSession = workouts.start(first)!!.session.id
        val vm = routineVm(second)
        vm.uiState.await { it.canStart }
        vm.start()
        vm.uiState.await { it.conflict != null }

        vm.endOtherAndStart()

        val opened = vm.openSession.await { it != null }!!
        assertNull("o atual sem série foi descartado", db.workoutDao().sessionById(firstSession))
        assertEquals(second, db.workoutDao().sessionById(opened)!!.routineId)
    }

    @Test
    fun `treino - encerrar o atual com serie conclui e inicia este`() = runTest {
        val first = routine("A")
        val supino = exercise(first, "Supino")
        val second = routine("B").also { exercise(it, "Remada") }
        val firstSession = workouts.start(first)!!.session.id
        workouts.markSet(firstSession, supino, 1)
        val vm = routineVm(second)
        vm.uiState.await { it.canStart }
        vm.start()
        assertTrue(vm.uiState.await { it.conflict != null }.conflict!!.hasSets)

        vm.endOtherAndStart()

        val opened = vm.openSession.await { it != null }!!
        assertNotNull("o atual com série foi concluído", db.workoutDao().sessionById(firstSession)!!.finishedAt)
        assertEquals(second, db.workoutDao().sessionById(opened)!!.routineId)
    }

    @Test
    fun `treino - encerrar o atual rele as series na hora - serie marcada depois da pergunta conclui (O2 da W3)`() = runTest {
        val first = routine("A")
        val supino = exercise(first, "Supino")
        val second = routine("B").also { exercise(it, "Remada") }
        val firstSession = workouts.start(first)!!.session.id
        val vm = routineVm(second)
        vm.uiState.await { it.canStart }
        vm.start()
        assertFalse("a pergunta viu o atual sem série", vm.uiState.await { it.conflict != null }.conflict!!.hasSets)
        workouts.markSet(firstSession, supino, 1) // marcada no modo treino depois da pergunta

        vm.endOtherAndStart()

        vm.openSession.await { it != null }
        assertNotNull("concluído, não descartado", db.workoutDao().sessionById(firstSession)!!.finishedAt)
        assertEquals(1, db.workoutDao().setsOf(firstSession).size)
        assertFalse(vm.uiState.value.endFailed)
    }

    // --- Modo treino ------------------------------------------------------------------------------

    @Test
    fun `modo treino - toque marca a proxima e desmarca a ultima, os outros nao fazem nada`() = runTest {
        val routineId = routine("Força")
        val supino = exercise(routineId, "Supino", sets = 3)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(sessionId)
        vm.uiState.await { it.exercises.isNotEmpty() }

        vm.toggleSet(supino, 1)
        vm.uiState.await { it.exercises.single().done == setOf(1) }
        vm.toggleSet(supino, 3) // fora de ordem: nada
        vm.toggleSet(supino, 2)
        val state = vm.uiState.await { it.exercises.single().done == setOf(1, 2) }
        assertEquals(3, state.exercises.single().next)
        assertEquals(2, state.exercises.single().undoable)
        assertEquals("Supino", state.restExerciseName)

        vm.toggleSet(supino, 2)
        vm.uiState.await { it.exercises.single().done == setOf(1) }
        vm.toggleSet(supino, 3) // ainda fora de ordem
        eventually { db.workoutDao().setsOf(sessionId).size == 1 }
    }

    @Test
    fun `modo treino - concluir oferece Desfazer e fecha, e o Desfazer reabre a sessao`() = runTest {
        val routineId = routine("Força")
        val supino = exercise(routineId, "Supino", sets = 3)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(sessionId)
        vm.uiState.await { it.exercises.isNotEmpty() }
        assertFalse("sem série não conclui", vm.uiState.value.canFinish)
        vm.finish()
        assertFalse(vm.closed.value)

        vm.toggleSet(supino, 1)
        vm.uiState.await { it.canFinish }
        vm.finish()

        assertTrue(vm.closed.value)
        val offer = undoOffers.pending.await { it?.target is UndoTarget.FinishedWorkout }!!
        assertNotNull(db.workoutDao().sessionById(sessionId)!!.finishedAt)
        assertTrue("a rotina de hoje foi concluída junto", routineId in db.routineCompletionDao().doneOn(start.toLocalDate().toEpochDay()))

        undoOffers.undo(offer).join()
        assertNull(db.workoutDao().sessionById(sessionId)!!.finishedAt)
        assertFalse(routineId in db.routineCompletionDao().doneOn(start.toLocalDate().toEpochDay()))
    }

    @Test
    fun `modo treino - descartar apaga e fecha`() = runTest {
        val routineId = routine("Força")
        val supino = exercise(routineId, "Supino", sets = 3)
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.markSet(sessionId, supino, 1)
        val vm = sessionVm(sessionId)
        vm.uiState.await { it.isOpen }

        vm.discard()

        vm.closed.await { it }
        assertNull(db.workoutDao().sessionById(sessionId))
        assertTrue(db.workoutDao().setsOf(sessionId).isEmpty())
    }

    // --- Aviso do fim do descanso com a tela fora (W4; A1 da revisão da W4) -------------------------

    /** Espera as decisões de agendar lançadas no escopo do app. */
    private suspend fun settle() = withContext(Dispatchers.Default) {
        withTimeout(TIMEOUT_MS) { appScope.coroutineContext[Job]!!.children.toList().joinAll() }
    }

    @Test
    fun `aviso - sair com descanso em curso agenda o fim, e voltar cancela`() = runTest {
        val routineId = routine("Força")
        val supino = exercise(routineId, "Supino", sets = 3, rest = 90)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(sessionId)
        vm.uiState.await { it.isOpen }
        vm.onScreenHidden()
        settle()
        assertTrue("sem descanso, nada agendado", alerts.scheduled.isEmpty())
        vm.onScreenShown()

        vm.toggleSet(supino, 1)
        val endsAt = vm.uiState.await { it.session?.restEndsAt != null }.session!!.restEndsAt!!
        vm.onScreenHidden()
        settle()

        assertEquals(listOf(sessionId to endsAt), alerts.scheduled)
        assertEquals(clock.nowMillis() + 90_000, endsAt)
        vm.onScreenShown()
        assertNull(alerts.active)
    }

    @Test
    fun `aviso - marcar e sair antes de a tela atualizar agenda o fim NOVO (A1 da W4)`() = runTest {
        val routineId = routine("Força")
        val supino = exercise(routineId, "Supino", sets = 3, rest = 90)
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.markSet(sessionId, supino, 1)
        val oldEnd = db.workoutDao().sessionById(sessionId)!!.restEndsAt!!
        val vm = sessionVm(sessionId)
        vm.uiState.await { it.exercises.singleOrNull()?.done == setOf(1) }
        clock.advanceBy(java.time.Duration.ofSeconds(20))

        vm.toggleSet(supino, 2) // a tela ainda mostra o descanso da série 1
        vm.onScreenHidden() // apagou a tela logo depois
        settle()

        val newEnd = db.workoutDao().sessionById(sessionId)!!.restEndsAt!!
        assertTrue("a marcação gravou um fim novo", newEnd > oldEnd)
        assertEquals(listOf(sessionId to newEnd), alerts.scheduled)
        assertEquals(sessionId to newEnd, alerts.active)
    }

    @Test
    fun `aviso - sair e voltar em seguida nao deixa alarme`() = runTest {
        val routineId = routine("Força")
        val supino = exercise(routineId, "Supino", sets = 3, rest = 90)
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.markSet(sessionId, supino, 1)
        val vm = sessionVm(sessionId)
        vm.uiState.await { it.isOpen }

        repeat(5) {
            vm.onScreenHidden()
            vm.onScreenShown()
        }
        settle()

        assertNull("nenhum alarme ficou", alerts.active)
    }

    @Test
    fun `aviso - instancia A some com descanso, B da mesma sessao aparece antes da leitura de A voltar - sem alarme (N1 da W4)`() = runTest {
        val routineId = routine("Força")
        val supino = exercise(routineId, "Supino", sets = 3, rest = 90)
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.markSet(sessionId, supino, 1) // descanso correndo
        // O escopo "do app" num despachante que só anda quando o teste manda: a leitura de A fica em voo.
        val held = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.test.StandardTestDispatcher(testScheduler))
        val a = sessionVm(sessionId, held)
        val b = sessionVm(sessionId, held)
        a.uiState.await { it.isOpen }
        b.uiState.await { it.isOpen }

        a.onScreenHidden() // A some (girar, outra tela): a leitura dela ainda não rodou
        b.onScreenShown() // B, da mesma sessão, aparece antes de a leitura de A voltar

        // Deixa a leitura de A ir até o fim (o Room volta por outra thread; anda o despachante até ela acabar).
        val job = held.coroutineContext[Job]!!
        var spins = 0
        while (job.children.any { it.isActive } && spins++ < 1_000) {
            testScheduler.advanceUntilIdle()
            Thread.sleep(5)
        }
        assertFalse("a leitura de A terminou", job.children.any { it.isActive })

        assertTrue("A não agendou por cima de B", alerts.scheduled.isEmpty())
        assertNull("nenhum alarme ficou", alerts.active)
    }

    @Test
    fun `aviso - descanso vencido e ainda gravado nao agenda (5_2_2)`() = runTest {
        val routineId = routine("Força")
        val supino = exercise(routineId, "Supino", sets = 3, rest = 60)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(sessionId)
        vm.uiState.await { it.isOpen }
        vm.toggleSet(supino, 1)
        vm.uiState.await { it.session?.restEndsAt != null }

        clock.advanceBy(java.time.Duration.ofSeconds(61))
        vm.onScreenHidden()
        settle()

        assertTrue(alerts.scheduled.isEmpty())
        assertNotNull("o fim continua gravado", db.workoutDao().sessionById(sessionId)!!.restEndsAt)
    }

    @Test
    fun `aviso - fechar a tela por concluir nao agenda`() = runTest {
        val routineId = routine("Força")
        val supino = exercise(routineId, "Supino", sets = 3, rest = 60)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(sessionId)
        vm.uiState.await { it.isOpen }
        vm.toggleSet(supino, 1)
        vm.uiState.await { it.canFinish && it.session?.restEndsAt != null }

        vm.finish()
        vm.onScreenHidden()
        settle()

        assertTrue(alerts.scheduled.isEmpty())
    }

    @Test
    fun `aviso - descartar pela aba e encerrar o atual ao iniciar outro cancelam o alarme (O2 da W4)`() = runTest {
        val first = routine("A")
        val supino = exercise(first, "Supino", sets = 3, rest = 90)
        val firstSession = workouts.start(first)!!.session.id
        workouts.markSet(firstSession, supino, 1)
        alerts.schedule(firstSession, db.workoutDao().sessionById(firstSession)!!.restEndsAt!!)

        val tab = tab()
        tab.uiState.await { it.inProgress != null }
        tab.discard(firstSession)
        eventually { db.workoutDao().sessionById(firstSession) == null }
        eventually { alerts.active == null }

        val again = workouts.start(first)!!.session.id
        workouts.markSet(again, supino, 1)
        alerts.schedule(again, db.workoutDao().sessionById(again)!!.restEndsAt!!)
        val second = routine("B").also { exercise(it, "Remada") }
        val vm = routineVm(second)
        vm.uiState.await { it.canStart }
        vm.start()
        vm.uiState.await { it.conflict != null }
        vm.endOtherAndStart()
        vm.openSession.await { it != null }

        assertNull("o alarme do treino concluído saiu", alerts.active)
    }

    @Test
    fun `modo treino - sessao inexistente carrega fechada`() = runTest {
        val state = sessionVm(404).uiState.await { it.isLoaded }

        assertFalse(state.isOpen)
        assertFalse(state.canFinish)
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}
