package com.kalendrys.app.ui.workout

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.Routine
import com.kalendrys.app.data.repository.ExerciseRepository
import com.kalendrys.app.data.repository.WorkoutRepository
import com.kalendrys.app.domain.RoutineKind
import com.kalendrys.app.domain.guide.GuideCatalog
import com.kalendrys.app.testutil.FakeAppClock
import com.kalendrys.app.testutil.FakeRestAlerts
import com.kalendrys.app.testutil.TEST_CREATED_AT
import com.kalendrys.app.testutil.ViewModelTestDatabase
import com.kalendrys.app.testutil.testRoutineRepository
import com.kalendrys.app.testutil.testUndoOffers
import com.kalendrys.app.ui.components.GuideTexts
import com.kalendrys.app.ui.components.LocalAppClock
import com.kalendrys.app.ui.theme.KalendrysTheme
import com.kalendrys.app.data.settings.ThemeMode
import androidx.core.view.WindowCompat
import org.robolectric.shadows.ShadowDialog
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * T3 (v1.13.0, ADR-0005 14.16): o cartão com desenho na página do treino e o guia completo. Exercício com
 * entrada no catálogo (pelo nome, 14.15): figura, "Passo 1 de N", a frase e os pontos; o toque avança e dá
 * a volta; o passo fica guardado por página; o leitor lê um nó só com a ação "Próximo passo", sem região
 * viva. Sem entrada, o cartão da T2. O guia completo traz passos, dicas, erros, anotações e o aviso, com o
 * tempo do descanso enquanto corre; a tela da rotina abre o mesmo guia.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w360dp-h1600dp-port")
class WorkoutGuideCardTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var testDb: ViewModelTestDatabase
    private lateinit var workouts: WorkoutRepository
    private val clock = FakeAppClock.at(LocalDateTime.of(2026, 12, 3, 10, 0))
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setup() {
        testDb = ViewModelTestDatabase(context)
        workouts = WorkoutRepository(testDb.db, testRoutineRepository(testDb.db), clock)
    }

    @After
    fun tearDown() = testDb.close()

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(TIMEOUT_MS) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(20)
        condition()
    }

    private fun exists(tag: String) = compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** Rotina com "Cadeira extensora" (casa com o catálogo pelo nome, com anotação) e "Supino" (não casa). */
    private fun routine(): Triple<Long, Long, Long> = runBlocking {
        val db = testDb.db
        val routineId = db.routineDao().insert(
            Routine(title = "Pernas", startMinute = 420, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT),
        )
        val extensora = db.exerciseItemDao().insert(
            ExerciseItem(
                routineId = routineId, name = "Cadeira extensora", sets = 3, reps = 12, load = "30kg", restSeconds = 60,
                position = 0, createdAt = 0, guide = "Banco no furo 4.",
            ),
        )
        val supino = db.exerciseItemDao().insert(
            ExerciseItem(routineId = routineId, name = "Supino", sets = 3, reps = 10, position = 1, createdAt = 0, guide = "Escápulas presas."),
        )
        Triple(routineId, extensora, supino)
    }

    private fun sessionVm(sessionId: Long) = testDb.track(
        WorkoutSessionViewModel(
            SavedStateHandle(mapOf(WORKOUT_SESSION_ID_ARG to sessionId)),
            workouts,
            ExerciseRepository(testDb.db.exerciseItemDao(), clock),
            testUndoOffers(testDb, testRoutineRepository(testDb.db), clock = { clock.nowMillis() }, workouts = workouts),
            FakeRestAlerts(),
            testDb.appScope(),
        ),
    )

    /** Abre o treino; devolve (extensora, supino). */
    private fun showSession(restorer: StateRestorationTester? = null, theme: ThemeMode = ThemeMode.SYSTEM): Pair<Long, Long> {
        val (routineId, extensora, supino) = routine()
        val sessionId = runBlocking { workouts.start(routineId)!!.session.id }
        val vm = sessionVm(sessionId)
        val content = @androidx.compose.runtime.Composable {
            CompositionLocalProvider(LocalAppClock provides clock) {
                KalendrysTheme(themeMode = theme) { WorkoutSessionScreen(onBack = {}, viewModel = vm) }
            }
        }
        if (restorer != null) restorer.setContent(content) else compose.setContent(content)
        waitFor { exists("workout_set_${extensora}_1") }
        return extensora to supino
    }

    private fun stepArea(): SemanticsNodeInteraction = compose.onNodeWithTag("guide_step_area")

    private fun stepState(): String? = stepArea().fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    private fun string(id: Int, vararg args: Any): String = context.getString(id, *args)

    private fun step(n: Int): String = string(
        com.kalendrys.app.R.string.guide_step_title, n, 3,
    ) + ". " + string(GuideTexts.of("cadeira_extensora")!!.steps[n - 1])

    @Test
    fun `com entrada - figura, Passo 1 de 3, a frase e os pontos - o toque avanca e da a volta`() {
        showSession()
        assertTrue(exists("guide_step_figure"))
        assertTrue(exists("guide_step_dots"))
        assertTrue("o cartão da T2 não aparece com entrada", !exists("workout_how_to_card"))
        assertEquals(step(1), stepState())
        val sentence1 = string(GuideTexts.of("cadeira_extensora")!!.steps[0])
        assertTrue(compose.onAllNodes(hasText("Passo 1 de 3"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodes(hasText(sentence1), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())

        stepArea().performClick()
        waitFor { stepState() == step(2) }
        stepArea().performClick()
        waitFor { stepState() == step(3) }
        // Do último volta ao primeiro.
        stepArea().performClick()
        waitFor { stepState() == step(1) }
    }

    @Test
    fun `leitor - a area do passo e um no so, com a acao Proximo passo e sem regiao viva`() {
        showSession()
        val config = stepArea().fetchSemanticsNode().config
        assertEquals("Próximo passo", config[SemanticsActions.OnClick].label)
        assertNull(config.getOrNull(SemanticsProperties.LiveRegion))
        // Figura e pontos fora da leitura: nada lido dentro do nó (o estado diz o passo e a frase).
        assertTrue(stepArea().fetchSemanticsNode().children.isEmpty())
        val dots = compose.onNodeWithTag("guide_step_dots", useUnmergedTree = true).fetchSemanticsNode().config
        assertNull(dots.getOrNull(SemanticsProperties.Text))
        assertNull(dots.getOrNull(SemanticsProperties.ContentDescription))
        // O passo novo é o novo estado do nó, pela ação do leitor.
        stepArea().performSemanticsAction(SemanticsActions.OnClick)
        waitFor { stepState() == step(2) }
        // "Como fazer" é um alvo à parte: não troca o passo.
        assertTrue(compose.onAllNodes(hasTestTag("workout_how_to_open") and hasClickAction()).fetchSemanticsNodes().size == 1)
    }

    @Test
    fun `o passo e guardado por pagina - ir ao proximo e voltar mantem, e girar mantem`() {
        val restorer = StateRestorationTester(compose)
        showSession(restorer)
        stepArea().performClick()
        waitFor { stepState() == step(2) }

        compose.onNodeWithTag("workout_next").performClick()
        waitFor { exists("workout_how_to_card") && compose.onNodeWithTag("workout_position", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString().contains("2 de 2") }
        compose.onNodeWithTag("workout_previous").performClick()
        waitFor { exists("guide_step_area") && compose.onNodeWithTag("workout_position", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString().contains("1 de 2") }
        waitFor { stepState() == step(2) }

        restorer.emulateSavedInstanceStateRestore()
        waitFor { exists("guide_step_area") }
        assertEquals(step(2), stepState())
    }

    private fun positionIs(text: String) =
        compose.onNodeWithTag("workout_position", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString().contains(text)

    @Test
    fun `D1 - girar com a pagina do passo FORA da vista nao perde o passo (reteste da Coruja)`() {
        val restorer = StateRestorationTester(compose)
        showSession(restorer)
        stepArea().performClick()
        waitFor { stepState() == step(2) }
        // Próximo, Anterior, Próximo: fica na página 2, com a página 1 fora da vista.
        compose.onNodeWithTag("workout_next").performClick()
        waitFor { positionIs("2 de 2") }
        compose.onNodeWithTag("workout_previous").performClick()
        waitFor { positionIs("1 de 2") && exists("guide_step_area") }
        compose.onNodeWithTag("workout_next").performClick()
        waitFor { positionIs("2 de 2") && !exists("guide_step_area") }

        // Girar para paisagem e voltar (o estado guardado e restaurado).
        restorer.emulateSavedInstanceStateRestore()
        waitFor { positionIs("2 de 2") }

        compose.onNodeWithTag("workout_previous").performClick()
        waitFor { positionIs("1 de 2") && exists("guide_step_area") }
        assertEquals("o passo da página 1 voltou ao 1", step(2), stepState())
    }

    @Test
    fun `O-c - a tabela fica no mesmo lugar nos tres passos (o cartao reserva a frase mais longa)`() {
        val (extensora, _) = showSession()
        fun tableTop() = compose.onNodeWithTag("workout_set_${extensora}_1_row", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        val tops = mutableListOf(tableTop())
        repeat(2) { i ->
            stepArea().performClick()
            waitFor { stepState() == step(i + 2) }
            tops += tableTop()
        }
        assertEquals("a tabela pulou entre os passos: $tops", 1, tops.toSet().size)
        // Só a frase do passo atual se vê (as outras estão no mesmo lugar, transparentes e fora da leitura).
        assertEquals(1, compose.onAllNodes(hasTestTag("guide_step_sentence"), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `O-b - o guia completo tem o nome do exercicio como titulo do painel`() {
        showSession()
        compose.onNodeWithTag("workout_how_to_open").performSemanticsAction(SemanticsActions.OnClick)
        waitFor { exists("exercise_guide_dialog") }
        val pane = compose.onNodeWithTag("exercise_guide_dialog", useUnmergedTree = true).fetchSemanticsNode().config
        assertEquals("Cadeira extensora", pane.getOrNull(SemanticsProperties.PaneTitle))
    }

    @Test
    fun `F1 - com o guia aberto no treino, o fim do descanso e anunciado dentro dele, e o que ja tinha sido dito ao abrir nao se repete`() {
        val (extensora, _) = showSession()
        compose.onNodeWithTag("workout_set_${extensora}_1").performClick()
        waitFor { exists("workout_rest") }
        compose.onNodeWithTag("workout_how_to_open").performSemanticsAction(SemanticsActions.OnClick)
        waitFor { exists("exercise_guide_rest_announcement") }
        val node = { compose.onNodeWithTag("exercise_guide_rest_announcement", useUnmergedTree = true).fetchSemanticsNode().config }
        assertEquals(LiveRegionMode.Polite, node().getOrNull(SemanticsProperties.LiveRegion))
        // Ao abrir: o "Descanso de 1 min começou" já foi dito na tela; aqui fica vazio.
        assertEquals("", node().getOrNull(SemanticsProperties.Text)?.joinToString().orEmpty())

        // O descanso acaba com o guia aberto: o anúncio de fim sai pela região do guia.
        clock.advanceBy(java.time.Duration.ofSeconds(61))
        waitFor { node().getOrNull(SemanticsProperties.Text)?.joinToString() == "Descanso terminou" }
        // E fica fora da vista: 1dp, recortado.
        val bounds = compose.onNodeWithTag("exercise_guide_rest_announcement", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("o anúncio aparece: $bounds", bounds.width <= 4f && bounds.height <= 4f)
    }

    @Test
    fun `sem entrada - o cartao da T2, sem pontos`() {
        val (_, _) = showSession()
        compose.onNodeWithTag("workout_next").performClick()
        waitFor { exists("workout_how_to_card") }
        // Na página do Supino (sem entrada): o começo do Como fazer do usuário.
        assertTrue(compose.onAllNodesWithText("Escápulas presas.").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `guia completo - passos, dicas, erros, anotacoes e o aviso - fecha`() {
        showSession()
        compose.onNodeWithTag("workout_how_to_open").performSemanticsAction(SemanticsActions.OnClick)
        waitFor { exists("exercise_guide_dialog") }
        val texts = GuideTexts.of("cadeira_extensora")!!
        for (text in listOf(
            "Passo 1 de 3", "Passo 2 de 3", "Passo 3 de 3", "Dicas", "Erros comuns", "Minhas anotações", "Banco no furo 4.",
            string(texts.tips[0]), string(texts.errors[0]), string(com.kalendrys.app.R.string.guide_disclaimer),
        )) {
            assertTrue("falta '$text'", compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        }
        // Sem descanso correndo, nada de tempo no topo.
        assertTrue(!exists("exercise_guide_rest"))
        compose.onNodeWithTag("exercise_guide_close").performClick()
        waitFor { !exists("exercise_guide_dialog") }
    }

    @Test
    fun `guia completo - o tempo do descanso aparece enquanto ele corre, com a leitura do relogio`() {
        val (extensora, _) = showSession()
        compose.onNodeWithTag("workout_set_${extensora}_1").performClick()
        waitFor { exists("workout_rest") }
        compose.onNodeWithTag("workout_how_to_open").performSemanticsAction(SemanticsActions.OnClick)
        waitFor { exists("exercise_guide_rest") }
        val clockNode = compose.onNodeWithTag("exercise_guide_rest", useUnmergedTree = true).fetchSemanticsNode()
        assertEquals("1:00", clockNode.config[SemanticsProperties.Text].joinToString())
        assertEquals(
            listOf("Descanso · Cadeira extensora, Faltam 1 min de descanso"),
            clockNode.config[SemanticsProperties.ContentDescription],
        )
    }

    @Test
    fun `tela da rotina - o toque no exercicio com entrada abre o guia completo - sem entrada, o dialogo pequeno`() {
        val (routineId, extensora, supino) = routine()
        val routines = testRoutineRepository(testDb.db)
        val vm = testDb.track(
            WorkoutRoutineViewModel(
                SavedStateHandle(mapOf(WORKOUT_ROUTINE_ID_ARG to routineId)),
                routines,
                ExerciseRepository(testDb.db.exerciseItemDao(), clock),
                workouts,
                FakeRestAlerts(),
            ),
        )
        compose.setContent {
            CompositionLocalProvider(LocalAppClock provides clock) {
                KalendrysTheme { WorkoutRoutineScreen(onBack = {}, onOpenSession = {}, onEditRoutine = {}, viewModel = vm) }
            }
        }
        waitFor { exists("workout_exercise_$extensora") }
        compose.onNodeWithTag("workout_exercise_$extensora").performSemanticsAction(SemanticsActions.OnClick)
        waitFor { exists("exercise_guide_dialog") }
        assertTrue(compose.onAllNodes(hasText("Minhas anotações"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithTag("exercise_guide_close").performClick()
        waitFor { !exists("exercise_guide_dialog") }

        compose.onNodeWithTag("workout_exercise_$supino").performSemanticsAction(SemanticsActions.OnClick)
        waitFor { compose.onAllNodesWithText("Escápulas presas.").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(!exists("exercise_guide_dialog"))
    }

    /** Os ícones da barra de estado e da de navegação da janela do guia completo: claros (false) ou escuros (true). */
    private fun guideWindowLightBars(): Pair<Boolean, Boolean> {
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull("o guia completo não abriu numa janela de diálogo", dialog)
        val window = dialog!!.window!!
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        return controller.isAppearanceLightStatusBars to controller.isAppearanceLightNavigationBars
    }

    @Test
    fun `guia completo - icones das barras do sistema seguem o tema, escuros no claro e claros no escuro (A1 da 14_22)`() {
        showSession(theme = ThemeMode.LIGHT)
        compose.onNodeWithTag("workout_how_to_open").performSemanticsAction(SemanticsActions.OnClick)
        waitFor { exists("exercise_guide_dialog") }
        assertEquals("tema claro: ícones escuros", true to true, guideWindowLightBars())
    }

    @Test
    fun `guia completo no tema escuro - icones claros`() {
        showSession(theme = ThemeMode.DARK)
        compose.onNodeWithTag("workout_how_to_open").performSemanticsAction(SemanticsActions.OnClick)
        waitFor { exists("exercise_guide_dialog") }
        assertEquals("tema escuro: ícones claros", false to false, guideWindowLightBars())
    }

    @Test
    fun `toda entrada do catalogo tem os seus textos ligados, sem frase vazia`() {
        for (entry in GuideCatalog.entries) {
            val texts = GuideTexts.of(entry.key)
            assertNotNull("${entry.key} sem textos", texts)
            assertEquals("${entry.key}: um texto por passo", entry.steps.size, texts!!.steps.size)
            for (id in texts.steps + texts.tips + texts.errors) assertTrue("${entry.key}: texto vazio", string(id).isNotBlank())
        }
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}
