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
 * O modo treino por páginas no ViewModel (v1.13.0, ADR-0005 14.2, 14.3 e 14.8), além do que a entrega cobre:
 * toques rápidos (muitos ajustes e o Feito em seguida; muitas correções sem esperar; Feito duas vezes), o
 * estado guardado voltando numa instância nova com um estado novo (como depois de o sistema matar o app), o
 * rascunho com pesos estranhos, o aviso de exercício concluído ao desmarcar e marcar de novo, a hora do
 * descanso, e a página mostrando o mesmo que o repositório grava sem valores.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WorkoutSessionPagesViewModelExtrasTest {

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
     * Os ajustes gravados no banco (v1.13.0, ADR-0005 14.35: o ajuste de série por fazer saiu do estado da tela e
     * foi para a tabela workout_set_draft), lidos direto da tabela, sem passar pela trava do repositório.
     */
    private fun draftsInDb(sessionId: Long): Map<Pair<Long, Int>, SetValues> =
        runBlocking { db.workoutDao().draftsOf(sessionId) }.associate { (it.exerciseId to it.setNumber) to SetValues(it.reps, it.load) }

    private val noDrafts = emptyMap<Pair<Long, Int>, SetValues>()

    private fun WorkoutSessionViewModel.UiState.rows(exerciseId: Long) =
        exercises.single { it.item.id == exerciseId }.rows

    private suspend fun sets(sessionId: Long) = db.workoutDao().setsOf(sessionId)

    // --- Toques rápidos -----------------------------------------------------------------------------

    @Test
    fun `vinte toques de mais nas repeticoes, cinco no peso e o Feito em seguida gravam tudo`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))
        vm.uiState.await { it.exercises.isNotEmpty() }

        repeat(20) { vm.stepReps(supino, 1, +1) }
        repeat(5) { vm.stepLoad(supino, 1, +1) }
        vm.stepReps(supino, 1, -3)
        vm.toggleSet(supino, 1)

        eventually { sets(sessionId).size == 1 }
        val set = sets(sessionId).single()
        assertEquals(27 to "25 kg", set.reps to set.load)
        val after = vm.uiState.await { it.rows(supino)[0].done }
        assertEquals(SetValues(27, "25 kg"), after.rows(supino)[0].values)
        assertEquals("a série 2 não foi tocada", SetValues(10, "20 kg"), after.rows(supino)[1].values)
    }

    @Test
    fun `serie feita - trinta correcoes seguidas sem esperar a tela, de repeticoes e de peso, nenhuma se perde`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))
        vm.uiState.await { it.exercises.isNotEmpty() }
        vm.toggleSet(supino, 1)
        vm.uiState.await { it.rows(supino)[0].done }
        val markedAt = sets(sessionId).single().doneAt
        val restEnd = db.workoutDao().sessionById(sessionId)!!.restEndsAt
        clock.advanceBy(Duration.ofSeconds(20))

        repeat(15) {
            vm.stepReps(supino, 1, +1)
            vm.stepLoad(supino, 1, +1)
        }

        eventually { sets(sessionId).single().let { it.reps == 25 && it.load == "35 kg" } }
        vm.stepReps(supino, 1, -1)
        vm.editLoad(supino, 1, "  40,5 kg ")
        vm.stepLoad(supino, 1, -1)
        eventually { sets(sessionId).single().let { it.reps == 24 && it.load == "39,5 kg" } }
        assertEquals("a hora da série não muda", markedAt, sets(sessionId).single().doneAt)
        assertEquals("o descanso não muda", restEnd, db.workoutDao().sessionById(sessionId)!!.restEndsAt)
    }

    @Test
    fun `Feito duas vezes em seguida grava uma serie so, nao desmarca, e avisa uma vez`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 1, position = 0)
        exercise(routineId, "Rosca", sets = 1, position = 1)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))
        val events = CopyOnWriteArrayList<WorkoutSessionViewModel.ExerciseDone>()
        backgroundScope.launch { vm.events.collect { events += it } }
        vm.uiState.await { it.exercises.size == 2 }

        vm.toggleSet(supino, 1)
        vm.toggleSet(supino, 1)

        eventually { events.size == 1 }
        settle()
        assertEquals(1, sets(sessionId).size)
        assertEquals(listOf(WorkoutSessionViewModel.ExerciseDone("Supino", nextPage = 1)), events.toList())
    }

    @Test
    fun `toque em exercicio ou serie que nao existe, e Feito em serie que nao e a da vez, nao fazem nada`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 3)
        val sessionId = workouts.start(routineId)!!.session.id
        val saved = handle(sessionId)
        val vm = sessionVm(saved)
        vm.uiState.await { it.exercises.isNotEmpty() }

        vm.toggleSet(999, 1)
        vm.toggleSet(supino, 2)
        vm.toggleSet(supino, 3)
        vm.toggleSet(supino, 0)
        vm.stepReps(999, 1, +1)
        vm.stepReps(supino, 9, +1)
        vm.stepLoad(supino, 0, +1)
        vm.editLoad(999, 1, "x")
        settle()

        assertEquals(0, sets(sessionId).size)
        assertEquals("nenhum ajuste gravado", noDrafts, draftsInDb(sessionId))
        assertEquals(List(3) { SetValues(10, "20 kg") }, vm.uiState.value.rows(supino).map { it.values })
    }

    @Test
    fun `passo que nao muda nada nao cria rascunho - limites das repeticoes e do peso, e peso que nao e numero`() = runTest {
        val routineId = routine()
        val zero = exercise(routineId, "Prancha", sets = 1, load = "0 kg", position = 0)
        val text = exercise(routineId, "Barra", sets = 1, load = "corporal", position = 1)
        val top = exercise(routineId, "Leg", sets = 1, load = "999 kg", position = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        val saved = handle(sessionId)
        val vm = sessionVm(saved)
        vm.uiState.await { it.exercises.size == 3 }

        vm.stepLoad(zero, 1, -1)
        vm.stepLoad(text, 1, +1)
        vm.stepLoad(text, 1, -1)
        vm.stepLoad(top, 1, +1)
        vm.editLoad(text, 1, " corporal ")
        settle()
        assertEquals(noDrafts, draftsInDb(sessionId))

        // Repetições até o limite de baixo: o rascunho para em 1 e os toques a mais não mudam nada.
        repeat(15) { vm.stepReps(zero, 1, -1) }
        val state = vm.uiState.await { it.rows(zero)[0].values.reps == 1 }
        assertEquals(SetValues(1, "0 kg"), state.rows(zero)[0].values)
        eventually { draftsInDb(sessionId) == mapOf((zero to 1) to SetValues(1, "0 kg")) }
    }

    // --- Ajuste gravado ----------------------------------------------------------------------------

    @Test
    fun `depois de fechar a tela ou de o sistema matar o app, os ajustes de varias series e exercicios voltam do banco, e marcar grava o ajustado`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2, position = 0)
        val barra = exercise(routineId, "Barra", sets = 1, load = "corporal", position = 1)
        val sessionId = workouts.start(routineId)!!.session.id
        val saved = handle(sessionId)
        val first = sessionVm(saved)
        first.uiState.await { it.exercises.size == 2 }
        first.stepReps(supino, 1, -2)
        first.stepLoad(supino, 2, +3)
        first.editLoad(barra, 1, "banda | azul | 2")
        first.stepReps(barra, 1, +5)
        // A tela nova lê o banco ao abrir: espera as gravações da primeira terminarem (limite L1 da 14.36).
        eventually {
            draftsInDb(sessionId) == mapOf(
                (supino to 1) to SetValues(8, "20 kg"), (supino to 2) to SetValues(10, "23 kg"), (barra to 1) to SetValues(15, "banda | azul | 2"),
            )
        }

        val second = sessionVm(handle(sessionId))
        val state = second.uiState.await { it.exercises.size == 2 }
        assertEquals(listOf(SetValues(8, "20 kg"), SetValues(10, "23 kg")), state.rows(supino).map { it.values })
        assertEquals(SetValues(15, "banda | azul | 2"), state.rows(barra)[0].values)

        second.toggleSet(supino, 1)
        eventually { sets(sessionId).size == 1 }
        assertEquals(8 to "20 kg", sets(sessionId).single().let { it.reps to it.load })
        second.toggleSet(barra, 1)
        eventually { sets(sessionId).size == 2 }
        assertEquals(15 to "banda | azul | 2", sets(sessionId).first { it.exerciseId == barra }.let { it.reps to it.load })
        eventually { draftsInDb(sessionId) == mapOf((supino to 2) to SetValues(10, "23 kg")) }
    }

    @Test
    fun `marcar apaga o ajuste da serie no banco e deixa o das outras - a tela nova mostra a feita com o gravado`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        val saved = handle(sessionId)
        val first = sessionVm(saved)
        first.uiState.await { it.exercises.isNotEmpty() }
        first.stepReps(supino, 1, +2)
        first.stepReps(supino, 2, +4)
        eventually { draftsInDb(sessionId).size == 2 }
        first.toggleSet(supino, 1)
        first.uiState.await { it.rows(supino)[0].done }
        eventually { draftsInDb(sessionId) == mapOf((supino to 2) to SetValues(14, "20 kg")) }

        val second = sessionVm(handle(sessionId))
        val state = second.uiState.await { it.exercises.isNotEmpty() && it.rows(supino)[0].done }

        assertEquals("a feita mostra o gravado", SetValues(12, "20 kg"), state.rows(supino)[0].values)
        assertEquals("a por fazer guarda o ajuste dela", SetValues(14, "20 kg"), state.rows(supino)[1].values)
    }

    // --- Aviso de exercício concluído ---------------------------------------------------------------

    @Test
    fun `so a ultima serie avisa, e desmarcar e marcar de novo avisa de novo, com o proximo de quem falta`() = runTest {
        val routineId = routine()
        val a = exercise(routineId, "A", sets = 2, position = 0)
        val b = exercise(routineId, "B", sets = 1, position = 1)
        val c = exercise(routineId, "C", sets = 1, position = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))
        val events = CopyOnWriteArrayList<WorkoutSessionViewModel.ExerciseDone>()
        backgroundScope.launch { vm.events.collect { events += it } }
        vm.uiState.await { it.exercises.size == 3 }

        vm.toggleSet(a, 1)
        vm.uiState.await { it.rows(a)[0].done }
        settle()
        assertEquals("série que não é a última não avisa", emptyList<Any>(), events.toList())

        vm.toggleSet(a, 2)
        eventually { events.size == 1 }
        assertEquals(WorkoutSessionViewModel.ExerciseDone("A", nextPage = 1), events[0])

        // Desmarca a 2 (a última feita), faz o B por fora, e marca a 2 de novo: avisa de novo, agora com o C.
        vm.uiState.await { it.rows(a)[1].done }
        vm.toggleSet(a, 2)
        vm.uiState.await { !it.rows(a)[1].done }
        assertTrue(workouts.markSet(sessionId, b, 1))
        vm.uiState.await { it.exercises[1].isComplete }
        vm.toggleSet(a, 2)
        eventually { events.size == 2 }
        assertEquals(WorkoutSessionViewModel.ExerciseDone("A", nextPage = 2), events[1])

        val state = vm.uiState.await { it.exercises[0].isComplete }
        assertFalse(state.allDone)
        assertEquals("abriria no C, o único com série a fazer", 2, state.startPage)
    }

    @Test
    fun `tudo feito - nenhuma serie falta, concluir vale e a pagina de abertura e a primeira`() = runTest {
        val routineId = routine()
        val a = exercise(routineId, "A", sets = 1, position = 0)
        val b = exercise(routineId, "B", sets = 2, position = 1)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))
        val opening = vm.uiState.await { it.exercises.size == 2 }
        assertFalse(opening.allDone)
        assertFalse("sem série feita não conclui", opening.canFinish)

        assertTrue(workouts.markSet(sessionId, a, 1))
        assertTrue(workouts.markSet(sessionId, b, 1))
        assertTrue(workouts.markSet(sessionId, b, 2))

        val state = vm.uiState.await { it.doneSets == 3 && it.session?.restEndsAt == null }
        assertTrue(state.allDone)
        assertTrue(state.canFinish)
        assertEquals(0, state.startPage)
        assertNull("a série que completa o treino não abre descanso", state.session!!.restEndsAt)
    }

    // --- Descanso -----------------------------------------------------------------------------------

    @Test
    fun `a hora do descanso e a da serie que o abriu, e corrigir, mais 30 s e o tempo passando nao a mudam`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 3)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))
        vm.uiState.await { it.exercises.isNotEmpty() }
        val first = clock.nowMillis()

        vm.toggleSet(supino, 1)
        var state = vm.uiState.await { it.session?.restEndsAt == first + 60_000 && it.restStartedAt != null }
        assertEquals(first, state.restStartedAt)

        clock.advanceBy(Duration.ofSeconds(10))
        vm.stepReps(supino, 1, +1)
        eventually { sets(sessionId).single().reps == 11 }
        vm.extendRest()
        state = vm.uiState.await { it.session?.restEndsAt == first + 90_000 }
        assertEquals("corrigir e +30 s não mudam o começo", first, state.restStartedAt)

        // A série seguinte abre outro descanso: o começo passa a ser a hora dela.
        clock.advanceBy(Duration.ofSeconds(50))
        val second = clock.nowMillis()
        vm.toggleSet(supino, 2)
        state = vm.uiState.await { it.session?.restEndsAt == second + 60_000 }
        assertEquals(second, vm.uiState.await { it.restStartedAt == second }.restStartedAt)

        // Desmarcada a série do descanso, não há descanso nem começo.
        vm.uiState.await { it.rows(supino)[1].done }
        vm.toggleSet(supino, 2)
        state = vm.uiState.await { it.session?.restEndsAt == null && it.doneSets == 1 }
        assertNull(state.restStartedAt)
    }

    // --- A página e o repositório dizem o mesmo -----------------------------------------------------

    @Test
    fun `o que a pagina mostra nas series por fazer e o que o repositorio grava ao marcar sem valores`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 4, position = 0)
        val barra = exercise(routineId, "Barra", sets = 2, load = null, position = 1)
        val novo = exercise(routineId, "Novo", sets = 2, load = "  5 kg ", position = 2)
        val before = db.exerciseItemDao().all()
        // Último treino: supino com 24 kg, sem peso e (só duas séries); barra com "banda"; "Novo" não entrou.
        val previous = workouts.start(routineId)!!.session.id
        assertTrue(workouts.markSet(previous, supino, 1, SetValues(8, "24 kg")))
        assertTrue(workouts.markSet(previous, supino, 2, SetValues(8, null)))
        assertTrue(workouts.markSet(previous, barra, 1, SetValues(6, "banda")))
        clock.advanceBy(Duration.ofMinutes(1))
        workouts.finish(previous)
        clock.advanceBy(Duration.ofMinutes(1))
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))
        val shown = vm.uiState.await { it.exercises.size == 3 }

        assertEquals(listOf("24 kg", "20 kg", "20 kg", "20 kg"), shown.rows(supino).map { it.values.load })
        assertEquals(listOf("banda", "banda"), shown.rows(barra).map { it.values.load })
        assertEquals(listOf("5 kg", "5 kg"), shown.rows(novo).map { it.values.load })

        for (exercise in shown.exercises) for (row in exercise.rows) {
            assertTrue(workouts.markSet(sessionId, exercise.item.id, row.number))
        }
        val recorded = sets(sessionId)
        for (exercise in shown.exercises) {
            assertEquals(
                "${exercise.item.name}: mostrado x gravado",
                exercise.rows.map { it.values },
                recorded.filter { it.exerciseId == exercise.item.id }.sortedBy { it.setNumber }.map { SetValues(it.reps, it.load) },
            )
        }
        assertEquals("a rotina não mudou", before, db.exerciseItemDao().all())
    }

    @Test
    fun `treino concluido por fora - os toques na tela aberta nao gravam nem corrigem mais nada`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))
        vm.uiState.await { it.exercises.isNotEmpty() }
        assertTrue(workouts.markSet(sessionId, supino, 1, SetValues(9, "21 kg")))
        vm.uiState.await { it.rows(supino)[0].done }
        clock.advanceBy(Duration.ofMinutes(1))
        workouts.finish(sessionId)
        vm.uiState.await { !it.isOpen }

        vm.stepReps(supino, 1, +1)
        vm.editLoad(supino, 1, "99 kg")
        vm.toggleSet(supino, 1)
        vm.toggleSet(supino, 2)
        settle()

        assertEquals(listOf(9 to "21 kg"), sets(sessionId).map { it.reps to it.load })
        assertFalse(vm.uiState.value.canFinish)
    }

    // --- N1 corrigido (ADR-0005 14.21): ajustes logo depois do Feito ---------------------------------

    @Test
    fun `Feito e, sem esperar, cinco mais um nas repeticoes e dois menos um no peso - tudo fica gravado e o rascunho sai`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        val saved = handle(sessionId)
        // UMA thread para o ViewModel, como no aparelho. Com o despachante solto a volta da gravação rodava na
        // thread do banco enquanto o teste tocava os ajustes em outra, e o teste falhava de vez em quando no CI.
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val vm = sessionVm(saved)
        pump { vm.uiState.value.exercises.isNotEmpty() }
        val now = clock.nowMillis()

        vm.toggleSet(supino, 1)
        // O Feito saiu para gravar; os ajustes chegam com a gravação em andamento.
        testScheduler.runCurrent()
        repeat(5) { vm.stepReps(supino, 1, +1) }
        repeat(2) { vm.stepLoad(supino, 1, -1) }

        pump { runBlocking { sets(sessionId) }.singleOrNull()?.let { it.reps == 15 && it.load == "18 kg" } == true }
        pump { draftsInDb(sessionId).isEmpty() }
        val set = sets(sessionId).single()
        assertEquals("a hora da série é a do Feito", now, set.doneAt)
        assertEquals(now + 60_000, db.workoutDao().sessionById(sessionId)!!.restEndsAt)
        pump { vm.uiState.value.rows(supino)[0].let { it.done && it.values == SetValues(15, "18 kg") } }
        assertEquals("a série 2 não foi tocada", SetValues(10, "20 kg"), vm.uiState.value.rows(supino)[1].values)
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

    @Test
    fun `ajuste antes do Feito e outro logo depois - vale a soma dos dois`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        val saved = handle(sessionId)
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val vm = sessionVm(saved)
        pump { vm.uiState.value.exercises.isNotEmpty() }

        vm.stepReps(supino, 1, -2)
        vm.editLoad(supino, 1, "corporal")
        vm.toggleSet(supino, 1)
        testScheduler.runCurrent()
        vm.stepReps(supino, 1, -1)
        vm.editLoad(supino, 1, "  30 kg ")
        vm.stepLoad(supino, 1, +1)

        pump { runBlocking { sets(sessionId) }.singleOrNull()?.let { it.reps == 7 && it.load == "31 kg" } == true }
        pump { draftsInDb(sessionId).isEmpty() }
    }

    @Test
    fun `desmarcada, a serie volta a ser por fazer - o ajuste seguinte e rascunho, nao correcao, e marcar grava o rascunho`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        val saved = handle(sessionId)
        val vm = sessionVm(saved)
        vm.uiState.await { it.exercises.isNotEmpty() }
        vm.toggleSet(supino, 1)
        vm.uiState.await { it.rows(supino)[0].done }
        vm.stepReps(supino, 1, +1)
        eventually { sets(sessionId).single().reps == 11 }
        vm.uiState.await { it.rows(supino)[0].values.reps == 11 }

        vm.toggleSet(supino, 1)
        vm.uiState.await { !it.rows(supino)[0].done }
        eventually { sets(sessionId).isEmpty() }
        vm.stepReps(supino, 1, +2)
        val adjusted = vm.uiState.await { it.rows(supino)[0].values.reps == 12 }
        settle()

        assertFalse(adjusted.rows(supino)[0].done)
        assertEquals("nada gravado: o ajuste ficou na tela", 0, sets(sessionId).size)
        eventually { draftsInDb(sessionId) == mapOf((supino to 1) to SetValues(12, "20 kg")) }

        vm.toggleSet(supino, 1)
        eventually { sets(sessionId).singleOrNull()?.reps == 12 }
    }

    // --- Guia ilustrado na página e na tela da rotina (T3, ADR-0005 14.16) ---------------------------

    @Test
    fun `o guia de cada exercicio sai pelo nome - igual casa, com maiusculas, espacos e sem acento casa, parecido nao - e acompanha a troca de nome`() = runTest {
        val routineId = routine()
        val exact = exercise(routineId, "Rosca direta", sets = 2, position = 0)
        exercise(routineId, "  ELEVACAO   lateral ", sets = 1, position = 1)
        val near = exercise(routineId, "Rosca direta com barra", sets = 1, position = 2)
        exercise(routineId, "Tríceps francês com halter", sets = 1, position = 3)
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))

        val state = vm.uiState.await { it.exercises.size == 4 }
        assertEquals(listOf("rosca_direta", "elevacao_lateral", null, "triceps_frances_halter"), state.exercises.map { it.guide?.key })

        // Marcar série não mexe no guia.
        vm.toggleSet(exact, 1)
        val marked = vm.uiState.await { it.rows(exact)[0].done }
        assertEquals("rosca_direta", marked.exercises[0].guide?.key)

        // Trocar o nome refaz o casamento, nos dois sentidos, com o treino aberto.
        db.exerciseItemDao().updateFields(near, name = "tríceps TESTA com halteres", sets = 1, reps = 10, load = "20 kg", restSeconds = 60, guide = "", catalogKey = null)
        val renamed = vm.uiState.await { it.exercises[2].guide != null }
        assertEquals("triceps_testa_halteres", renamed.exercises[2].guide?.key)
        db.exerciseItemDao().updateFields(exact, name = "Minha rosca", sets = 2, reps = 10, load = "20 kg", restSeconds = 60, guide = "", catalogKey = null)
        val lost = vm.uiState.await { it.exercises[0].guide == null }
        assertTrue("a série feita continua feita", lost.rows(exact)[0].done)
    }

    @Test
    fun `tela da rotina - o mapa de guias tem so os exercicios com entrada, pela mesma regra do modo treino`() {
        fun item(id: Long, name: String) =
            ExerciseItem(id = id, routineId = 1, name = name, sets = 3, reps = 10, load = null, restSeconds = 60, position = id.toInt(), createdAt = 0)
        val items = listOf(item(1, "Cadeira extensora"), item(2, "cadeira  EXTENSORA"), item(3, "Cadeira"), item(4, ""), item(5, "Rosca martelo"))

        val state = WorkoutRoutineViewModel.UiState(exercises = items)

        assertEquals(
            mapOf(1L to "cadeira_extensora", 2L to "cadeira_extensora", 5L to "rosca_martelo"),
            state.guides.mapValues { it.value.key },
        )
        assertEquals(emptyMap<Long, Any>(), WorkoutRoutineViewModel.UiState().guides)
    }

    // --- Editar pesos e ajuste gravado (ADR-0005 14.34 a 14.36) ---------------------------------------

    @Test
    fun `Editar pesos - 22,5 kg em todas as series, uma feita e as outras por fazer - a feita e corrigida, as outras viram ajuste gravado, e o mais anda de 1 em 1`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 3)
        val before = db.exerciseItemDao().all()
        val sessionId = workouts.start(routineId)!!.session.id
        val vm = sessionVm(handle(sessionId))
        vm.uiState.await { it.exercises.isNotEmpty() }
        vm.toggleSet(supino, 1)
        vm.uiState.await { it.rows(supino)[0].done }

        // O que o "Salvar" do diálogo faz: um editar por série que mudou.
        (1..3).forEach { vm.editLoad(supino, it, "22,5 kg") }

        eventually { sets(sessionId).single().load == "22,5 kg" }
        eventually { draftsInDb(sessionId) == mapOf((supino to 2) to SetValues(10, "22,5 kg"), (supino to 3) to SetValues(10, "22,5 kg")) }
        val state = vm.uiState.await { s -> s.rows(supino).all { it.values.load == "22,5 kg" } }
        assertEquals(listOf(true, false, false), state.rows(supino).map { it.done })

        // Numérico: o mais anda de 1 em 1 guardando a vírgula; marcar grava o ajustado e apaga o ajuste da série.
        vm.stepLoad(supino, 2, +1)
        vm.uiState.await { it.rows(supino)[1].values.load == "23,5 kg" }
        vm.toggleSet(supino, 2)
        eventually { sets(sessionId).size == 2 }
        assertEquals(listOf<String?>("22,5 kg", "23,5 kg"), sets(sessionId).sortedBy { it.setNumber }.map { it.load })
        eventually { draftsInDb(sessionId) == mapOf((supino to 3) to SetValues(10, "22,5 kg")) }
        assertEquals("a rotina não mudou", before, db.exerciseItemDao().all())
    }

    @Test
    fun `sair da tela e Continuar - a tela nova abre com os ajustes gravados, e descartar ou treino novo nao deixam ajuste`() = runTest {
        val routineId = routine()
        val supino = exercise(routineId, "Supino", sets = 2)
        val sessionId = workouts.start(routineId)!!.session.id
        val first = sessionVm(handle(sessionId))
        first.uiState.await { it.exercises.isNotEmpty() }
        first.editLoad(supino, 1, "corporal")
        first.stepReps(supino, 2, -4)
        eventually { draftsInDb(sessionId) == mapOf((supino to 1) to SetValues(10, "corporal"), (supino to 2) to SetValues(6, "20 kg")) }

        val second = sessionVm(handle(sessionId))
        val reopened = second.uiState.await { it.exercises.isNotEmpty() }
        assertEquals(listOf(SetValues(10, "corporal"), SetValues(6, "20 kg")), reopened.rows(supino).map { it.values })

        second.discard()
        eventually { db.workoutDao().sessionById(sessionId) == null }
        assertEquals(noDrafts, draftsInDb(sessionId))
        val next = workouts.start(routineId)!!.session.id
        val third = sessionVm(handle(next))
        val fresh = third.uiState.await { it.exercises.isNotEmpty() }
        assertEquals("treino novo parte da rotina", listOf(SetValues(10, "20 kg"), SetValues(10, "20 kg")), fresh.rows(supino).map { it.values })
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val SETTLE_MS = 300L
        const val PUMP_ROUNDS = 1_500
    }
}
