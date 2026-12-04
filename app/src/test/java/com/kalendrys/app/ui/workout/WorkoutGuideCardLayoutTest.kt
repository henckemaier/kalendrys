package com.kalendrys.app.ui.workout

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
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
 * ACEITE da T3 nos tamanhos (ADR-0005 14.16, revisto na 14.22): a figura fica em 160dp; ao abrir a página, em
 * 360x800 (fonte normal, sem série feita, sem descanso) a figura inteira e a série da vez inteira com o Feito
 * estão à vista; em 360x640, a série da vez com o Feito (a figura pode perder o topo). As outras séries
 * aparecem rolando.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkoutGuideCardLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var testDb: ViewModelTestDatabase
    private lateinit var workouts: WorkoutRepository
    private val clock = FakeAppClock.at(LocalDateTime.of(2026, 12, 3, 10, 0))

    @Before
    fun setup() {
        testDb = ViewModelTestDatabase(ApplicationProvider.getApplicationContext<Context>())
        workouts = WorkoutRepository(testDb.db, testRoutineRepository(testDb.db), clock)
    }

    @After
    fun tearDown() = testDb.close()

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(5_000L) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(20)
        condition()
    }

    private fun bounds(tag: String): Rect = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    /** O que a tela mostra ao abrir: o topo, a barra de baixo, a figura e a série da vez (a 1) com o Feito. */
    private class Shown(val top: Float, val bottom: Float, val figure: Rect, val row: Rect, val done: Rect)

    /** Abre um treino com "Cadeira extensora" (3 séries), sem série feita e sem descanso. */
    private fun open(label: String, name: String = "Cadeira extensora"): Shown {
        RuntimeEnvironment.setFontScale(1f)
        val db = testDb.db
        val (sessionId, id) = runBlocking {
            val routineId = db.routineDao().insert(
                Routine(title = "Pernas", startMinute = 420, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT),
            )
            val id = db.exerciseItemDao().insert(
                ExerciseItem(
                    routineId = routineId, name = name, sets = 3, reps = 12, load = "30kg", restSeconds = 60,
                    position = 0, createdAt = 0,
                ),
            )
            db.exerciseItemDao().insert(ExerciseItem(routineId = routineId, name = "Supino", sets = 3, reps = 10, position = 1, createdAt = 0))
            workouts.start(routineId)!!.session.id to id
        }
        val vm = testDb.track(
            WorkoutSessionViewModel(
                SavedStateHandle(mapOf(WORKOUT_SESSION_ID_ARG to sessionId)),
                workouts,
                ExerciseRepository(db.exerciseItemDao(), clock),
                testUndoOffers(testDb, testRoutineRepository(db), clock = { clock.nowMillis() }, workouts = workouts),
                FakeRestAlerts(),
                testDb.appScope(),
            ),
        )
        compose.setContent {
            CompositionLocalProvider(LocalAppClock provides clock) {
                KalendrysTheme { WorkoutSessionScreen(onBack = {}, viewModel = vm) }
            }
        }
        waitFor { compose.onAllNodes(hasTestTag("workout_set_${id}_1_row"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        val density = compose.density.density
        fun unclipped(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot().let {
            Rect(it.left.value * density, it.top.value * density, it.right.value * density, it.bottom.value * density)
        }
        val shown = Shown(
            top = bounds("workout_progress").bottom,
            bottom = bounds("workout_bottom_bar").top,
            figure = unclipped("guide_step_figure"),
            row = unclipped("workout_set_${id}_1_row"),
            done = unclipped("workout_set_${id}_1"),
        )
        println(
            "T3 MEDIDA $label: topo=${shown.top / density} barra=${shown.bottom / density} figura=${shown.figure.top / density}..${shown.figure.bottom / density} " +
                "série da vez=${shown.row.top / density}..${shown.row.bottom / density} (dp)",
        )
        return shown
    }

    private fun Shown.inView(r: Rect) = r.top >= top - EPS && r.bottom <= bottom + EPS

    /**
     * 360x800 no aparelho: a barra de estado e a de navegação (~48dp, que o Robolectric não desenha) tiram a
     * altura da janela, então a tela de teste tem 752dp. A figura INTEIRA e a série da vez inteira, com o Feito,
     * à vista sem rolar (14.22); as outras séries aparecem rolando.
     */
    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h752dp-port")
    fun `360x800 - figura inteira e a serie da vez com o Feito a vista`() {
        val s = open("360x800")
        assertTrue("figura cortada: ${s.figure} entre ${s.top} e ${s.bottom}", s.inView(s.figure))
        assertTrue("série da vez fora da vista: ${s.row}", s.inView(s.row))
        assertTrue("Feito fora da vista: ${s.done}", s.inView(s.done))
    }

    /**
     * 14.28: com o quadro mais alto (pendurado no espaldar) a figura cresce (até 210dp). Em 360x800 a figura
     * inteira e a série da vez inteira, com o Feito, continuam à vista.
     */
    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h752dp-port")
    fun `360x800 com a elevacao de joelhos - figura maior inteira e a serie da vez com o Feito a vista`() {
        val s = open("360x800 elevacao", "Elevação de joelhos pendurado na espaldar")
        val density = compose.density.density
        assertTrue("a figura não cresceu: ${s.figure.height / density}dp", s.figure.height / density > 160.5f)
        assertTrue("figura cortada: ${s.figure} entre ${s.top} e ${s.bottom}", s.inView(s.figure))
        assertTrue("série da vez fora da vista: ${s.row}", s.inView(s.row))
        assertTrue("Feito fora da vista: ${s.done}", s.inView(s.done))
    }

    /** 360x640 no aparelho (592dp de janela): a série da vez inteira com o Feito à vista; a figura pode perder o topo. */
    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h592dp-port")
    fun `360x640 - a serie da vez com o Feito a vista, a figura pode perder o topo`() {
        val s = open("360x640")
        assertTrue("série da vez fora da vista: ${s.row} entre ${s.top} e ${s.bottom}", s.inView(s.row))
        assertTrue("Feito fora da vista: ${s.done}", s.inView(s.done))
    }

    private companion object {
        const val EPS = 0.5f
    }
}
