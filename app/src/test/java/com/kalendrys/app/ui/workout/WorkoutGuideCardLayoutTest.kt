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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * MEDIDA da T3 (ADR-0005 14.16, tamanhos): em 360dp, fonte normal, três séries, sem descanso, quanto sobra
 * (ou falta) para a figura do cartão INTEIRA e a tabela INTEIRA caberem entre o topo e a barra de baixo, sem
 * rolar. Imprime as folgas; o aceite depende da decisão do Esquadro sobre a medida.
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

    /** Abre um treino com "Cadeira extensora" (3 séries) e devolve a folga em dp: >= 0 cabe sem rolar. */
    private fun measure(label: String): Float {
        RuntimeEnvironment.setFontScale(1f)
        val db = testDb.db
        val (sessionId, id) = runBlocking {
            val routineId = db.routineDao().insert(
                Routine(title = "Pernas", startMinute = 420, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT),
            )
            val id = db.exerciseItemDao().insert(
                ExerciseItem(
                    routineId = routineId, name = "Cadeira extensora", sets = 3, reps = 12, load = "30kg", restSeconds = 60,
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
        waitFor { compose.onAllNodes(hasTestTag("workout_set_${id}_3_row"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        val density = compose.density.density
        val top = bounds("workout_progress").bottom
        val bottom = bounds("workout_bottom_bar").top
        val figure = bounds("guide_step_figure")
        // Sem recorte: fora da vista, a linha ainda tem a posição dela (medida do que falta).
        val lastRow = compose.onNodeWithTag("workout_set_${id}_3_row", useUnmergedTree = true).getUnclippedBoundsInRoot().let {
            Rect(it.left.value * density, it.top.value * density, it.right.value * density, it.bottom.value * density)
        }
        val figureGap = (figure.top - top) / density
        val tableGap = (bottom - lastRow.bottom) / density
        println(
            "T3 MEDIDA $label: figura ${figure.height / density}dp de altura, ${figureGap}dp abaixo do topo; " +
                "última série termina ${tableGap}dp acima da barra de baixo (entre topo e barra: ${(bottom - top) / density}dp) " +
                "[px topo=$top barra=$bottom figura=$figure linha3=$lastRow]",
        )
        return minOf(figureGap, tableGap)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h800dp-port")
    fun `360x800 - medida`() {
        // Sem as barras do sistema (o Robolectric não as tem): sobram 29dp. No aparelho, com a barra de estado e
        // a de navegação (~48dp), faltam ~19dp: a medida foi para o Esquadro (14.16, "volta para mim").
        measure("360x800")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h640dp-port")
    fun `360x640 - medida`() {
        measure("360x640")
    }
}
