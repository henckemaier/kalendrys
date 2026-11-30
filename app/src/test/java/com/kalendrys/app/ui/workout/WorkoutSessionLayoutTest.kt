package com.kalendrys.app.ui.workout

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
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
import com.kalendrys.app.ui.components.LocalAppClock
import com.kalendrys.app.ui.theme.KalendrysTheme
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * O modo treino durante o descanso nas telas da matriz da Coruja (v1.12.0, W5; ADR-0004 5.2.4):
 * a 320dp com fonte 2.0 os botões do descanso descem para baixo do tempo e o nome vai numa linha; em
 * janela baixa (paisagem) o descanso e Concluir ficam numa faixa só, sem a linha do nome (que segue na
 * leitura do tempo). Em todas, ao menos um exercício inteiro, com a linha de séries, fica à vista entre
 * a barra do topo e a de baixo, e a próxima série dele marca.
 */
@RunWith(AndroidJUnit4::class)
// Medida de texto de verdade: a quebra dos botões depende da largura do texto.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkoutSessionLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var testDb: ViewModelTestDatabase
    private lateinit var workouts: WorkoutRepository
    private val clock = FakeAppClock.at(LocalDateTime.of(2026, 11, 30, 10, 0))

    @Before
    fun setup() {
        testDb = ViewModelTestDatabase(ApplicationProvider.getApplicationContext<Context>())
        workouts = WorkoutRepository(testDb.db, testRoutineRepository(testDb.db), clock)
    }

    @After
    fun tearDown() = testDb.close()

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(TIMEOUT_MS) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(20)
        condition()
    }

    /** Treino com três exercícios de 4 séries; a série 1 do primeiro marcada (descanso de 90 s em curso). */
    private fun showResting(fontScale: Float): List<Long> {
        RuntimeEnvironment.setFontScale(fontScale)
        val db = testDb.db
        val (sessionId, ids) = runBlocking {
            val routineId = db.routineDao().insert(
                Routine(title = "Força", startMinute = 420, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT),
            )
            val ids = listOf("Supino reto com barra e pegada média", "Remada curvada", "Agachamento livre").mapIndexed { i, name ->
                db.exerciseItemDao().insert(
                    ExerciseItem(
                        routineId = routineId, name = name, sets = 4, reps = 10, load = "20kg", restSeconds = 90,
                        position = i, createdAt = 0,
                    ),
                )
            }
            workouts.start(routineId)!!.session.id to ids
        }
        val routines = testRoutineRepository(db)
        val vm = testDb.track(
            WorkoutSessionViewModel(
                SavedStateHandle(mapOf(WORKOUT_SESSION_ID_ARG to sessionId)),
                workouts,
                ExerciseRepository(db.exerciseItemDao(), clock),
                testUndoOffers(testDb, routines, clock = { clock.nowMillis() }, workouts = workouts),
                FakeRestAlerts(),
                testDb.appScope(),
            ),
        )
        compose.setContent {
            CompositionLocalProvider(LocalAppClock provides clock) {
                KalendrysTheme { WorkoutSessionScreen(onBack = {}, viewModel = vm) }
            }
        }
        waitFor { compose.onAllNodes(hasTestTag("workout_set_${ids[0]}_1")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("workout_set_${ids[0]}_1").performClick()
        waitFor { compose.onAllNodes(hasTestTag("workout_rest")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        return ids
    }

    private fun bounds(tag: String): Rect = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun buttonBounds(description: String): Rect =
        compose.onNode(hasContentDescription(description) and hasClickAction()).fetchSemanticsNode().boundsInRoot

    /**
     * ACEITE 2/3: algum exercício está inteiro (cabeçalho e as 4 caixas) abaixo do título e acima da
     * barra de baixo, e a próxima série dele marca de verdade.
     */
    private fun assertOneWholeExerciseMarkable(ids: List<Long>) {
        val top = compose.onNode(hasText("Força")).fetchSemanticsNode().boundsInRoot.bottom
        val bottom = bounds("workout_bottom_bar").top
        val whole = ids.firstOrNull { id ->
            val parts = listOf("workout_block_$id") + (1..4).map { "workout_set_${id}_$it" }
            parts.all { tag ->
                compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() &&
                    bounds(tag).let { it.top >= top && it.bottom <= bottom && it.height > 0f }
            }
        }
        assertTrue("nenhum exercício inteiro à vista entre $top e $bottom", whole != null)
        val next = if (whole == ids[0]) 2 else 1
        val tag = "workout_set_${whole}_$next"
        compose.onNodeWithTag(tag).performClick()
        waitFor { compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription) == "feita" }
    }

    private fun lineCount(tag: String): Int {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.single().lineCount
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-port")
    fun `320dp fonte 2_0 - botoes descem para baixo do tempo, nome numa linha, exercicio inteiro marcavel (BUG2)`() {
        val ids = showResting(fontScale = 2f)

        val clock = bounds("workout_rest_clock")
        val extend = buttonBounds("Mais 30 segundos de descanso")
        val skip = buttonBounds("Pular o descanso")
        val panel = bounds("workout_rest")
        assertTrue("os botões descem para a linha de baixo", extend.top >= clock.bottom && skip.top >= clock.bottom)
        assertTrue("os botões cabem no painel", extend.left >= panel.left && skip.right <= panel.right)
        val title = bounds("workout_rest_title")
        assertTrue("o texto não fica mais estreito que um botão", title.width >= maxOf(extend.width, skip.width))
        assertTrue("os botões não passam por cima do texto", extend.top >= title.bottom)
        assertEquals("o nome do exercício numa linha só", 1, lineCount("workout_rest_title"))

        assertOneWholeExerciseMarkable(ids)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp-port")
    fun `largura comum, fonte 1_0 - botoes ao lado do tempo`() {
        showResting(fontScale = 1f)

        val clock = bounds("workout_rest_clock")
        val extend = buttonBounds("Mais 30 segundos de descanso")
        assertTrue("os botões ficam ao lado do tempo", extend.top < clock.bottom && extend.left >= clock.right)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w800dp-h360dp-land")
    fun `paisagem - descanso e Concluir numa faixa so, sem a linha do nome, exercicio inteiro marcavel (BUG3)`() {
        val ids = showResting(fontScale = 1f)

        val extend = buttonBounds("Mais 30 segundos de descanso")
        val skip = buttonBounds("Pular o descanso")
        val finish = bounds("workout_finish")
        for (b in listOf(skip, finish)) {
            assertTrue("os três botões na mesma linha", b.top < extend.bottom && extend.top < b.bottom)
        }
        assertTrue(compose.onAllNodes(hasTestTag("workout_rest_title"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        val clockDescription = compose.onNodeWithTag("workout_rest_clock").fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].joinToString()
        assertEquals("o nome segue na leitura do tempo", "Descanso · Supino reto com barra e pegada média, Faltam 1 min 30 s de descanso", clockDescription)

        assertOneWholeExerciseMarkable(ids)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
