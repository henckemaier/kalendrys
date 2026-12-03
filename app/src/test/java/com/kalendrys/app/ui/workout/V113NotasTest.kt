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
import com.kalendrys.app.testutil.FakeAppClock
import com.kalendrys.app.testutil.FakeRestAlerts
import com.kalendrys.app.testutil.TEST_CREATED_AT
import com.kalendrys.app.testutil.ViewModelTestDatabase
import com.kalendrys.app.testutil.testRoutineRepository
import com.kalendrys.app.testutil.testUndoOffers
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Notas N1 e N2 do QA (Lince) na v1.13.0, confirmadas por execução e corrigidas: cada teste afirma o
 * comportamento CERTO (falhava com o defeito). O N3 ficou como limite aceito (ADR-0005 14.21) e não entra.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class V113NotasTest {

    private lateinit var testDb: ViewModelTestDatabase
    private lateinit var db: AppDatabase
    private lateinit var exercises: ExerciseRepository
    private lateinit var workouts: WorkoutRepository
    private val clock = FakeAppClock.at(LocalDateTime.of(2026, 12, 3, 10, 0))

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

    /**
     * Um estado NOVO com o mesmo conteúdo do [saved], como o sistema devolve depois de matar o app: só o que
     * foi guardado volta, e tudo tem de ser de um tipo que o sistema sabe guardar.
     */
    private fun restored(saved: SavedStateHandle): SavedStateHandle {
        val content = saved.keys().associateWith { saved.get<Any?>(it) }
        for ((key, value) in content) {
            val storable = value == null || value is Long || value is Int || value is String || (value is ArrayList<*> && value.all { it is String })
            assertTrue("[$key] guardado num tipo que o sistema não guarda: ${value?.javaClass}", storable)
        }
        return SavedStateHandle(content)
    }

    /** Tudo o que há de rascunho no estado guardado (as listas de texto), sem depender do nome da chave. */
    private fun savedLines(saved: SavedStateHandle): List<String> =
        saved.keys().mapNotNull { saved.get<Any?>(it) as? ArrayList<*> }.flatten().map { it.toString() }

    private fun WorkoutSessionViewModel.UiState.rows(exerciseId: Long) =
        exercises.single { it.item.id == exerciseId }.rows

    private suspend fun sets(sessionId: Long) = db.workoutDao().setsOf(sessionId)

    @Test
    fun `N1 Feito e mais um em seguida - o mais um nao pode se perder`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        val saved = handle(sessionId)
        // UMA thread para o ViewModel, como no aparelho (lá tudo dele roda na principal). Com o despachante solto, a
        // volta da gravação rodava na thread do banco ENQUANTO o teste tocava o +1 em outra: o rascunho podia ser
        // posto depois de a volta já tê-lo conferido, e o teste esperava para sempre (falha no CI, run 47124954121).
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val vm = sessionVm(saved)
        pump { vm.uiState.value.exercises.isNotEmpty() }

        vm.toggleSet(supino, 1)
        // O Feito saiu para gravar (o banco trabalha na thread dele); o +1 chega com a gravação em andamento.
        testScheduler.runCurrent()
        vm.stepReps(supino, 1, +1)

        // O rascunho da série só sai depois de a correção terminar (na mesma trava): "série gravada e rascunho
        // vazio" quer dizer "o +1 já foi tratado". Sem a correção do N1 a asserção abaixo pega o 10.
        pump { savedLines(saved).isEmpty() && runBlocking { sets(sessionId) }.size == 1 }
        val set = sets(sessionId).single()
        println("NOTA N1 gravado=${set.reps} linha=${vm.uiState.value.rows(supino)[0].values} guardado=${savedLines(saved)}")
        assertEquals("N1: o +1 tocado logo depois do Feito tem de ficar gravado", 11, set.reps)
    }

    @Test
    fun `N2 relogio para tras entre duas series - a hora do descanso e a da serie que o abriu`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 3)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))
        vm.uiState.await { it.exercises.isNotEmpty() }
        val first = clock.nowMillis()
        vm.toggleSet(supino, 1)
        vm.uiState.await { it.rows(supino)[0].done }
        clock.advanceBy(Duration.ofSeconds(-30))
        val second = clock.nowMillis()
        vm.toggleSet(supino, 2)
        val state = vm.uiState.await { it.session?.restEndsAt == second + 60_000 && it.rows(supino)[1].done }
        println("NOTA N2 comeco=${state.restStartedAt} serie1=$first serie2=$second fim=${state.session?.restEndsAt}")
        assertEquals("N2: o começo do descanso é a hora da série 2, que o abriu (a série 1 foi em $first)", second, state.restStartedAt)
    }

    /** Faz o despachante de teste andar até [condition], esperando também as threads do banco. */
    private fun TestScope.pump(condition: () -> Boolean) {
        repeat(PUMP_ROUNDS) {
            testScheduler.advanceUntilIdle()
            if (condition()) return
            Thread.sleep(10)
        }
        throw AssertionError("condição não satisfeita")
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val PUMP_ROUNDS = 1_500
    }
}
