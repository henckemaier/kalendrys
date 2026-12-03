package com.kalendrys.app.ui.workout

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.Routine
import com.kalendrys.app.data.repository.ExerciseRepository
import com.kalendrys.app.data.repository.WorkoutRepository
import com.kalendrys.app.domain.RoutineKind
import com.kalendrys.app.domain.SetValues
import com.kalendrys.app.testutil.FakeAppClock
import com.kalendrys.app.testutil.FakeRestAlerts
import com.kalendrys.app.testutil.TEST_CREATED_AT
import com.kalendrys.app.testutil.ViewModelTestDatabase
import com.kalendrys.app.testutil.testRoutineRepository
import com.kalendrys.app.testutil.testUndoOffers
import java.time.Duration
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * O modo treino por páginas no ViewModel (v1.13.0, ADR-0005 14.2 e 14.3, T2): valores mostrados em cada
 * série (de partida, ajustados e gravados), ajuste que sobrevive à recriação, correção de série feita, a
 * página de abertura e o aviso de exercício concluído com a página do próximo (P82).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WorkoutSessionPagesViewModelTest {

    private lateinit var testDb: ViewModelTestDatabase
    private lateinit var db: AppDatabase
    private lateinit var exercises: ExerciseRepository
    private lateinit var workouts: WorkoutRepository
    private val clock = FakeAppClock.at(LocalDateTime.of(2026, 12, 2, 10, 0))

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        testDb = ViewModelTestDatabase(ApplicationProvider.getApplicationContext<Context>())
        db = testDb.db
        exercises = ExerciseRepository(db.exerciseItemDao(), clock)
        workouts = WorkoutRepository(db, testRoutineRepository(db), clock)
    }

    @After
    fun tearDown() {
        testDb.close()
        Dispatchers.resetMain()
    }

    private suspend fun routine(): Long = db.routineDao().insert(
        Routine(title = "Força", startMinute = 600, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT),
    )

    private suspend fun exercise(routineId: Long, name: String, sets: Int, load: String? = "20 kg", position: Int = 0): Long =
        db.exerciseItemDao().insert(
            ExerciseItem(
                routineId = routineId, name = name, sets = sets, reps = 10, load = load, restSeconds = 60,
                position = position, createdAt = 0,
            ),
        )

    private suspend fun <T> StateFlow<T>.await(predicate: (T) -> Boolean): T =
        withContext(Dispatchers.Default) { withTimeout(TIMEOUT_MS) { first(predicate) } }

    private suspend fun eventually(condition: suspend () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(TIMEOUT_MS) { while (!condition()) delay(10) }
    }

    private fun TestScope.sessionVm(handle: SavedStateHandle): WorkoutSessionViewModel =
        testDb.track(
            WorkoutSessionViewModel(
                handle, workouts, exercises,
                testUndoOffers(testDb, testRoutineRepository(db), clock = { clock.nowMillis() }, workouts = workouts),
                FakeRestAlerts(), testDb.appScope(),
            ),
        ).also { vm -> backgroundScope.launch { vm.uiState.collect {} } }

    private fun handle(sessionId: Long) = SavedStateHandle(mapOf(WORKOUT_SESSION_ID_ARG to sessionId))

    private fun WorkoutSessionViewModel.UiState.rows(exerciseId: Long) =
        exercises.single { it.item.id == exerciseId }.rows

    @Test
    fun `linhas - de partida da rotina e do ultimo treino, a da vez em destaque e so ela marca`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 3)
        // Último treino concluído: série 1 com 24 kg, série 2 sem peso (A1: cai para a rotina).
        val previous = workouts.start(routineId)!!.session.id
        workouts.markSet(previous, supino, 1, SetValues(8, "24 kg"))
        workouts.markSet(previous, supino, 2, SetValues(8, null))
        clock.advanceBy(Duration.ofMinutes(1))
        workouts.finish(previous)
        clock.advanceBy(Duration.ofMinutes(1))
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))

        val rows = vm.uiState.await { it.exercises.isNotEmpty() }.rows(supino)

        assertEquals(listOf(SetValues(10, "24 kg"), SetValues(10, "20 kg"), SetValues(10, "20 kg")), rows.map { it.values })
        assertEquals(listOf(true, false, false), rows.map { it.current })
        assertEquals(listOf(true, false, false), rows.map { it.canToggle })
    }

    @Test
    fun `ajustar a serie por fazer muda so a tela, e marcar grava os numeros mostrados`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))
        vm.uiState.await { it.exercises.isNotEmpty() }

        vm.stepReps(supino, 1, -1)
        vm.stepReps(supino, 1, -1)
        vm.stepLoad(supino, 1, +1)
        vm.stepLoad(supino, 2, -1)
        // As duas linhas NA MESMA condição: o estado junta fluxos de threads diferentes (o banco na dele) e pode sair
        // um estado intermediário, com a linha 1 já pronta e a 2 ainda não (instável no CI, rodada do Lince).
        val state = vm.uiState.await {
            it.rows(supino)[0].values == SetValues(8, "21 kg") && it.rows(supino)[1].values == SetValues(10, "19 kg")
        }
        assertEquals(SetValues(10, "19 kg"), state.rows(supino)[1].values)
        assertEquals("nada gravado ainda", 0, db.workoutDao().setsOf(sessionId).size)

        vm.toggleSet(supino, 1)
        eventually { db.workoutDao().setsOf(sessionId).size == 1 }
        val set = db.workoutDao().setsOf(sessionId).single()
        assertEquals(8 to "21 kg", set.reps to set.load)
        val after = vm.uiState.await { it.rows(supino)[0].done }
        assertEquals("a série 2 guarda o seu ajuste", SetValues(10, "19 kg"), after.rows(supino)[1].values)
    }

    @Test
    fun `ajustar e marcar sem deixar o fluxo andar grava o ajustado (A1 da revisao da T2)`() = runTest {
        // A tela (uiState) só anda quando o despachante principal anda: entre os toques ela fica para trás.
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))
        pump { vm.uiState.value.exercises.isNotEmpty() }

        // Os três seguidos, sem deixar o fluxo andar: o Feito tem de levar o +1 e o -1.
        vm.stepLoad(supino, 1, +1)
        vm.stepReps(supino, 1, -1)
        assertEquals("a tela ainda está para trás", SetValues(10, "20 kg"), vm.uiState.value.rows(supino)[0].values)
        vm.toggleSet(supino, 1)

        pump { runBlocking { db.workoutDao().setsOf(sessionId) }.size == 1 }
        val set = db.workoutDao().setsOf(sessionId).single()
        assertEquals(9 to "21 kg", set.reps to set.load)
    }

    /** Faz o despachante de teste andar até [condition], esperando também as threads do Room. */
    private fun TestScope.pump(condition: () -> Boolean) {
        repeat(PUMP_ROUNDS) {
            testScheduler.advanceUntilIdle()
            if (condition()) return
            Thread.sleep(10)
        }
        throw AssertionError("condição não satisfeita")
    }

    @Test
    fun `serie feita - menos, mais e editar corrigem o gravado`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))
        vm.uiState.await { it.exercises.isNotEmpty() }
        vm.toggleSet(supino, 1)
        vm.uiState.await { it.rows(supino)[0].done }

        vm.stepReps(supino, 1, +1)
        eventually { db.workoutDao().setsOf(sessionId).single().reps == 11 }
        vm.stepLoad(supino, 1, +1)
        eventually { db.workoutDao().setsOf(sessionId).single().load == "21 kg" }
        vm.editLoad(supino, 1, "  corporal ")
        eventually { db.workoutDao().setsOf(sessionId).single().load == "corporal" }
        // Peso que não é número: menos e mais não fazem nada.
        vm.stepLoad(supino, 1, +1)
        vm.editLoad(supino, 1, "   ")
        eventually { db.workoutDao().setsOf(sessionId).single().load == null }
        assertEquals(11, db.workoutDao().setsOf(sessionId).single().reps)
    }

    @Test
    fun `Editar pesos - 22,5 kg por fazer grava ao marcar, a feita e corrigida sozinha, e a rotina nao muda (14_34)`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 3)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))
        vm.uiState.await { it.exercises.isNotEmpty() }
        vm.toggleSet(supino, 1)
        eventually { db.workoutDao().setsOf(sessionId).size == 1 }
        vm.uiState.await { it.rows(supino)[0].done }

        // O que o diálogo faz ao salvar: editLoad só nas séries que mudaram.
        vm.editLoad(supino, 1, "21 kg")
        vm.editLoad(supino, 2, "22,5 kg")
        eventually { db.workoutDao().setsOf(sessionId).single().load == "21 kg" }
        val state = vm.uiState.await { it.rows(supino)[1].values.load == "22,5 kg" }
        assertEquals("a série 3 não mudou", "20 kg", state.rows(supino)[2].values.load)

        vm.toggleSet(supino, 2)
        eventually { db.workoutDao().setsOf(sessionId).size == 2 }
        assertEquals(listOf("21 kg", "22,5 kg"), db.workoutDao().setsOf(sessionId).sortedBy { it.setNumber }.map { it.load })
        assertEquals("a rotina não muda (P87)", "20 kg", db.exerciseItemDao().byRoutine(routineId).single().load)
    }

    @Test
    fun `o ajuste ainda nao gravado sobrevive a recriacao`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        val saved = handle(sessionId)
        val first = sessionVm(saved)
        first.uiState.await { it.exercises.isNotEmpty() }
        first.stepReps(supino, 2, +3)
        first.editLoad(supino, 2, "banda | vermelha")
        first.uiState.await { it.rows(supino)[1].values == SetValues(13, "banda | vermelha") }
        // 14.35: o ajuste vai ao banco pela fila do treino; o ViewModel novo lê de lá.
        eventually { draftsInDb(sessionId)[supino to 2] == SetValues(13, "banda | vermelha") }

        val second = sessionVm(saved)
        val rows = second.uiState.await { it.exercises.isNotEmpty() }.rows(supino)

        assertEquals(SetValues(13, "banda | vermelha"), rows[1].values)
        assertEquals(SetValues(10, "20 kg"), rows[0].values)
    }

    @Test
    fun `pagina de abertura e aviso de exercicio concluido com a pagina do proximo, dando a volta`() = runTest {
        val routineId = routine()
        val a = exercise(routineId, "A", sets = 1, position = 0)
        val b = exercise(routineId, "B", sets = 1, position = 1)
        val c = exercise(routineId, "C", sets = 1, position = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.markSet(sessionId, a, 1)
        val vm = sessionVm(handle(sessionId))
        val events = mutableListOf<WorkoutSessionViewModel.ExerciseDone>()
        backgroundScope.launch { vm.events.collect { events += it } }

        assertEquals("abre no primeiro com série a fazer", 1, vm.uiState.await { it.exercises.size == 3 }.startPage)

        vm.toggleSet(c, 1)
        eventually { events.size == 1 }
        assertEquals(WorkoutSessionViewModel.ExerciseDone("C", nextPage = 1), events[0])

        vm.uiState.await { it.exercises[2].isComplete }
        vm.toggleSet(b, 1)
        eventually { events.size == 2 }
        assertEquals("B", events[1].name)
        assertNull("nenhum com série a fazer: fica", events[1].nextPage)
    }

    // --- O ajuste gravado (ADR-0005 14.35, decisão 2) ---

    private suspend fun draftsInDb(sessionId: Long) =
        db.workoutDao().draftsOf(sessionId).associate { (it.exerciseId to it.setNumber) to SetValues(it.reps, it.load) }

    @Test
    fun `sair pelo X e voltar, ou processo novo - o ajuste vem do banco, sem estado salvo`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 3)
        val sessionId = workouts.start(routineId)!!.session.id
        val first = sessionVm(handle(sessionId))
        first.uiState.await { it.exercises.isNotEmpty() }
        first.editLoad(supino, 2, "22,5 kg")
        first.stepReps(supino, 3, +2)
        eventually { draftsInDb(sessionId).size == 2 }

        // Um ViewModel novo com um SavedStateHandle só com a sessão: o que sobra é o banco.
        val second = sessionVm(handle(sessionId))
        val rows = second.uiState.await { it.exercises.isNotEmpty() }.rows(supino)
        assertEquals(SetValues(10, "20 kg"), rows[0].values)
        assertEquals(SetValues(10, "22,5 kg"), rows[1].values)
        assertEquals(SetValues(12, "20 kg"), rows[2].values)
        assertEquals("a rotina não muda", "20 kg", db.exerciseItemDao().byRoutine(routineId).single().load)
        assertEquals(10, db.exerciseItemDao().byRoutine(routineId).single().reps)
    }

    @Test
    fun `marcar grava o ajuste e apaga o ajuste da serie, os outros ficam`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))
        vm.uiState.await { it.exercises.isNotEmpty() }
        vm.editLoad(supino, 1, "21 kg")
        vm.editLoad(supino, 2, "corporal")
        eventually { draftsInDb(sessionId).size == 2 }
        vm.toggleSet(supino, 1)
        eventually { db.workoutDao().setsOf(sessionId).size == 1 }
        assertEquals("21 kg", db.workoutDao().setsOf(sessionId).single().load)
        assertEquals(mapOf((supino to 2) to SetValues(10, "corporal")), draftsInDb(sessionId))
    }

    @Test
    fun `ajuste que chega depois da marcacao nao grava rascunho de serie feita`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.markSet(sessionId, supino, 1)
        assertFalse(workouts.saveDraft(sessionId, supino, 1, SetValues(9, "9 kg")))
        assertTrue(workouts.saveDraft(sessionId, supino, 2, SetValues(9, "9 kg")))
        assertEquals(mapOf((supino to 2) to SetValues(9, "9 kg")), draftsInDb(sessionId))
    }

    @Test
    fun `descartar apaga os ajustes do treino`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.saveDraft(sessionId, supino, 1, SetValues(8, "30 kg"))
        assertTrue(workouts.discard(sessionId))
        assertTrue(draftsInDb(sessionId).isEmpty())
    }

    @Test
    fun `concluir e desfazer mantem o ajuste, treino novo apaga os que sobraram`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 3)
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.markSet(sessionId, supino, 1)
        workouts.saveDraft(sessionId, supino, 2, SetValues(11, "25 kg"))
        val finish = workouts.finish(sessionId)!!
        assertEquals("concluir não apaga", 1, draftsInDb(sessionId).size)
        assertTrue(workouts.undoFinish(finish))
        val vm = sessionVm(handle(sessionId))
        val rows = vm.uiState.await { it.exercises.isNotEmpty() }.rows(supino)
        assertEquals("o Desfazer volta com o ajuste", SetValues(11, "25 kg"), rows[1].values)

        workouts.finish(sessionId)!!
        val next = workouts.start(routineId)!!
        assertTrue(next.created)
        assertTrue("treino novo apaga os que sobraram", db.workoutDao().draftsOf(sessionId).isEmpty())
        assertEquals("a rotina não muda", "20 kg", db.exerciseItemDao().byRoutine(routineId).single().load)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val PUMP_ROUNDS = 500
    }
}
