package com.kalendrys.app.ui.workout

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.UndoOffers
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
import java.time.Duration
import java.time.LocalDateTime
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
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
 * Casos extras do modo treino e do aviso do descanso com a tela fora (v1.12.0, W3 e W4; ADR-0004 4.3,
 * 5.2.2 e 5.2.3), além do [WorkoutViewModelsTest]: cada ação do descanso seguida de sair da tela SEM
 * esperar a tela atualizar (+30 s, pular, desmarcar, descartar), toque duplo, duas saídas seguidas, e
 * uma sequência sorteada (semente fixa) de ações, saídas e voltas conferida a cada passo: com a tela
 * fora, o alarme é o do descanso que corria quando ela saiu; com a tela na frente, nenhum.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WorkoutRestAlertsExtrasTest {

    private lateinit var testDb: ViewModelTestDatabase
    private lateinit var db: AppDatabase
    private lateinit var routines: RoutineRepository
    private lateinit var exercises: ExerciseRepository
    private lateinit var workouts: WorkoutRepository
    private lateinit var undoOffers: UndoOffers
    private lateinit var appScope: CoroutineScope
    private val clock = FakeAppClock.at(LocalDateTime.of(2026, 11, 30, 10, 0))
    private val alerts = FakeRestAlerts()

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

    private suspend fun routine(title: String): Long =
        db.routineDao().insert(Routine(title = title, startMinute = 600, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT))

    private suspend fun exercise(routineId: Long, name: String, sets: Int, rest: Int?, position: Int = 0): Long =
        db.exerciseItemDao().insert(
            ExerciseItem(routineId = routineId, name = name, sets = sets, reps = 10, restSeconds = rest, position = position, createdAt = 0),
        )

    private suspend fun <T> StateFlow<T>.await(predicate: (T) -> Boolean): T =
        withContext(Dispatchers.Default) { withTimeout(TIMEOUT_MS) { first(predicate) } }

    private suspend fun eventually(condition: suspend () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(TIMEOUT_MS) { while (!condition()) delay(10) }
    }

    /** Espera as decisões de agendar lançadas no escopo do app. */
    private suspend fun settle() = withContext(Dispatchers.Default) {
        withTimeout(TIMEOUT_MS) { appScope.coroutineContext[Job]!!.children.toList().joinAll() }
    }

    private fun TestScope.sessionVm(sessionId: Long): WorkoutSessionViewModel =
        testDb.track(
            WorkoutSessionViewModel(SavedStateHandle(mapOf(WORKOUT_SESSION_ID_ARG to sessionId)), workouts, exercises, undoOffers, alerts, appScope),
        ).also { vm -> backgroundScope.launch { vm.uiState.collect {} } }

    private fun TestScope.routineVm(routineId: Long): WorkoutRoutineViewModel =
        testDb.track(WorkoutRoutineViewModel(SavedStateHandle(mapOf(WORKOUT_ROUTINE_ID_ARG to routineId)), routines, exercises, workouts, alerts))
            .also { vm -> backgroundScope.launch { vm.uiState.collect {} } }

    private suspend fun storedEnd(sessionId: Long): Long? = db.workoutDao().sessionById(sessionId)?.restEndsAt

    /** Treino com Supino (3 séries, 90 s), iniciado, a série 1 marcada (descanso em curso) e a tela na frente. */
    private suspend fun TestScope.restingSession(): Triple<WorkoutSessionViewModel, Long, Long> {
        val routineId = routine("Força")
        val supino = exercise(routineId, "Supino", sets = 3, rest = 90)
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.markSet(sessionId, supino, 1)
        val vm = sessionVm(sessionId)
        vm.uiState.await { it.isOpen && it.doneSets == 1 && it.session?.restEndsAt != null }
        vm.onScreenShown()
        return Triple(vm, sessionId, supino)
    }

    // ---- Cada ação do descanso seguida de sair, sem esperar a tela ----

    @Test
    fun `mais 30 s e sair logo depois agenda o fim estendido, uma vez`() = runTest {
        val (vm, sessionId, _) = restingSession()
        val end = storedEnd(sessionId)!!

        vm.extendRest()
        vm.onScreenHidden()
        settle()

        assertEquals(end + 30_000, storedEnd(sessionId))
        assertEquals(listOf(sessionId to end + 30_000), alerts.scheduled)
    }

    @Test
    fun `tres toques em mais 30 s somam 90 s e o alarme e o do ultimo fim`() = runTest {
        val (vm, sessionId, _) = restingSession()
        val end = storedEnd(sessionId)!!

        repeat(3) { vm.extendRest() }
        vm.onScreenHidden()
        settle()

        assertEquals(end + 90_000, storedEnd(sessionId))
        assertEquals(sessionId to end + 90_000, alerts.active)
        assertEquals(1, alerts.scheduled.size)
    }

    @Test
    fun `pular e sair logo depois nao agenda nada`() = runTest {
        val (vm, sessionId, _) = restingSession()

        vm.skipRest()
        vm.onScreenHidden()
        settle()

        assertNull(storedEnd(sessionId))
        assertTrue(alerts.scheduled.isEmpty())
    }

    @Test
    fun `desmarcar a serie do descanso e sair logo depois nao agenda nada`() = runTest {
        val (vm, sessionId, supino) = restingSession()

        vm.toggleSet(supino, 1) // a última feita: desmarca e cancela o descanso dela
        vm.onScreenHidden()
        settle()

        assertTrue(db.workoutDao().setsOf(sessionId).isEmpty())
        assertTrue(alerts.scheduled.isEmpty())
    }

    @Test
    fun `descartar e sair antes de o descarte terminar nao agenda nada`() = runTest {
        val (vm, sessionId, _) = restingSession()

        vm.discard()
        vm.onScreenHidden()
        settle()

        vm.closed.await { it }
        assertNull(db.workoutDao().sessionById(sessionId))
        assertTrue(alerts.scheduled.isEmpty())
    }

    @Test
    fun `treino descartado por fora com a tela aberta - sair nao agenda nada`() = runTest {
        val (vm, sessionId, _) = restingSession()
        workouts.discard(sessionId)

        vm.onScreenHidden()
        settle()

        assertTrue(alerts.scheduled.isEmpty())
        assertFalse(vm.uiState.await { it.isLoaded && it.session == null }.isOpen)
    }

    // ---- Toque duplo e saídas repetidas ----

    @Test
    fun `toque duplo na proxima serie grava uma serie e um descanso, e sair agenda esse fim`() = runTest {
        val (vm, sessionId, supino) = restingSession()
        clock.advanceBy(Duration.ofSeconds(20))

        vm.toggleSet(supino, 2)
        vm.toggleSet(supino, 2) // a tela ainda mostra a série 2 como a próxima
        vm.onScreenHidden()
        settle()

        assertEquals(listOf(1, 2), db.workoutDao().setsOf(sessionId).map { it.setNumber })
        assertEquals(clock.nowMillis() + 90_000, storedEnd(sessionId))
        assertEquals(listOf(sessionId to clock.nowMillis() + 90_000), alerts.scheduled)
    }

    @Test
    fun `duas saidas seguidas (parar e desmontar a tela) deixam um alarme so, com o mesmo fim`() = runTest {
        val (vm, sessionId, _) = restingSession()
        val end = storedEnd(sessionId)!!

        vm.onScreenHidden()
        vm.onScreenHidden()
        settle()

        // A primeira decisão pode ter chegado antes da segunda saída: no máximo repete o MESMO fim.
        assertEquals(listOf(sessionId to end), alerts.scheduled.distinct())
        assertEquals(sessionId to end, alerts.active)
    }

    @Test
    fun `sair, o descanso vencer la fora, voltar e sair de novo - o aviso sai da barra e nada e agendado`() = runTest {
        val (vm, sessionId, _) = restingSession()
        vm.onScreenHidden()
        settle()
        assertNotNull(alerts.active)

        clock.advanceBy(Duration.ofSeconds(91))
        vm.onScreenShown()
        assertNull("voltar cancela o alarme e o aviso já mostrado", alerts.active)
        vm.onScreenHidden()
        settle()

        assertNull(alerts.active)
        assertEquals(1, alerts.scheduled.size)
        assertNotNull("o fim vencido continua gravado", storedEnd(sessionId))
    }

    @Test
    fun `concluir com descanso em curso e desfazer - a sessao reaberta nao tem descanso nem alarme`() = runTest {
        val (vm, sessionId, _) = restingSession()

        vm.finish()
        vm.onScreenHidden()
        eventually { undoOffers.pending.value != null }
        undoOffers.undo(undoOffers.pending.value!!).join()
        settle()

        val reopened = db.workoutDao().sessionById(sessionId)!!
        assertNull(reopened.finishedAt)
        assertNull(reopened.restEndsAt)
        assertTrue(alerts.scheduled.isEmpty())
        // A tela nova da sessão reaberta: sair não agenda (não há descanso).
        val again = sessionVm(sessionId)
        again.uiState.await { it.isOpen }
        again.onScreenShown()
        again.onScreenHidden()
        settle()
        assertNull(alerts.active)
    }

    // ---- Iniciar: toque duplo e dois treinos ao mesmo tempo ----

    @Test
    fun `iniciar duas vezes seguidas cria uma sessao so`() = runTest {
        val routineId = routine("Força").also { exercise(it, "Supino", sets = 2, rest = 60) }
        val vm = routineVm(routineId)
        vm.uiState.await { it.canStart }

        vm.start()
        vm.start()
        val opened = vm.openSession.await { it != null }

        eventually { !vm.uiState.value.starting }
        assertEquals(opened, db.workoutDao().inProgress()?.id)
        assertNull(vm.uiState.value.conflict)
    }

    @Test
    fun `dois treinos iniciados ao mesmo tempo - um abre e o outro pergunta`() = runTest {
        val a = routine("A").also { exercise(it, "Supino", sets = 2, rest = 60) }
        val b = routine("B").also { exercise(it, "Remada", sets = 2, rest = 60) }
        val first = routineVm(a)
        val second = routineVm(b)
        first.uiState.await { it.canStart }
        second.uiState.await { it.canStart }

        first.start()
        second.start()
        eventually { !first.uiState.value.starting && !second.uiState.value.starting }

        val session = db.workoutDao().inProgress()!!
        assertEquals(a, session.routineId)
        assertEquals(session.id, first.openSession.value)
        assertNull(second.openSession.value)
        assertEquals(session.id, second.uiState.await { it.conflict != null }.conflict?.session?.id)
    }

    @Test
    fun `encerrar o atual e iniciar tocado duas vezes conclui um e inicia um`() = runTest {
        val a = routine("A")
        val supino = exercise(a, "Supino", sets = 2, rest = 60)
        val b = routine("B").also { exercise(it, "Remada", sets = 2, rest = 60) }
        val other = workouts.start(a)!!.session.id
        workouts.markSet(other, supino, 1)
        alerts.schedule(other, storedEnd(other)!!)
        val vm = routineVm(b)
        vm.uiState.await { it.canStart }
        vm.start()
        vm.uiState.await { it.conflict != null }

        vm.endOtherAndStart()
        vm.endOtherAndStart()
        val opened = vm.openSession.await { it != null }
        eventually { !vm.uiState.value.starting }

        assertNotNull("o treino A foi concluído", db.workoutDao().sessionById(other)!!.finishedAt)
        val current = db.workoutDao().inProgress()!!
        assertEquals(b, current.routineId)
        assertEquals(current.id, opened)
        assertFalse(vm.uiState.value.endFailed)
        assertNull("o alarme do treino que saiu foi cancelado", alerts.active)
    }

    // ---- Sequência sorteada ----

    @Test
    fun `sequencia sorteada de acoes, saidas e voltas - fora, o alarme e o do descanso que corria ao sair, na frente, nenhum`() = runTest {
        val random = Random(1204)
        repeat(12) { round ->
            val routineId = routine("Treino $round")
            exercise(routineId, "A", sets = 3, rest = 60, position = 0)
            exercise(routineId, "B", sets = 2, rest = null, position = 1)
            exercise(routineId, "C", sets = 2, rest = 30, position = 2)
            val sessionId = workouts.start(routineId)!!.session.id
            val vm = sessionVm(sessionId)
            vm.uiState.await { it.isOpen && it.exercises.size == 3 }
            vm.onScreenShown()
            var visible = true
            var expected: Pair<Long, Long>? = null

            repeat(14) { step ->
                val where = "rodada $round, passo $step"
                if (visible) {
                    // Uma ação (ou nenhuma) e, às vezes, sair logo em seguida, sem esperar a tela.
                    when (random.nextInt(6)) {
                        0, 1 -> {
                            // Barreira: as ações anteriores terminaram e a tela mostra o que está no banco.
                            workouts.runningRestEnd(sessionId)
                            val sets = db.workoutDao().setsOf(sessionId).size
                            val state = vm.uiState.await { it.doneSets == sets }
                            val target = state.exercises.random(random)
                            val number = if (random.nextBoolean()) target.next ?: target.undoable else target.undoable ?: target.next
                            if (number != null) vm.toggleSet(target.item.id, number)
                        }
                        2 -> vm.extendRest()
                        3 -> vm.skipRest()
                        4 -> clock.advanceBy(Duration.ofSeconds(random.nextLong(1, 45)))
                        else -> Unit
                    }
                    when (random.nextInt(4)) {
                        0 -> {
                            vm.onScreenHidden()
                            if (random.nextBoolean()) vm.onScreenHidden()
                            // Lida depois das ações em andamento (a trava é uma fila) e com o relógio parado.
                            expected = workouts.runningRestEnd(sessionId)?.let { sessionId to it }
                            visible = false
                            settle()
                        }
                        1 -> {
                            // Sai e volta em seguida: nada pode ficar agendado.
                            vm.onScreenHidden()
                            vm.onScreenShown()
                            settle()
                        }
                        else -> settle()
                    }
                } else {
                    when (random.nextInt(3)) {
                        0 -> {
                            vm.onScreenShown()
                            visible = true
                            expected = null
                        }
                        // O tempo passa lá fora: o alarme agendado não muda.
                        1 -> clock.advanceBy(Duration.ofSeconds(random.nextLong(1, 120)))
                        else -> {
                            // Outra saída sem volta (a tela desmontada depois de parada): reavalia agora.
                            vm.onScreenHidden()
                            workouts.runningRestEnd(sessionId)?.let { expected = sessionId to it }
                            settle()
                        }
                    }
                }
                assertEquals(where, expected, alerts.active)
            }

            vm.onScreenShown()
            settle()
            assertNull("rodada $round: de volta à frente", alerts.active)
            workouts.discard(sessionId)
        }
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}
