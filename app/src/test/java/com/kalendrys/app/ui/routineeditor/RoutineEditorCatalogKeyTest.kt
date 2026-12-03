package com.kalendrys.app.ui.routineeditor

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.entity.Routine
import com.kalendrys.app.data.repository.ExerciseRepository
import com.kalendrys.app.data.repository.RoutineRepository
import com.kalendrys.app.data.repository.SavedExerciseRepository
import com.kalendrys.app.data.repository.SystemAppClock
import com.kalendrys.app.domain.ExerciseFields
import com.kalendrys.app.domain.RoutineKind
import com.kalendrys.app.domain.guide.GuideMatch
import com.kalendrys.app.testutil.FakeRoutineAlarms
import com.kalendrys.app.testutil.TEST_CREATED_AT
import com.kalendrys.app.testutil.ViewModelTestDatabase
import com.kalendrys.app.testutil.testRoutineRepository
import com.kalendrys.app.testutil.testUndoOffers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A chave do catálogo do guia ilustrado nos caminhos de cópia do exercício (v1.13.0, ADR-0005 14.15, B4): ela
 * acompanha o "Como fazer" ao duplicar a rotina, salvar para reutilizar, aplicar um salvo e no exercício de
 * uma rotina ainda não gravada; renomear não a apaga; editar outro campo de um exercício com chave
 * desconhecida não a apaga (o diálogo devolve a que o exercício tinha); vazia vira nula ao gravar (14.20).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class RoutineEditorCatalogKeyTest {

    private lateinit var testDb: ViewModelTestDatabase
    private lateinit var db: AppDatabase
    private lateinit var routines: RoutineRepository
    private lateinit var exercises: ExerciseRepository
    private lateinit var saved: SavedExerciseRepository
    private val viewModels = mutableListOf<RoutineEditorViewModel>()

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        testDb = ViewModelTestDatabase(context)
        db = testDb.db
        routines = testRoutineRepository(db, FakeRoutineAlarms(context))
        exercises = ExerciseRepository(db.exerciseItemDao(), clock = SystemAppClock)
        saved = SavedExerciseRepository(db.savedExerciseDao(), clock = SystemAppClock)
    }

    @After
    fun tearDown() {
        runBlocking { viewModels.forEach { withTimeoutOrNull(TIMEOUT_MS) { it.awaitPendingWrites() } } }
        testDb.close()
        Dispatchers.resetMain()
    }

    private fun TestScope.viewModel(routineId: Long = NEW_ROUTINE_ID): RoutineEditorViewModel {
        val vm = testDb.track(
            RoutineEditorViewModel(
                SavedStateHandle(mapOf(ROUTINE_ID_ARG to routineId)),
                routines,
                exercises,
                saved,
                testUndoOffers(testDb, routines),
                testDb.appScope(),
                clock = SystemAppClock,
            ),
        )
        backgroundScope.launch { vm.uiState.collect {} }
        viewModels += vm
        return vm
    }

    private suspend fun eventually(condition: suspend () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(TIMEOUT_MS) { while (!condition()) delay(10) }
    }

    private suspend fun RoutineEditorViewModel.awaitLoaded() = eventually { uiState.value.fields != null }

    private suspend fun RoutineEditorViewModel.awaitUi(
        predicate: (RoutineEditorViewModel.UiState) -> Boolean,
    ): RoutineEditorViewModel.UiState = withContext(Dispatchers.Default) { withTimeout(TIMEOUT_MS) { uiState.first(predicate) } }

    private suspend fun RoutineEditorViewModel.awaitClosed() =
        withContext(Dispatchers.Default) { withTimeout(TIMEOUT_MS) { events.first() } }

    private suspend fun exerciseRoutine(title: String = "Pernas") =
        routines.add(Routine(title = title, startMinute = 600, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT))

    @Test
    fun `duplicar copia a chave de cada exercicio - escolhida, sem ilustracao, desconhecida e nula`() = runTest {
        val routine = exerciseRoutine()
        exercises.add(routine.id, "Minha extensora", 3, 12, null, 60, catalogKey = "cadeira_extensora")
        exercises.add(routine.id, "Supino reto com halteres", 3, 10, null, 60, catalogKey = GuideMatch.NO_ILLUSTRATION)
        exercises.add(routine.id, "Agachamento sumo", 3, 10, null, 60, catalogKey = "agachamento_sumo")
        exercises.add(routine.id, "Prancha", 3, 1, null, 30)
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.duplicate("Cópia")
        vm.awaitClosed()

        val copy = db.routineDao().all().single { it.id != routine.id }
        assertEquals(
            listOf("cadeira_extensora", GuideMatch.NO_ILLUSTRATION, "agachamento_sumo", null),
            db.exerciseItemDao().byRoutine(copy.id).map { it.catalogKey },
        )
    }

    @Test
    fun `Salvar para reutilizar leva a chave, ao adicionar e ao editar`() = runTest {
        val routine = exerciseRoutine()
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.addExerciseItem("Extensora", 3, 12, null, 60, saveForReuse = true, catalogKey = "cadeira_extensora")
        vm.awaitPendingWrites()
        val item = vm.awaitUi { it.exerciseItems.size == 1 }.exerciseItems.single()
        vm.updateExerciseItem(item, "Extensora 2", 3, 12, null, 60, guide = "", saveForReuse = true, catalogKey = GuideMatch.NO_ILLUSTRATION)
        vm.awaitPendingWrites()

        assertEquals(
            setOf("cadeira_extensora", GuideMatch.NO_ILLUSTRATION),
            db.savedExerciseDao().all().map { it.catalogKey }.toSet(),
        )
        assertEquals(GuideMatch.NO_ILLUSTRATION, db.exerciseItemDao().byRoutine(routine.id).single().catalogKey)
    }

    @Test
    fun `aplicar um salvo copia a chave, na rotina gravada e na rotina ainda nao gravada`() = runTest {
        saved.save(ExerciseFields("Extensora do clube", sets = 3, reps = 12, catalogKey = "cadeira_extensora"))
        val routine = exerciseRoutine()
        val editor = viewModel(routine.id)
        editor.awaitLoaded()
        editor.applySavedExercise(editor.awaitUi { it.savedExercises.isNotEmpty() }.savedExercises.single())
        editor.awaitPendingWrites()
        assertEquals("cadeira_extensora", db.exerciseItemDao().byRoutine(routine.id).single().catalogKey)

        val creator = viewModel()
        creator.awaitLoaded()
        creator.updateKind(RoutineKind.EXERCISE)
        creator.updateTitle("Pernas 2")
        creator.applySavedExercise(creator.awaitUi { it.savedExercises.isNotEmpty() }.savedExercises.single())
        creator.awaitUi { it.exerciseItems.size == 1 }
        creator.create()
        creator.awaitClosed()
        val created = db.routineDao().all().single { it.title == "Pernas 2" }
        assertEquals("cadeira_extensora", db.exerciseItemDao().byRoutine(created.id).single().catalogKey)
    }

    @Test
    fun `rotina ainda nao gravada - adicionar e editar com chave, e Criar grava a chave`() = runTest {
        val vm = viewModel()
        vm.awaitLoaded()
        vm.updateKind(RoutineKind.EXERCISE)
        vm.updateTitle("Braços")
        vm.addExerciseItem("Rosca", 3, 10, null, 60, catalogKey = "rosca_direta")
        val draft = vm.awaitUi { it.exerciseItems.size == 1 }.exerciseItems.single()
        assertEquals("rosca_direta", draft.catalogKey)
        vm.updateExerciseItem(draft, "Rosca do clube", 3, 10, null, 60, guide = "", catalogKey = "rosca_martelo")
        vm.awaitUi { it.exerciseItems.singleOrNull()?.catalogKey == "rosca_martelo" }
        vm.create()
        vm.awaitClosed()

        val stored = db.exerciseItemDao().all().single()
        assertEquals("Rosca do clube", stored.name)
        assertEquals("rosca_martelo", stored.catalogKey)
    }

    @Test
    fun `renomear nao apaga a chave escolhida - o guia continua depois de trocar o nome`() = runTest {
        val routine = exerciseRoutine()
        exercises.add(routine.id, "Cadeira extensora", 3, 12, null, 60, catalogKey = "cadeira_extensora")
        val vm = viewModel(routine.id)
        vm.awaitLoaded()
        val item = vm.awaitUi { it.exerciseItems.size == 1 }.exerciseItems.single()

        // O diálogo abre com ExerciseFields.of(item) e, sem abrir a lista, devolve a chave que tinha.
        val shown = ExerciseFields.of(item)
        vm.updateExerciseItem(item, "Extensora do clube", shown.sets, shown.reps, shown.load, shown.restSeconds, guide = shown.guide, catalogKey = shown.catalogKey)
        vm.awaitPendingWrites()

        val stored = db.exerciseItemDao().byRoutine(routine.id).single()
        assertEquals("Extensora do clube", stored.name)
        assertEquals("cadeira_extensora", stored.catalogKey)
        assertEquals("cadeira_extensora", GuideMatch.resolve(stored.name, stored.catalogKey)?.key)
    }

    @Test
    fun `editar outro campo de um exercicio com chave desconhecida nao apaga a chave (aceite 5)`() = runTest {
        val routine = exerciseRoutine()
        exercises.add(routine.id, "Agachamento sumo", 3, 10, null, 60, catalogKey = "agachamento_sumo")
        saved.save(ExerciseFields("Sumo salvo", sets = 3, reps = 10, catalogKey = "agachamento_sumo"))
        val vm = viewModel(routine.id)
        vm.awaitLoaded()
        val item = vm.awaitUi { it.exerciseItems.size == 1 }.exerciseItems.single()
        val savedOne = vm.awaitUi { it.savedExercises.isNotEmpty() }.savedExercises.single()

        val shown = ExerciseFields.of(item)
        vm.updateExerciseItem(item, shown.name, 5, shown.reps, "40kg", shown.restSeconds, guide = shown.guide, catalogKey = shown.catalogKey)
        val shownSaved = ExerciseFields.of(savedOne)
        vm.updateSavedExercise(savedOne, shownSaved.name, 4, 8, null, null, guide = "", catalogKey = shownSaved.catalogKey)
        vm.awaitPendingWrites()

        val stored = db.exerciseItemDao().byRoutine(routine.id).single()
        assertEquals(5, stored.sets)
        assertEquals("agachamento_sumo", stored.catalogKey)
        assertEquals("agachamento_sumo", db.savedExerciseDao().all().single().catalogKey)
    }

    @Test
    fun `chave vazia ou em branco vira nula ao gravar (14_20), no exercicio e no salvo`() = runTest {
        val routine = exerciseRoutine()
        exercises.add(routine.id, "A", 3, 10, null, 60, catalogKey = "")
        exercises.add(routine.id, "B", 3, 10, null, 60, catalogKey = "   ")
        saved.save(ExerciseFields("C", sets = 3, reps = 10, catalogKey = ""))
        assertEquals(listOf(null, null), db.exerciseItemDao().byRoutine(routine.id).map { it.catalogKey })
        assertNull(db.savedExerciseDao().all().single().catalogKey)
        assertNull(ExerciseFields("D", 1, 1, catalogKey = " ").normalized().catalogKey)
        assertEquals("rosca_direta", ExerciseFields("D", 1, 1, catalogKey = " rosca_direta ").normalized().catalogKey)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
