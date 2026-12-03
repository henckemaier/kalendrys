package com.kalendrys.app.ui.workout

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.dp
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
 * O modo treino por páginas durante o descanso (v1.13.0, ADR-0005 14.4, que substitui o aceite da 5.2.4 do
 * ADR-0004): a série da vez e o seu "Feito" ficam visíveis e tocáveis entre o topo e a barra de baixo, a
 * 320dp com fonte 2.0 (o descanso vira faixa, o nome segue na leitura do tempo) e em paisagem (descanso,
 * Anterior e Próximo numa faixa só); em largura comum o descanso é o cartão, com os botões ao lado do tempo.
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
     * ACEITE (14.4): a série da vez do primeiro exercício (a 2, depois da 1 marcada) e o "Feito" dela estão
     * inteiros abaixo do topo e acima da barra de baixo, com 48dp de toque, e o "Feito" marca de verdade.
     */
    private fun assertCurrentSetVisibleAndMarkable(ids: List<Long>) {
        val top = bounds("workout_progress").bottom
        val bottom = bounds("workout_bottom_bar").top
        val row = bounds("workout_set_${ids[0]}_2_row")
        val done = bounds("workout_set_${ids[0]}_2")
        for ((name, b) in listOf("linha da série da vez" to row, "Feito" to done)) {
            assertTrue("$name fora da vista: $b entre $top e $bottom", b.top >= top && b.bottom <= bottom && b.height > 0f)
        }
        val touch = compose.onNodeWithTag("workout_set_${ids[0]}_2").getUnclippedBoundsInRoot()
        assertTrue("Feito com menos de 48dp de toque", touch.bottom - touch.top >= 48.dp && touch.right - touch.left >= 48.dp)
        compose.onNodeWithTag("workout_set_${ids[0]}_2").performClick()
        waitFor { compose.onNodeWithTag("workout_set_${ids[0]}_2").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription) == "feita" }
    }

    private fun lineCount(tag: String): Int {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.single().lineCount
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-port")
    fun `320dp fonte 2_0 - nada cortado - tempo inteiro, setas, topo em duas linhas, serie da vez a vista e marcavel (R1 da 14_13)`() {
        val ids = showResting(fontScale = 2f)

        // R1a: o tempo tem a largura dele (uma linha, sem corte) e "+30 s" e "Pular" descem para baixo dele.
        val clock = bounds("workout_rest_clock")
        val extend = buttonBounds("Mais 30 segundos de descanso")
        val skip = buttonBounds("Pular o descanso")
        assertEquals("o tempo numa linha", 1, lineCount("workout_rest_clock"))
        assertTrue("o tempo não é cortado", !ellipsized("workout_rest_clock"))
        assertTrue("os botões descem para baixo do tempo", extend.top >= clock.bottom && skip.top >= clock.bottom)
        val description = compose.onNodeWithTag("workout_rest_clock").fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].joinToString()
        assertTrue("o nome do exercício na leitura do tempo: $description", description.startsWith("Descanso · Supino reto com barra e pegada média"))

        // R1b: Anterior e Próximo viram só a seta, com 48dp e o nome para o leitor.
        for ((tag, name) in listOf("workout_previous" to "Anterior", "workout_next" to "Próximo")) {
            val node = compose.onNodeWithTag(tag).fetchSemanticsNode()
            assertEquals(listOf(name), node.config[SemanticsProperties.ContentDescription])
            assertTrue("$tag sem rótulo visível", compose.onAllNodes(hasText(name), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
            assertTrue("$tag com 48dp", node.boundsInRoot.height >= with(compose.density) { 48.dp.toPx() } - 1f)
        }

        // R1c: o topo em duas linhas - a posição embaixo do sair, inteira numa linha.
        val exit = bounds("workout_exit")
        val position = bounds("workout_position")
        assertTrue("a posição embaixo da linha do sair", position.top >= exit.bottom)
        assertEquals("posição inteira numa linha", 1, lineCount("workout_position"))
        assertTrue("o nome do treino numa linha", lineCount("workout_routine_name") == 1)

        assertCurrentSetVisibleAndMarkable(ids)
    }

    private fun ellipsized(tag: String): Boolean {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        val layout = results.single()
        return (0 until layout.lineCount).any { layout.isLineEllipsized(it) }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp-port")
    fun `largura comum, fonte 1_0 - cartao do descanso com os botoes ao lado do tempo e o nome numa linha`() {
        val ids = showResting(fontScale = 1f)

        val clock = bounds("workout_rest_clock")
        val extend = buttonBounds("Mais 30 segundos de descanso")
        assertTrue("os botões ficam ao lado do tempo", extend.top < clock.bottom && extend.left >= clock.right)
        assertEquals("o rótulo DESCANSO numa linha só", 1, lineCount("workout_rest_title"))

        assertCurrentSetVisibleAndMarkable(ids)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w800dp-h360dp-land")
    fun `paisagem - descanso, Anterior e Proximo numa faixa so, serie da vez a vista e marcavel`() {
        val ids = showResting(fontScale = 1f)

        val extend = buttonBounds("Mais 30 segundos de descanso")
        for (tag in listOf("workout_previous", "workout_next")) {
            val b = bounds(tag)
            assertTrue("$tag na faixa do descanso", b.top < extend.bottom && extend.top < b.bottom)
        }

        assertCurrentSetVisibleAndMarkable(ids)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
