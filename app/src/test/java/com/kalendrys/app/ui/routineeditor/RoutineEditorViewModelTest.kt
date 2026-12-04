package com.kalendrys.app.ui.routineeditor

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.UndoOffers
import com.kalendrys.app.UndoTarget
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.dao.SavedExerciseDao
import com.kalendrys.app.data.local.entity.Routine
import com.kalendrys.app.data.local.entity.SavedExercise
import com.kalendrys.app.data.repository.ExerciseRepository
import com.kalendrys.app.data.repository.RoutineRepository
import com.kalendrys.app.data.repository.SavedExerciseRepository
import com.kalendrys.app.data.repository.ShoppingRepository
import com.kalendrys.app.data.repository.SystemAppClock
import com.kalendrys.app.domain.ExerciseFields
import com.kalendrys.app.domain.RoutineChange
import com.kalendrys.app.domain.RoutineColor
import com.kalendrys.app.domain.RoutineDays
import com.kalendrys.app.domain.RoutineIcon
import com.kalendrys.app.domain.RoutineKind
import com.kalendrys.app.reminder.RoutineAlarms
import com.kalendrys.app.testutil.FakeRoutineAlarms
import com.kalendrys.app.testutil.FakeRoutineNotifications
import com.kalendrys.app.testutil.InMemoryRoutineCatchUpMark
import com.kalendrys.app.testutil.TEST_CREATED_AT
import com.kalendrys.app.testutil.ViewModelTestDatabase
import com.kalendrys.app.testutil.testRoutineRepository
import com.kalendrys.app.testutil.testUndoOffers
import java.time.DayOfWeek
import java.time.LocalTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Editor de rotina com salvar na hora (v1.9.0, ADR-0002 15.3 e 15.5). Criação: nada é gravado nem
 * agendado antes do "Criar rotina", que grava a rotina e a lista nova juntas e fecha. Edição: cada
 * campo vira uma mudança sobre a linha mais recente; pausar por fora não é desfeito; título vazio não
 * grava; sair grava o texto pendente; Reverter só mexe no que foi mexido na sessão.
 *
 * As gravações da edição rodam no escopo "do app" do teste, em outra thread: [eventually] espera o
 * banco chegar ao estado, com prazo.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class RoutineEditorViewModelTest {

    private lateinit var testDb: ViewModelTestDatabase
    private lateinit var db: AppDatabase
    private lateinit var alarms: FakeRoutineAlarms
    private lateinit var routines: RoutineRepository
    private lateinit var shopping: ShoppingRepository
    private lateinit var exercises: ExerciseRepository
    private lateinit var saved: SavedExerciseRepository
    private lateinit var undoOffers: UndoOffers
    private val viewModels = mutableListOf<RoutineEditorViewModel>()

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        testDb = ViewModelTestDatabase(context)
        db = testDb.db
        alarms = FakeRoutineAlarms(context)
        routines = testRoutineRepository(db, alarms)
        shopping = ShoppingRepository(db, clock = SystemAppClock)
        exercises = ExerciseRepository(db.exerciseItemDao(), clock = SystemAppClock)
        saved = SavedExerciseRepository(db.savedExerciseDao(), clock = SystemAppClock)
        undoOffers = testUndoOffers(testDb, routines)
    }

    @After
    fun tearDown() {
        // N7 da revisão da E3: a fila roda no escopo do app e o edit é NonCancellable. Espera as
        // gravações terminarem ANTES de fechar, em vez de cancelar o escopo por cima delas.
        runBlocking { viewModels.forEach { withTimeoutOrNull(TIMEOUT_MS) { it.awaitPendingWrites() } } }
        testDb.close()
        Dispatchers.resetMain()
    }

    private fun TestScope.viewModel(
        routineId: Long = NEW_ROUTINE_ID,
        repository: RoutineRepository = routines,
        savedRepository: SavedExerciseRepository = saved,
    ): RoutineEditorViewModel {
        val vm = testDb.track(
            RoutineEditorViewModel(
                SavedStateHandle(mapOf(ROUTINE_ID_ARG to routineId)),
                repository,
                exercises,
                savedRepository,
                undoOffers,
                testDb.appScope(),
                clock = SystemAppClock,
            ),
        )
        // O estado é WhileSubscribed: mantém alguém assinando, como a tela.
        backgroundScope.launch { vm.uiState.collect {} }
        viewModels += vm
        return vm
    }

    /** Espera (no relógio de verdade, fora do tempo virtual) até [condition] valer. */
    private suspend fun eventually(condition: suspend () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(TIMEOUT_MS) { while (!condition()) delay(10) }
    }

    private suspend fun row(id: Long) = db.routineDao().byId(id)!!

    private suspend fun RoutineEditorViewModel.awaitLoaded() = eventually { uiState.value.fields != null }

    /**
     * Espera o estado da tela chegar a [predicate] e o devolve. O uiState é uma combinação de fluxos (alguns
     * do Room, em outra thread): ler o .value logo depois de uma ação pode ver o anterior.
     */
    private suspend fun RoutineEditorViewModel.awaitUi(
        predicate: (RoutineEditorViewModel.UiState) -> Boolean,
    ): RoutineEditorViewModel.UiState = withContext(Dispatchers.Default) { withTimeout(TIMEOUT_MS) { uiState.first(predicate) } }

    private suspend fun RoutineEditorViewModel.awaitClosed() =
        withContext(Dispatchers.Default) { withTimeout(TIMEOUT_MS) { events.first() } }

    private suspend fun saved(days: Int = RoutineDays.ALL) =
        routines.add(Routine(title = "Treino", startMinute = 600, durationMinutes = 30, daysOfWeek = days, createdAt = TEST_CREATED_AT))

    // --- Criação ------------------------------------------------------------------------------------

    @Test
    fun `criacao - nada gravado nem agendado antes do Criar rotina`() = runTest {
        val vm = viewModel()
        vm.awaitLoaded()
        alarms.reset()

        vm.updateTitle("Corrida")
        vm.updateStart(LocalTime.of(7, 0))
        vm.toggleDay(DayOfWeek.SUNDAY)
        vm.updateColor(RoutineColor.entries.last())

        assertTrue(db.routineDao().all().isEmpty())
        assertTrue(alarms.calls.isEmpty())
        assertTrue(vm.awaitUi { it.hasDraftChanges }.hasDraftChanges)
    }

    @Test
    fun `criacao - Criar rotina grava a rotina, sem lista, agenda e fecha`() = runTest {
        val vm = viewModel()
        vm.awaitLoaded()
        vm.updateTitle("Feira")

        vm.create()
        vm.awaitClosed()

        val routine = db.routineDao().all().single()
        assertEquals("Feira", routine.title)
        // Rotina não tem lista desde a v1.10.0 (ADR-0002 16.10.1).
        assertNull(routine.shoppingListId)
        assertTrue(db.shoppingListDao().all().isEmpty())
        assertTrue(alarms.calls.isNotEmpty())
    }

    @Test
    fun `criacao - sem titulo nao cria`() = runTest {
        val vm = viewModel()
        vm.awaitLoaded()

        assertFalse(vm.uiState.value.canCreate)
        vm.create()

        assertTrue(db.routineDao().all().isEmpty())
    }

    @Test
    fun `criacao - o ultimo dia nao desmarca`() = runTest {
        val vm = viewModel()
        vm.awaitLoaded()
        vm.setDays(0b1) // só segunda
        vm.awaitUi { it.fields?.daysOfWeek == 0b1 }

        vm.toggleDay(DayOfWeek.MONDAY)
        vm.updateColor(RoutineColor.entries.last()) // marcador: o estado depois do toque

        assertEquals(0b1, vm.awaitUi { it.fields?.color == RoutineColor.entries.last() }.fields!!.daysOfWeek)
    }

    @Test
    fun `criacao - fim antes do inicio e inalcancavel e inicio depois do fim limpa o fim`() = runTest {
        val vm = viewModel()
        vm.awaitLoaded()
        vm.updateStartDate(100)

        vm.updateEndDate(50)
        assertNull(vm.uiState.value.fields!!.endEpochDay)

        vm.updateEndDate(150)
        vm.updateStartDate(200)
        val after = vm.awaitUi { it.fields?.startEpochDay == 200L }.fields!!
        assertNull(after.endEpochDay)
    }

    @Test
    fun `criacao - descartar fecha sem gravar`() = runTest {
        val vm = viewModel()
        vm.awaitLoaded()
        vm.updateTitle("Rascunho")

        vm.discardDraft()
        vm.awaitClosed()

        assertTrue(db.routineDao().all().isEmpty())
    }

    // --- Edição -------------------------------------------------------------------------------------

    @Test
    fun `edicao - campos discretos gravam na hora`() = runTest {
        val routine = saved()
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.updateColor(RoutineColor.entries.last())
        vm.updateIcon(RoutineIcon.entries.last())
        vm.updateStart(LocalTime.of(18, 15))
        vm.updateDuration(45)
        vm.updateRemind(false)
        vm.updateWeekInterval(3)

        eventually {
            val r = row(routine.id)
            r.color == RoutineColor.entries.last().name && r.icon == RoutineIcon.entries.last().name &&
                r.startMinute == 18 * 60 + 15 && r.durationMinutes == 45 && !r.remind && r.weekInterval == 3
        }
        assertFalse(vm.uiState.value.hasDraftChanges)
    }

    @Test
    fun `edicao - dois toques seguidos nos dias nao se anulam`() = runTest {
        val routine = saved(days = 0b1) // segunda
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.toggleDay(DayOfWeek.TUESDAY)
        vm.toggleDay(DayOfWeek.WEDNESDAY)

        eventually { row(routine.id).daysOfWeek == 0b111 }
    }

    @Test
    fun `edicao - o ultimo dia nao desmarca`() = runTest {
        val routine = saved(days = 0b1)
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.toggleDay(DayOfWeek.MONDAY)
        vm.updateColor(RoutineColor.entries.last()) // marcador: a fila passou do toque

        eventually { row(routine.id).color == RoutineColor.entries.last().name }
        assertEquals(0b1, row(routine.id).daysOfWeek)
    }

    @Test
    fun `edicao - pausar por fora com o editor aberto nao e desfeito pela edicao nem pelo Reverter`() = runTest {
        val routine = saved()
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        routines.pause(routine, now = 5_000L)
        vm.updateColor(RoutineColor.entries.last())
        eventually { row(routine.id).color == RoutineColor.entries.last().name }
        assertEquals(5_000L, row(routine.id).pausedAt)

        vm.revert()
        eventually { row(routine.id).color == routine.color }
        assertEquals(5_000L, row(routine.id).pausedAt)
    }

    @Test
    fun `edicao - titulo vazio nao grava e mostra o erro`() = runTest {
        val routine = saved()
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.updateTitle("")
        vm.flushPending()
        vm.updateColor(RoutineColor.entries.last()) // marcador da fila
        eventually { row(routine.id).color == RoutineColor.entries.last().name }

        assertEquals("Treino", row(routine.id).title)
        assertTrue(vm.awaitUi { it.titleError }.titleError)
    }

    @Test
    fun `edicao - sair no meio da digitacao grava o texto`() = runTest {
        val routine = saved()
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.updateTitle("Corrida")
        vm.updateNotes("leve")
        // Fechar a tela: o onCleared (finish) grava o pendente e fecha a fila.
        vm.finish()

        eventually { row(routine.id).title == "Corrida" && row(routine.id).notes == "leve" }
    }

    @Test
    fun `edicao - o texto do banco nao sobrescreve a digitacao pendente`() = runTest {
        val routine = saved()
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.updateNotes("digitando")
        routines.edit(routine.id, RoutineChange.Notes("de fora"))

        // O banco reemitiu "de fora", mas o campo segue com a digitação pendente...
        assertEquals("digitando", vm.notesInput)
        // ...e, gravada, ela vence (é a última mudança da pessoa).
        vm.flushPending()
        eventually { row(routine.id).notes == "digitando" }
        assertEquals("digitando", vm.notesInput)
    }

    @Test
    fun `edicao - Reverter volta so os campos mexidos na sessao`() = runTest {
        val routine = saved()
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.updateColor(RoutineColor.entries.last())
        vm.updateTitle("Corrida")
        vm.flushPending()
        eventually { row(routine.id).title == "Corrida" }
        // Mudança de FORA num campo que o editor não mexeu.
        routines.edit(routine.id, RoutineChange.Start(900))
        assertTrue(vm.awaitUi { it.canRevert }.canRevert)

        vm.revert()

        eventually { row(routine.id).color == routine.color && row(routine.id).title == "Treino" }
        assertEquals(900, row(routine.id).startMinute)
        assertFalse(vm.awaitUi { !it.canRevert }.canRevert)
        // O campo chega ao valor revertido; uma emissão atrasada do valor anterior pode passar antes
        // (o banco reemite em ordem, então o último é o revertido).
        eventually { vm.uiState.value.fields?.title == "Treino" }
    }

    @Test
    fun `edicao - excluir grava o pendente, arquiva, oferece Desfazer e fecha`() = runTest {
        val routine = saved()
        val vm = viewModel(routine.id)
        vm.awaitLoaded()
        eventually { vm.uiState.value.routine != null }

        vm.updateTitle("Treino novo")
        vm.delete()
        vm.awaitClosed()

        eventually { row(routine.id).archivedAt != null && row(routine.id).title == "Treino novo" }
        // A oferta sai logo depois de arquivar, no escopo do app: espera por ela também.
        eventually { undoOffers.pending.value != null }
        assertEquals(UndoTarget.DeletedRoutine(routine.id), undoOffers.pending.value?.target)
    }

    @Test
    fun `edicao - duplicar copia a linha gravada, sem lista nem pausa, e fecha`() = runTest {
        // Vínculo de lista de antes da v1.10.0 (a coluna fica no banco): a cópia não o leva.
        val listId = shopping.createList("Mercado")
        val routine = routines.add(Routine(title = "Treino", startMinute = 600, shoppingListId = listId, createdAt = TEST_CREATED_AT))
        routines.pause(routine, now = 1L)
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.updateColor(RoutineColor.entries.last())
        vm.duplicate("Treino (cópia)")
        vm.awaitClosed()

        val copy = db.routineDao().all().single { it.id != routine.id }
        assertEquals("Treino (cópia)", copy.title)
        assertEquals(RoutineColor.entries.last().name, copy.color)
        assertNull(copy.shoppingListId)
        assertNull(copy.pausedAt)
    }

    @Test
    fun `edicao - pausar e retomar pelo menu`() = runTest {
        val routine = saved()
        val vm = viewModel(routine.id)
        vm.awaitLoaded()
        eventually { vm.uiState.value.routine != null }

        vm.togglePause()
        eventually { row(routine.id).pausedAt != null && vm.uiState.value.routine?.pausedAt != null }
        vm.togglePause()
        eventually { row(routine.id).pausedAt == null }
    }

    @Test
    fun `edicao - dois toques rapidos em pausar pausam e retomam`() = runTest {
        // N2 da revisão da E3: decide pela linha lida na hora, não pelo estado da tela.
        val routine = saved()
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.togglePause()
        vm.togglePause()
        vm.awaitPendingWrites()

        assertNull(row(routine.id).pausedAt)
    }

    // --- NB-E3-B do Lince ---------------------------------------------------------------------------

    /** Repositório de rotinas cujo agendamento roda [onSchedule] (falhar ou segurar a criação). */
    private fun repositoryScheduling(onSchedule: () -> Unit): RoutineRepository {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val alarms = object : RoutineAlarms(context) {
            override fun schedule(remindAtMillis: Long?, refreshAtMillis: Long?) = onSchedule()
        }
        return RoutineRepository(
            db.routineDao(),
            db.routineCompletionDao(),
            db.routineOverrideDao(),
            alarms,
            FakeRoutineNotifications(context),
            InMemoryRoutineCatchUpMark(),
            clock = SystemAppClock,
        )
    }

    @Test
    fun `criacao - se Criar rotina falha o botao volta a valer`() = runTest {
        val attempts = java.util.concurrent.atomic.AtomicInteger()
        val vm = viewModel(repository = repositoryScheduling { attempts.incrementAndGet(); error("agendamento falhou") })
        vm.awaitLoaded()
        vm.updateTitle("Corrida")
        // O título já aplicado antes do Criar (sem ele, o Criar não vale e o teste não diria nada).
        vm.awaitUi { it.canCreate }

        vm.create()

        // Espera a TENTATIVA acontecer e só então o estado de depois dela: "!creating" sozinho casava com o estado
        // de antes do Criar, ou com um intermediário sem o título (instável no CI, rodada do Lince).
        eventually { attempts.get() == 1 }
        val after = vm.awaitUi { !it.creating && it.canCreate }
        assertTrue(after.canCreate)
    }

    @Test
    fun `criacao - durante o criar nao ha descarte nem segundo criar, e o estado sobrevive a tela`() = runTest {
        // O ViewModel sobrevive a girar a tela: o "criando" vem dele, então a tela recriada o vê.
        val release = CountDownLatch(1)
        val vm = viewModel(repository = repositoryScheduling { release.await(TIMEOUT_MS, TimeUnit.MILLISECONDS) })
        vm.awaitLoaded()
        vm.updateTitle("Corrida")

        vm.create()
        eventually { vm.uiState.value.creating }
        vm.create() // segundo toque
        assertTrue(vm.uiState.value.creating)
        assertTrue("a tela recriada desliga o descarte enquanto cria", vm.uiState.value.hasDraftChanges && vm.uiState.value.creating)

        release.countDown()
        vm.awaitClosed()
        assertEquals(1, db.routineDao().all().size)
    }

    @Test
    fun `edicao - duplicar com o titulo ainda na espera grava o titulo antes de copiar`() = runTest {
        val routine = saved()
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.updateTitle("Treino novo") // sem flush manual: ainda nos 500 ms
        vm.duplicate("Treino novo (cópia)")
        vm.awaitClosed()

        assertEquals("Treino novo", row(routine.id).title)
        assertEquals(listOf("Treino novo (cópia)"), db.routineDao().all().filter { it.id != routine.id }.map { it.title })
    }

    @Test
    fun `edicao - toque duplo em excluir nao repete`() = runTest {
        val routine = saved()
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.delete()
        vm.delete()
        vm.awaitClosed()
        vm.awaitPendingWrites()

        assertEquals(1, db.routineDao().all().size)
        // O arquivamento sai pela oferta do app, no escopo dela: espera por ele.
        eventually { row(routine.id).archivedAt != null }
    }

    @Test
    fun `edicao - exercicios na ordem do toque e Reverter devolve a lista da abertura`() = runTest {
        val routine = routines.add(Routine(title = "Força", startMinute = 600, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT))
        exercises.add(routine.id, "A", sets = 1, reps = 1, load = null, restSeconds = null)
        val vm = viewModel(routine.id)
        vm.awaitLoaded()
        eventually { vm.uiState.value.exerciseBaseline?.size == 1 }

        vm.addExerciseItem("B", 1, 1, null, null)
        vm.addExerciseItem("C", 1, 1, null, null)
        vm.addExerciseItem("X", 1, 1, null, null)
        vm.awaitPendingWrites()
        val staleX = db.exerciseItemDao().byRoutine(routine.id).single { it.name == "X" }
        vm.moveExerciseItem(staleX, up = true)
        vm.moveExerciseItem(staleX, up = true)
        vm.awaitPendingWrites()

        val items = db.exerciseItemDao().byRoutine(routine.id)
        assertEquals(listOf("A", "X", "B", "C"), items.map { it.name })
        assertEquals(4, items.map { it.position }.distinct().size)

        eventually { vm.uiState.value.exerciseItemsChanged }
        vm.revert()
        vm.awaitPendingWrites()

        assertEquals(listOf("A"), db.exerciseItemDao().byRoutine(routine.id).map { it.name })
    }

    // --- E3-A da Coruja: rajada de teclas no título ----------------------------------------------

    private val frase = "Mercado do bairro com a lista completa da semana"

    @Test
    fun `edicao - rajada no titulo sem esperar o banco - o campo tem cada tecla em ordem e grava o texto inteiro`() = runTest {
        val routine = saved()
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.updateTitle("")
        frase.forEachIndexed { i, _ ->
            val digitado = frase.substring(0, i + 1)
            vm.updateTitle(digitado)
            // Síncrono: o campo lê o estado de composição, não o uiState.
            assertEquals("tecla ${i + 1}", digitado, vm.titleInput)
        }

        vm.flushPending()
        vm.awaitPendingWrites()
        eventually { row(routine.id).title == frase }
        assertEquals(frase, vm.titleInput)
    }

    @Test
    fun `edicao - rajada nas observacoes - o campo tem cada tecla em ordem`() = runTest {
        val routine = saved()
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        frase.forEachIndexed { i, _ ->
            vm.updateNotes(frase.substring(0, i + 1))
            assertEquals(frase.substring(0, i + 1), vm.notesInput)
        }
        vm.flushPending()
        vm.awaitPendingWrites()
        eventually { row(routine.id).notes == frase }
    }

    @Test
    fun `criacao - rajada no titulo - o campo tem cada tecla em ordem e o Criar grava o texto inteiro`() = runTest {
        val vm = viewModel()
        vm.awaitLoaded()

        frase.forEachIndexed { i, _ ->
            vm.updateTitle(frase.substring(0, i + 1))
            assertEquals(frase.substring(0, i + 1), vm.titleInput)
        }
        vm.create()
        vm.awaitClosed()

        assertEquals(listOf(frase), db.routineDao().all().map { it.title })
    }

    @Test
    fun `criacao - modelo troca tambem o texto do campo`() = runTest {
        val vm = viewModel()
        vm.awaitLoaded()
        vm.updateTitle("rascunho")

        vm.applyDraft(RoutineDraft(title = "Treino", notes = "aquecer", startMinute = 1080))

        assertEquals("Treino", vm.titleInput)
        assertEquals("aquecer", vm.notesInput)
    }

    // --- Tipo (v1.10.0, T2, C2; ADR-0002 16.10.5) -------------------------------------------------

    @Test
    fun `edicao - tipo grava na hora, sem reagendar, e mostra ou esconde os exercicios`() = runTest {
        val routine = saved()
        exercises.add(routine.id, "Flexão", sets = 3, reps = 15, load = null, restSeconds = null)
        val vm = viewModel(routine.id)
        vm.awaitLoaded()
        assertTrue("tipo Nenhum esconde", vm.awaitUi { it.fields != null }.exerciseItems.isEmpty())
        alarms.reset()

        vm.updateKind(RoutineKind.EXERCISE)

        eventually { row(routine.id).kind == RoutineKind.EXERCISE.name }
        assertEquals(listOf("Flexão"), vm.awaitUi { it.exerciseItems.isNotEmpty() }.exerciseItems.map { it.name })
        vm.awaitPendingWrites()
        assertTrue("tipo não mexe em alarme", alarms.calls.isEmpty())
    }

    @Test
    fun `edicao - Exercicio para Nenhum guarda os exercicios, sem perguntar, e eles voltam com o tipo`() = runTest {
        val routine = routines.add(Routine(title = "Força", startMinute = 600, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT))
        exercises.add(routine.id, "A", sets = 1, reps = 1, load = null, restSeconds = null)
        exercises.add(routine.id, "B", sets = 1, reps = 1, load = null, restSeconds = null)
        val vm = viewModel(routine.id)
        vm.awaitLoaded()
        vm.awaitUi { it.exerciseItems.size == 2 }

        vm.updateKind(RoutineKind.NONE)
        eventually { row(routine.id).kind == RoutineKind.NONE.name }
        val hidden = vm.awaitUi { it.exerciseItems.isEmpty() }
        assertEquals("guardados no banco", listOf("A", "B"), db.exerciseItemDao().byRoutine(routine.id).map { it.name })
        assertFalse("esconder não é mexer nos exercícios", hidden.exerciseItemsChanged)

        vm.updateKind(RoutineKind.EXERCISE)
        assertEquals(listOf("A", "B"), vm.awaitUi { it.exerciseItems.size == 2 }.exerciseItems.map { it.name })
    }

    @Test
    fun `edicao - Reverter devolve o tipo da abertura`() = runTest {
        val routine = saved()
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.updateKind(RoutineKind.EXERCISE)
        eventually { row(routine.id).kind == RoutineKind.EXERCISE.name }
        assertTrue(vm.awaitUi { it.canRevert }.canRevert)

        vm.revert()
        vm.awaitPendingWrites()

        assertEquals(RoutineKind.NONE.name, row(routine.id).kind)
    }

    @Test
    fun `criacao - o tipo vai no rascunho e a rotina nasce com ele`() = runTest {
        val vm = viewModel()
        vm.awaitLoaded()
        vm.updateTitle("Força")
        vm.updateKind(RoutineKind.EXERCISE)
        assertTrue(vm.awaitUi { it.isExercise }.hasDraftChanges)
        assertTrue(db.routineDao().all().isEmpty())

        vm.create()
        vm.awaitClosed()

        assertEquals(RoutineKind.EXERCISE.name, db.routineDao().all().single().kind)
    }

    @Test
    fun `edicao - duplicar copia o tipo`() = runTest {
        val routine = routines.add(Routine(title = "Força", startMinute = 600, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT))
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.duplicate("Força (cópia)")
        vm.awaitClosed()

        assertEquals(RoutineKind.EXERCISE.name, db.routineDao().all().single { it.id != routine.id }.kind)
    }

    // --- Exercícios já na criação (v1.10.0, T2, C3; ADR-0002 16.10.5) -----------------------------

    /** Rotina nova com o tipo Exercício (o que mostra a seção Exercícios). */
    private suspend fun RoutineEditorViewModel.chooseExerciseType() {
        updateKind(RoutineKind.EXERCISE)
        awaitUi { it.isExercise }
    }

    @Test
    fun `criacao - exercicios montados no rascunho nao gravam antes e contam como mudanca`() = runTest {
        val vm = viewModel()
        vm.awaitLoaded()
        vm.chooseExerciseType()
        val initial = vm.awaitUi { it.isExercise }
        assertTrue(initial.exerciseItems.isEmpty())

        vm.addExerciseItem("Agachamento", sets = 3, reps = 10, load = "20kg", restSeconds = 60)

        val state = vm.awaitUi { it.exerciseItems.size == 1 }
        assertEquals("Agachamento", state.exerciseItems.single().name)
        assertTrue(state.hasDraftChanges)
        assertTrue(db.routineDao().all().isEmpty())
        assertTrue(db.exerciseItemDao().all().isEmpty())
    }

    @Test
    fun `criacao - Criar rotina grava os exercicios junto, na ordem, normalizados`() = runTest {
        val vm = viewModel()
        vm.awaitLoaded()
        vm.chooseExerciseType()
        vm.updateTitle("Força")
        vm.addExerciseItem(" Supino ", sets = 0, reps = 8, load = "  ", restSeconds = -5)
        vm.addExerciseItem("Remada", sets = 3, reps = 12, load = "30kg", restSeconds = 90)
        vm.addExerciseItem("Prancha", sets = 2, reps = 1, load = null, restSeconds = null)
        vm.awaitUi { it.exerciseItems.size == 3 }

        vm.create()
        vm.awaitClosed()

        val routine = db.routineDao().all().single()
        val items = db.exerciseItemDao().byRoutine(routine.id)
        assertEquals(listOf("Supino", "Remada", "Prancha"), items.map { it.name })
        assertEquals(listOf(0, 1, 2), items.map { it.position })
        assertTrue(items.all { it.routineId == routine.id && it.id > 0 })
        assertEquals(1, items[0].sets)
        assertNull(items[0].load)
        assertNull(items[0].restSeconds)
        assertEquals("30kg", items[1].load)
        assertEquals(90, items[1].restSeconds)
    }

    @Test
    fun `criacao - editar, mover e remover mexem so no rascunho`() = runTest {
        val vm = viewModel()
        vm.awaitLoaded()
        vm.chooseExerciseType()
        vm.updateTitle("Pernas")
        vm.addExerciseItem("A", 1, 1, null, null)
        vm.addExerciseItem("B", 1, 1, null, null)
        vm.addExerciseItem("C", 1, 1, null, null)
        val three = vm.awaitUi { it.exerciseItems.size == 3 }.exerciseItems
        assertEquals("ids provisórios distintos", 3, three.map { it.id }.distinct().size)

        vm.moveExerciseItem(three[2], up = true) // A C B
        vm.updateExerciseItem(three[0], "A2", 4, 6, "10kg", 30, guide = "", catalogKey = null)
        vm.removeExerciseItem(three[1]) // A2 C
        val after = vm.awaitUi { it.exerciseItems.map { e -> e.name } == listOf("A2", "C") }.exerciseItems
        assertEquals(listOf(0, 1), after.map { it.position })
        assertEquals(4, after[0].sets)
        assertTrue(db.exerciseItemDao().all().isEmpty())

        vm.create()
        vm.awaitClosed()
        val routine = db.routineDao().all().single()
        assertEquals(listOf("A2", "C"), db.exerciseItemDao().byRoutine(routine.id).map { it.name })
    }

    @Test
    fun `criacao - tipo sem exercicios esconde, mas Criar rotina grava os exercicios do rascunho (P2)`() = runTest {
        // Decisão do Forja na T2 (P2): trocar para Nenhum nunca perde exercícios, na criação também.
        val vm = viewModel()
        vm.awaitLoaded()
        vm.chooseExerciseType()
        vm.updateTitle("Treino")
        vm.addExerciseItem("Flexão", 3, 15, null, null)
        vm.awaitUi { it.exerciseItems.size == 1 }

        vm.updateKind(RoutineKind.NONE)
        val hidden = vm.awaitUi { !it.isExercise }
        assertTrue(hidden.exerciseItems.isEmpty())
        assertEquals(1, hidden.allExercises.size)

        vm.create()
        vm.awaitClosed()
        val routine = db.routineDao().all().single()
        assertEquals(listOf("Flexão"), db.exerciseItemDao().byRoutine(routine.id).map { it.name })
    }

    @Test
    fun `criacao - descartar com exercicios nao grava nada`() = runTest {
        val vm = viewModel()
        vm.awaitLoaded()
        vm.chooseExerciseType()
        vm.addExerciseItem("Flexão", 3, 15, null, null)
        vm.awaitUi { it.exerciseItems.size == 1 }

        vm.discardDraft()
        vm.awaitClosed()

        assertTrue(db.routineDao().all().isEmpty())
        assertTrue(db.exerciseItemDao().all().isEmpty())
    }

    @Test
    fun `edicao - duplicar copia os exercicios na ordem, com ids novos`() = runTest {
        val routine = saved()
        exercises.add(routine.id, "A", sets = 3, reps = 10, load = "20kg", restSeconds = 60)
        exercises.add(routine.id, "B", sets = 2, reps = 8, load = null, restSeconds = null)
        val originals = db.exerciseItemDao().byRoutine(routine.id)
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.duplicate("Cópia")
        vm.awaitClosed()

        val copy = db.routineDao().all().single { it.id != routine.id }
        val copied = db.exerciseItemDao().byRoutine(copy.id)
        assertEquals(listOf("A", "B"), copied.map { it.name })
        assertEquals(listOf("20kg", null), copied.map { it.load })
        assertTrue(copied.none { c -> originals.any { it.id == c.id } })
        assertEquals("o original fica como estava", originals, db.exerciseItemDao().byRoutine(routine.id))
    }

    // --- Exercícios salvos (v1.10.0, T2, C4; ADR-0002 16.10.5) ---------------------------------------

    @Test
    fun `salvos - Salvar para reutilizar grava uma copia como salvo, alem do exercicio`() = runTest {
        val routine = routines.add(Routine(title = "Força", startMinute = 600, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT))
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.addExerciseItem(" Supino ", sets = 3, reps = 8, load = "40kg", restSeconds = 90, saveForReuse = true)
        vm.addExerciseItem("Remada", sets = 3, reps = 12, load = null, restSeconds = null)
        vm.awaitPendingWrites()

        val stored = db.savedExerciseDao().all()
        assertEquals("só o marcado vira salvo", listOf("Supino"), stored.map { it.name })
        assertEquals(ExerciseFields("Supino", 3, 8, "40kg", 90), stored.single().let { ExerciseFields(it.name, it.sets, it.reps, it.load, it.restSeconds) })
        assertTrue(stored.single().createdAt > 0)
        assertEquals(listOf("Supino", "Remada"), db.exerciseItemDao().byRoutine(routine.id).map { it.name })
        assertEquals(listOf("Supino"), vm.awaitUi { it.savedExercises.size == 1 }.savedExercises.map { it.name })
    }

    @Test
    fun `salvos - aplicar copia, sem vinculo - editar ou excluir o salvo nao muda a rotina`() = runTest {
        val savedId = saved.save(ExerciseFields("Agachamento", sets = 4, reps = 6, load = "60kg", restSeconds = 120))!!
        val routine = routines.add(Routine(title = "Pernas", startMinute = 600, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT))
        val vm = viewModel(routine.id)
        vm.awaitLoaded()
        val savedExercise = vm.awaitUi { it.savedExercises.isNotEmpty() }.savedExercises.single()

        vm.applySavedExercise(savedExercise)
        vm.awaitPendingWrites()
        val copy = db.exerciseItemDao().byRoutine(routine.id).single()
        assertEquals(ExerciseFields("Agachamento", 4, 6, "60kg", 120), ExerciseFields.of(copy))

        vm.updateSavedExercise(savedExercise, "Agachamento livre", 5, 5, "70kg", 180, guide = savedExercise.guide, catalogKey = null)
        vm.awaitPendingWrites()
        assertEquals("Agachamento livre", db.savedExerciseDao().byId(savedId)!!.name)
        assertEquals("a cópia não muda", copy, db.exerciseItemDao().byRoutine(routine.id).single())

        vm.deleteSavedExercise(db.savedExerciseDao().byId(savedId)!!)
        vm.awaitPendingWrites()
        assertTrue(db.savedExerciseDao().all().isEmpty())
        assertEquals("a cópia fica", copy, db.exerciseItemDao().byRoutine(routine.id).single())
    }

    @Test
    fun `salvos - na criacao, aplicar vai para o rascunho e Salvar para reutilizar grava ja o salvo`() = runTest {
        saved.save(ExerciseFields("Prancha", sets = 3, reps = 1, restSeconds = 30))
        val vm = viewModel()
        vm.awaitLoaded()
        vm.updateKind(RoutineKind.EXERCISE)
        vm.updateTitle("Core")
        val prancha = vm.awaitUi { it.savedExercises.isNotEmpty() }.savedExercises.single()

        vm.applySavedExercise(prancha)
        vm.addExerciseItem("Abdominal", sets = 3, reps = 20, load = null, restSeconds = null, saveForReuse = true)
        vm.awaitUi { it.exerciseItems.size == 2 }
        vm.awaitPendingWrites()
        assertTrue("nada da rotina antes do Criar", db.exerciseItemDao().all().isEmpty())
        assertEquals(listOf("Abdominal", "Prancha"), db.savedExerciseDao().all().map { it.name }.sorted())

        vm.create()
        vm.awaitClosed()
        val routine = db.routineDao().all().single()
        assertEquals(listOf("Prancha", "Abdominal"), db.exerciseItemDao().byRoutine(routine.id).map { it.name })
    }

    // --- Guia "Como fazer" (v1.12.0, W1, ADR-0004 4.1): passa pelo ExerciseFields, sem campo na tela ---

    @Test
    fun `guia - aplicar um salvo copia o guia, na edicao e na criacao`() = runTest {
        saved.save(ExerciseFields("Prancha", sets = 3, reps = 1, restSeconds = 30, guide = "Corpo reto, abdome firme."))
        val routine = routines.add(Routine(title = "Core", startMinute = 600, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT))
        val editor = viewModel(routine.id)
        editor.awaitLoaded()
        val prancha = editor.awaitUi { it.savedExercises.isNotEmpty() }.savedExercises.single()

        editor.applySavedExercise(prancha)
        editor.awaitPendingWrites()
        assertEquals("Corpo reto, abdome firme.", db.exerciseItemDao().byRoutine(routine.id).single().guide)

        val creator = viewModel()
        creator.awaitLoaded()
        creator.updateKind(RoutineKind.EXERCISE)
        creator.updateTitle("Core 2")
        creator.applySavedExercise(creator.awaitUi { it.savedExercises.isNotEmpty() }.savedExercises.single())
        creator.awaitUi { it.exerciseItems.size == 1 }
        creator.create()
        creator.awaitClosed()
        val created = db.routineDao().all().single { it.title == "Core 2" }
        assertEquals("Corpo reto, abdome firme.", db.exerciseItemDao().byRoutine(created.id).single().guide)
    }

    @Test
    fun `guia - editar com o guia que o dialogo mostrou preserva o guia, e Salvar para reutilizar leva o guia`() = runTest {
        val routine = routines.add(Routine(title = "Força", startMinute = 600, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT))
        exercises.add(routine.id, "Supino", sets = 3, reps = 10, load = "40kg", restSeconds = 90, guide = "Escápulas presas.")
        val vm = viewModel(routine.id)
        vm.awaitLoaded()
        val item = vm.awaitUi { it.exerciseItems.size == 1 }.exerciseItems.single()

        // O diálogo abre com ExerciseFields.of(item) e devolve o guia que mostrou (O2 da revisão da W1).
        vm.updateExerciseItem(item, "Supino reto", sets = 4, reps = 8, load = "45kg", restSeconds = 120, guide = item.guide, saveForReuse = true, catalogKey = null)
        vm.awaitPendingWrites()

        val edited = db.exerciseItemDao().byRoutine(routine.id).single()
        assertEquals("Supino reto", edited.name)
        assertEquals("o guia mostrado volta como estava", "Escápulas presas.", edited.guide)
        assertEquals("Escápulas presas.", db.savedExerciseDao().all().single().guide)
    }

    @Test
    fun `guia - editar no rascunho da criacao preserva o guia do salvo aplicado`() = runTest {
        saved.save(ExerciseFields("Remada", sets = 3, reps = 12, guide = "Puxe com os cotovelos."))
        val vm = viewModel()
        vm.awaitLoaded()
        vm.updateKind(RoutineKind.EXERCISE)
        vm.updateTitle("Costas")
        vm.applySavedExercise(vm.awaitUi { it.savedExercises.isNotEmpty() }.savedExercises.single())
        val draftItem = vm.awaitUi { it.exerciseItems.size == 1 }.exerciseItems.single()

        vm.updateExerciseItem(draftItem, "Remada curvada", sets = 4, reps = 10, load = null, restSeconds = 60, guide = draftItem.guide, catalogKey = null)
        vm.awaitUi { it.exerciseItems.singleOrNull()?.name == "Remada curvada" }
        vm.create()
        vm.awaitClosed()

        val stored = db.exerciseItemDao().all().single()
        assertEquals("Remada curvada", stored.name)
        assertEquals("Puxe com os cotovelos.", stored.guide)
    }

    @Test
    fun `guia - editar o salvo com o guia que o dialogo mostrou preserva o guia dele`() = runTest {
        val id = saved.save(ExerciseFields("Agachamento", sets = 4, reps = 6, guide = "Joelhos na linha dos pés."))!!
        val routine = routines.add(Routine(title = "Pernas", startMinute = 600, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT))
        val vm = viewModel(routine.id)
        vm.awaitLoaded()
        val agachamento = vm.awaitUi { it.savedExercises.isNotEmpty() }.savedExercises.single()

        vm.updateSavedExercise(agachamento, "Agachamento livre", 5, 5, "70kg", 180, guide = agachamento.guide, catalogKey = null)
        vm.awaitPendingWrites()

        val stored = db.savedExerciseDao().byId(id)!!
        assertEquals("Agachamento livre", stored.name)
        assertEquals("Joelhos na linha dos pés.", stored.guide)
    }

    @Test
    fun `guia - duplicar copia o guia de cada exercicio`() = runTest {
        val routine = saved()
        exercises.add(routine.id, "A", sets = 3, reps = 10, load = null, restSeconds = 60, guide = "Guia de A")
        exercises.add(routine.id, "B", sets = 2, reps = 8, load = null, restSeconds = null)
        val vm = viewModel(routine.id)
        vm.awaitLoaded()

        vm.duplicate("Cópia")
        vm.awaitClosed()

        val copy = db.routineDao().all().single { it.id != routine.id }
        assertEquals(listOf("Guia de A", ""), db.exerciseItemDao().byRoutine(copy.id).map { it.guide })
    }

    /** DAO dos salvos que só grava um salvo novo depois de [gate] abrir (gravação lenta, B1 do Esquadro). */
    private class GatedSavedExerciseDao(
        private val real: SavedExerciseDao,
        val gate: CompletableDeferred<Unit> = CompletableDeferred(),
    ) : SavedExerciseDao by real {
        override suspend fun insert(exercise: SavedExercise): Long {
            gate.await()
            return real.insert(exercise)
        }
    }

    @Test
    fun `salvos - duplicar logo depois de Salvar para reutilizar espera a gravacao do salvo`() = runTest {
        val gated = GatedSavedExerciseDao(db.savedExerciseDao())
        val routine = routines.add(Routine(title = "Força", startMinute = 600, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT))
        val vm = viewModel(routine.id, savedRepository = SavedExerciseRepository(gated, clock = SystemAppClock))
        vm.awaitLoaded()

        vm.addExerciseItem("Supino", sets = 3, reps = 8, load = null, restSeconds = null, saveForReuse = true)
        vm.duplicate("Força (cópia)")

        // Com o salvo ainda preso, o duplicar não termina (a barreira espera a gravação do salvo).
        val early = withContext(Dispatchers.Default) { withTimeoutOrNull(300) { vm.events.first() } }
        assertNull("duplicar fechou antes de gravar o salvo", early)
        assertTrue(db.savedExerciseDao().all().isEmpty())

        gated.gate.complete(Unit)
        vm.awaitClosed()
        assertEquals(listOf("Supino"), db.savedExerciseDao().all().map { it.name })
        val copy = db.routineDao().all().single { it.id != routine.id }
        assertEquals(listOf("Supino"), db.exerciseItemDao().byRoutine(copy.id).map { it.name })
    }

    @Test
    fun `salvos - excluir a rotina logo depois de Salvar para reutilizar espera a gravacao do salvo`() = runTest {
        val gated = GatedSavedExerciseDao(db.savedExerciseDao())
        val routine = routines.add(Routine(title = "Força", startMinute = 600, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT))
        val vm = viewModel(routine.id, savedRepository = SavedExerciseRepository(gated, clock = SystemAppClock))
        vm.awaitLoaded()

        vm.addExerciseItem("Remada", sets = 3, reps = 12, load = null, restSeconds = null, saveForReuse = true)
        vm.delete()

        val early = withContext(Dispatchers.Default) { withTimeoutOrNull(300) { vm.events.first() } }
        assertNull("excluir fechou antes de gravar o salvo", early)

        gated.gate.complete(Unit)
        vm.awaitClosed()
        assertEquals(listOf("Remada"), db.savedExerciseDao().all().map { it.name })
        eventually { row(routine.id).archivedAt != null }
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}
