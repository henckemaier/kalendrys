package com.kalendrys.app.ui.workout

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.UndoOffers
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
import com.kalendrys.app.ui.components.LocalAppClock
import com.kalendrys.app.ui.theme.KalendrysTheme
import java.time.Duration
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Modo treino na tela (v1.12.0, ADR-0004 4.5): cada série é um nó (exercício, número, repetições,
 * estado), só a próxima marca; o descanso aparece com "+30 s" e "Pular" de 48dp e nome próprio; o
 * tempo restante não é região viva (não anuncia a cada segundo), e o aviso de início e de fim é; o guia
 * abre num toque no exercício.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w360dp-h1600dp-port")
class WorkoutScreensTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var testDb: ViewModelTestDatabase
    private lateinit var routines: RoutineRepository
    private lateinit var workouts: WorkoutRepository
    private lateinit var offers: UndoOffers
    private val clock = FakeAppClock.at(LocalDateTime.of(2026, 11, 30, 10, 0))
    private var closed = 0

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        testDb = ViewModelTestDatabase(context)
        routines = testRoutineRepository(testDb.db)
        workouts = WorkoutRepository(testDb.db, routines, clock)
        offers = testUndoOffers(testDb, routines, clock = { clock.nowMillis() }, workouts = workouts)
    }

    @After
    fun tearDown() = testDb.close()

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(TIMEOUT_MS) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(20)
        condition()
    }

    /** Treino "Força" com Supino (3 séries, [supinoRest] s, 20kg, com guia) e Prancha (1 série, sem descanso), iniciado. */
    private fun showSession(supinoRest: Int = 60): Triple<Long, Long, Long> {
        val db = testDb.db
        val (sessionId, supino, prancha) = runBlocking {
            val routineId = db.routineDao().insert(
                Routine(title = "Força", startMinute = 420, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT),
            )
            val supino = db.exerciseItemDao().insert(
                ExerciseItem(
                    routineId = routineId, name = "Supino", sets = 3, reps = 10, load = "20kg", restSeconds = supinoRest,
                    position = 0, createdAt = 0, guide = "Escápulas presas.",
                ),
            )
            val prancha = db.exerciseItemDao().insert(
                ExerciseItem(routineId = routineId, name = "Prancha", sets = 1, reps = 1, position = 1, createdAt = 0),
            )
            Triple(workouts.start(routineId)!!.session.id, supino, prancha)
        }
        val vm = testDb.track(
            WorkoutSessionViewModel(
                SavedStateHandle(mapOf(WORKOUT_SESSION_ID_ARG to sessionId)),
                workouts,
                ExerciseRepository(db.exerciseItemDao(), clock),
                offers,
                FakeRestAlerts(),
                testDb.appScope(),
            ),
        )
        compose.setContent {
            CompositionLocalProvider(LocalAppClock provides clock) {
                KalendrysTheme { WorkoutSessionScreen(onBack = { closed++ }, viewModel = vm) }
            }
        }
        waitFor { compose.onAllNodes(hasTestTag("workout_set_${supino}_1")).fetchSemanticsNodes().isNotEmpty() }
        return Triple(sessionId, supino, prancha)
    }

    private fun setBox(exerciseId: Long, number: Int): SemanticsNodeInteraction = compose.onNodeWithTag("workout_set_${exerciseId}_$number")

    private fun SemanticsNodeInteraction.state(): String? =
        fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    @Test
    fun `cada serie e um no com exercicio, numero, repeticoes e estado, e so a proxima marca`() {
        val (_, supino, _) = showSession()

        val first = setBox(supino, 1).fetchSemanticsNode().config
        assertEquals(listOf("Supino, série 1 de 3, 10 repetições, 20kg"), first[SemanticsProperties.ContentDescription])
        assertEquals("não feita", first[SemanticsProperties.StateDescription])
        assertEquals(Role.Checkbox, first[SemanticsProperties.Role])
        assertEquals(ToggleableState.Off, first[SemanticsProperties.ToggleableState])
        setBox(supino, 1).assertIsEnabled()
        setBox(supino, 2).assertIsNotEnabled()
        setBox(supino, 3).assertIsNotEnabled()

        setBox(supino, 1).performClick()

        waitFor { setBox(supino, 1).state() == "feita" }
        setBox(supino, 2).assertIsEnabled()
        setBox(supino, 1).assertIsEnabled() // a última feita desmarca
        assertEquals(ToggleableState.On, setBox(supino, 1).fetchSemanticsNode().config[SemanticsProperties.ToggleableState])
    }

    @Test
    fun `descanso - mais 30 s e Pular com nome e 48dp, tempo sem regiao viva, aviso de inicio e de fim`() {
        val (sessionId, supino, _) = showSession()

        setBox(supino, 1).performClick()
        waitFor { compose.onAllNodes(hasTestTag("workout_rest")).fetchSemanticsNodes().isNotEmpty() }

        val extend = compose.onNode(hasContentDescription("Mais 30 segundos de descanso") and hasClickAction())
        val skip = compose.onNode(hasContentDescription("Pular o descanso") and hasClickAction())
        assertTrue(extend.getUnclippedBoundsInRoot().let { it.bottom - it.top } >= 48.dp)
        assertTrue(skip.getUnclippedBoundsInRoot().let { it.bottom - it.top } >= 48.dp)

        val clockNode = compose.onNodeWithTag("workout_rest_clock").fetchSemanticsNode().config
        // 14.13 (V2): o cartão mostra só "DESCANSO"; o nome do exercício vai na leitura do tempo.
        assertEquals(listOf("Descanso · Supino, Faltam 1 min de descanso"), clockNode[SemanticsProperties.ContentDescription])
        assertNull("o tempo não é anunciado a cada segundo", clockNode.getOrNull(SemanticsProperties.LiveRegion))

        val announcement = compose.onNodeWithTag("workout_rest_announcement")
        assertEquals(LiveRegionMode.Polite, announcement.fetchSemanticsNode().config[SemanticsProperties.LiveRegion])
        waitFor { announcement.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString() == "Descanso de 1 min começou" }

        // +30 s anda o fim e não é um descanso novo: o aviso não muda.
        val end = runBlocking { testDb.db.workoutDao().sessionById(sessionId)!!.restEndsAt!! }
        extend.performClick()
        waitFor { runBlocking { testDb.db.workoutDao().sessionById(sessionId)!!.restEndsAt } == end + 30_000 }
        assertEquals("Descanso de 1 min começou", announcement.fetchSemanticsNode().config[SemanticsProperties.Text].joinToString())

        // Vence sozinho: o painel some e o aviso é o de fim.
        clock.advanceBy(Duration.ofSeconds(91))
        compose.mainClock.advanceTimeBy(500)
        waitFor { compose.onAllNodes(hasTestTag("workout_rest")).fetchSemanticsNodes().isEmpty() }
        waitFor { announcement.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString() == "Descanso terminou" }
    }

    @Test
    fun `marcar, desmarcar e marcar de novo a mesma serie anuncia o descanso de novo (A1 da W3)`() {
        val (_, supino, _) = showSession()
        val announcement = compose.onNodeWithTag("workout_rest_announcement")
        fun text() = announcement.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString().orEmpty()

        setBox(supino, 1).performClick()
        waitFor { text() == "Descanso de 1 min começou" }

        setBox(supino, 1).performClick() // desmarca: o descanso dela é cancelado
        waitFor { setBox(supino, 1).state() == "não feita" }
        waitFor { text() == "" }

        setBox(supino, 1).performClick() // a mesma série de novo: mesmo exercício e mesma contagem
        waitFor { text() == "Descanso de 1 min começou" }
    }

    @Test
    fun `o anuncio diz a duracao lida do relogio na hora, nao o agora parado da tela (BUG1 da W5)`() {
        val (_, supino, _) = showSession(supinoRest = 25)
        val announcement = compose.onNodeWithTag("workout_rest_announcement")
        fun text() = announcement.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString().orEmpty()

        // 1 min com a tela aberta e sem descanso: o "agora" da tela não anda.
        clock.advanceBy(Duration.ofMinutes(1))
        compose.mainClock.advanceTimeBy(500)

        setBox(supino, 1).performClick()
        waitFor { text().isNotEmpty() }
        assertEquals("Descanso de 25 s começou", text())
    }

    @Test
    fun `o anuncio diz a duracao pelos dados gravados, mesmo com o relogio andando antes do efeito (R4 da 14_13)`() {
        val (sessionId, supino, _) = showSession(supinoRest = 25)
        val announcement = compose.onNodeWithTag("workout_rest_announcement")
        fun text() = announcement.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString().orEmpty()

        // Marca e, antes de a tela ver a marcação, o relógio anda 2 s: o que falta seria 23 s.
        compose.mainClock.autoAdvance = false
        setBox(supino, 1).performClick()
        waitFor { runBlocking { testDb.db.workoutDao().setsOf(sessionId) }.size == 1 }
        clock.advanceBy(Duration.ofSeconds(2))
        compose.mainClock.autoAdvance = true

        waitFor { text().isNotEmpty() }
        assertEquals("Descanso de 25 s começou", text())
    }

    @Test
    fun `o anuncio do descanso existe para o leitor mas fica fora da vista (R1e da 14_13)`() {
        val (_, supino, _) = showSession()
        setBox(supino, 1).performClick()
        val announcement = compose.onNodeWithTag("workout_rest_announcement", useUnmergedTree = true)
        waitFor { announcement.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString() == "Descanso de 1 min começou" }
        val bounds = announcement.fetchSemanticsNode().boundsInRoot
        assertTrue("o anúncio ocupa no máximo 1dp na tela: $bounds", bounds.width <= 4f && bounds.height <= 4f)
    }

    @Test
    fun `descanso vencido e gravado nao aparece como em curso (O2 da W2)`() {
        val (sessionId, supino, _) = showSession()
        setBox(supino, 1).performClick()
        waitFor { compose.onAllNodes(hasTestTag("workout_rest")).fetchSemanticsNodes().isNotEmpty() }

        clock.advanceBy(Duration.ofMinutes(5))
        compose.mainClock.advanceTimeBy(500)

        waitFor { compose.onAllNodes(hasTestTag("workout_rest")).fetchSemanticsNodes().isEmpty() }
        assertTrue("o fim continua gravado", runBlocking { testDb.db.workoutDao().sessionById(sessionId)!!.restEndsAt } != null)
    }

    @Test
    fun `Como fazer abre o guia`() {
        showSession()

        compose.onNodeWithTag("workout_how_to_open").performSemanticsAction(SemanticsActions.OnClick)

        // O cartão já mostra o começo do guia; o diálogo é o segundo.
        waitFor { compose.onAllNodesWithText("Escápulas presas.").fetchSemanticsNodes().size == 2 }
        compose.onNode(hasText("Fechar") and hasClickAction()).performClick()
        waitFor { compose.onAllNodesWithText("Escápulas presas.").fetchSemanticsNodes().size == 1 }
    }

    @Test
    fun `concluir so com serie feita, e concluir fecha a tela com o Desfazer do app`() {
        val (sessionId, supino, _) = showSession()
        compose.onNodeWithTag("workout_finish").assertIsNotEnabled()

        setBox(supino, 1).performClick()
        waitFor { setBox(supino, 1).state() == "feita" }
        compose.onNodeWithTag("workout_finish").assertIsEnabled().performClick()

        waitFor { closed == 1 }
        waitFor { runBlocking { testDb.db.workoutDao().sessionById(sessionId)!!.finishedAt } != null }
        assertTrue(offers.pending.value?.target is com.kalendrys.app.UndoTarget.FinishedWorkout)
    }

    // --- Páginas (v1.13.0, ADR-0005 14.2 e 14.4, T2) -------------------------------------------------

    private fun position(): String =
        compose.onNodeWithTag("workout_position", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString()

    @Test
    fun `paginas - abre no primeiro com serie a fazer, Anterior e Proximo navegam e desligam nas pontas`() {
        val (_, supino, prancha) = showSession()
        assertEquals("Exercício 1 de 2", position())
        compose.onNodeWithTag("workout_previous").assertIsNotEnabled()

        compose.onNodeWithTag("workout_next").performClick()
        waitFor { position() == "Exercício 2 de 2" }
        compose.onNodeWithTag("workout_next").assertIsNotEnabled()
        waitFor { compose.onAllNodes(hasTestTag("workout_set_${prancha}_1")).fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithTag("workout_previous").performClick()
        waitFor { position() == "Exercício 1 de 2" }
        setBox(supino, 1).assertIsEnabled()
    }

    @Test
    fun `avanco - a ultima serie do exercicio leva ao proximo com serie a fazer e avisa X concluido`() {
        val (sessionId, supino, prancha) = showSession(supinoRest = 0)
        for (n in 1..2) {
            setBox(supino, n).performClick()
            waitFor { setBox(supino, n).state() == "feita" }
        }
        // A última: a página do Supino sai da tela ao avançar, então confere no banco.
        setBox(supino, 3).performClick()
        waitFor { runBlocking { testDb.db.workoutDao().setsOf(sessionId) }.size == 3 }

        waitFor { position() == "Exercício 2 de 2" }
        waitFor { compose.onAllNodes(hasText("Concluído: Supino")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(
            LiveRegionMode.Polite,
            compose.onNodeWithTag("workout_completed").fetchSemanticsNode().config[SemanticsProperties.LiveRegion],
        )
        setBox(prancha, 1).assertIsEnabled()
    }

    @Test
    fun `avanco - com o leitor de tela ligado nao avanca, so avisa`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)).setTouchExplorationEnabled(true)
        val (_, supino, _) = showSession(supinoRest = 0)
        for (n in 1..3) {
            setBox(supino, n).performClick()
            waitFor { setBox(supino, n).state() == "feita" }
        }

        waitFor { compose.onAllNodes(hasText("Concluído: Supino")).fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals("Exercício 1 de 2", position())
    }

    @Test
    fun `leitor ligado - depois de trocar de pagina, para a frente e para tras, o foco vai para o cabecalho (R7b)`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)).setTouchExplorationEnabled(true)
        val (_, supino, prancha) = showSession()
        fun focused(id: Long) = compose.onNodeWithTag("workout_block_$id", useUnmergedTree = true)
            .fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true

        compose.onNodeWithTag("workout_next").performClick()
        waitFor { position() == "Exercício 2 de 2" && focused(prancha) }
        assertEquals(
            listOf("Exercício 2 de 2, Prancha"),
            compose.onNodeWithTag("workout_block_$prancha", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.ContentDescription],
        )

        compose.onNodeWithTag("workout_previous").performClick()
        waitFor { position() == "Exercício 1 de 2" && focused(supino) }
    }

    @Test
    fun `sair pelo X deixa o treino em andamento`() {
        val (sessionId, supino, _) = showSession()
        setBox(supino, 1).performClick()
        waitFor { setBox(supino, 1).state() == "feita" }

        compose.onNode(hasContentDescription("Sair do treino") and hasClickAction()).performClick()

        waitFor { closed == 1 }
        assertNull(runBlocking { testDb.db.workoutDao().sessionById(sessionId)!!.finishedAt })
    }

    @Test
    fun `peso - mais e menos ajustam a serie da vez e marcar grava o mostrado, e a feita e corrigida`() {
        val (sessionId, supino, _) = showSession()
        compose.onNodeWithTag("workout_set_${supino}_1_reps_minus").performClick()
        compose.onNodeWithTag("workout_set_${supino}_1_load_plus").performClick()
        // A tabela mostra "21" com "kg" embaixo (A2 da T2); o leitor lê o peso inteiro.
        waitFor {
            compose.onNodeWithTag("workout_set_${supino}_1_load", useUnmergedTree = true).fetchSemanticsNode()
                .config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() == "Peso da série 1: 21kg"
        }

        setBox(supino, 1).performClick()
        waitFor { runBlocking { testDb.db.workoutDao().setsOf(sessionId) }.singleOrNull()?.let { it.reps to it.load } == (9 to "21kg") }
        waitFor { setBox(supino, 1).state() == "feita" }

        compose.onNodeWithTag("workout_set_${supino}_1_reps_plus").performClick()
        waitFor { runBlocking { testDb.db.workoutDao().setsOf(sessionId) }.single().reps == 10 }
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}
