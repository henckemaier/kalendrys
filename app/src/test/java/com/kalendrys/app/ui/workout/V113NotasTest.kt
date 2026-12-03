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
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Notas N1 a N3 do QA na v1.13.0, confirmadas por execução: cada teste afirma o comportamento CERTO e FALHA
 * enquanto o defeito existir. Não é para integrar enquanto a produção não for corrigida.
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

    /** Dá tempo (de relógio de verdade) para um toque que NÃO deve fazer nada terminar de não fazer. */
    private suspend fun settle() = withContext(Dispatchers.Default) { delay(SETTLE_MS) }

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
        val vm = sessionVm(saved)
        vm.uiState.await { it.exercises.isNotEmpty() }

        vm.toggleSet(supino, 1)
        vm.stepReps(supino, 1, +1)

        eventually { sets(sessionId).size == 1 }
        vm.uiState.await { it.rows(supino)[0].done }
        settle()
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

    @Test
    fun `N3 relogio para tras entre dois treinos - a partida vem do treino concluido por ultimo`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 1)
        val a = workouts.start(routineId)!!.session.id
        workouts.markSet(a, supino, 1, SetValues(10, "30 kg"))
        clock.advanceBy(Duration.ofMinutes(1))
        workouts.finish(a)
        clock.advanceBy(Duration.ofHours(-2))
        val b = workouts.start(routineId)!!.session.id
        workouts.markSet(b, supino, 1, SetValues(10, "40 kg"))
        clock.advanceBy(Duration.ofMinutes(1))
        workouts.finish(b)
        clock.advanceBy(Duration.ofMinutes(1))
        val c = workouts.start(routineId)!!.session.id
        workouts.markSet(c, supino, 1)
        val load = sets(c).single().load
        println("NOTA N3 partida=$load")
        assertEquals("N3: o último treino concluído foi o de 40 kg", "40 kg", load)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val SETTLE_MS = 300L
    }
}
