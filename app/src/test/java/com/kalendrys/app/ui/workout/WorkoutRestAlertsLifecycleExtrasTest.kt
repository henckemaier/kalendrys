package com.kalendrys.app.ui.workout

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
 * O aviso do descanso ligado ao ciclo de vida da TELA do modo treino (v1.12.0, W4; ADR-0004 4.3): parar
 * a tela agenda, voltar cancela, girar (a tela é desmontada e montada de novo sobre o mesmo ViewModel)
 * agenda e cancela sem deixar alarme, e sair do modo treino com o descanso correndo deixa o alarme.
 * O ciclo de vida é um dono de teste, movido à mão.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w360dp-h1600dp-port")
class WorkoutRestAlertsLifecycleExtrasTest {

    @get:Rule
    val compose = createComposeRule()

    private class TestOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private lateinit var testDb: ViewModelTestDatabase
    private lateinit var workouts: WorkoutRepository
    private lateinit var appScope: CoroutineScope
    private val clock = FakeAppClock.at(LocalDateTime.of(2026, 11, 30, 10, 0))
    private val alerts = FakeRestAlerts()
    private val owner = TestOwner()

    /** A tela está na árvore; [generation] muda para desmontar e montar de novo (girar). */
    private var visible by mutableStateOf(true)
    private var generation by mutableStateOf(0)

    /**
     * Muda o estado que a árvore lê (mostrar, desmontar e montar) num instantâneo aplicado NA HORA: o
     * recompositor é avisado pela própria aplicação. Uma escrita solta no estado global depende do
     * serviço de avisos do Compose, que é um só por JVM e fica preso ao laço principal do primeiro teste
     * de tela que rodou: numa suíte inteira ele já não entrega, e com a árvore vazia (sem nada mais
     * escrevendo estado) a tela nunca era montada de novo.
     */
    private fun change(block: () -> Unit) = Snapshot.withMutableSnapshot(block)

    /** Quantas vezes a tela foi montada (a montagem nova já rodou os efeitos dela). */
    @Volatile
    private var mounted = 0

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        testDb = ViewModelTestDatabase(context)
        workouts = WorkoutRepository(testDb.db, testRoutineRepository(testDb.db), clock)
        appScope = testDb.appScope()
    }

    @After
    fun tearDown() {
        testDb.close()
    }

    /**
     * Espera folgada: a primeira tela do modo treino montada na JVM carrega as classes do Compose e da
     * tela (segundos numa máquina lenta), e o primeiro teste desta classe é o primeiro a pagar por isso.
     * A espera acaba assim que a condição vale; o limite só existe para o teste não ficar preso.
     */
    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(TIMEOUT_MS) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(20)
        condition()
    }

    /** Espera as decisões de agendar lançadas no escopo do app (não dependem da thread principal). */
    private fun settle() = runBlocking {
        withTimeout(TIMEOUT_MS) { appScope.coroutineContext[Job]!!.children.toList().joinAll() }
    }

    /** Treino com Supino (3 séries, 60 s), a série 1 marcada (descanso em curso), e a tela mostrada. */
    private fun showResting(): Pair<Long, Long> {
        val db = testDb.db
        val (sessionId, supino) = runBlocking {
            val routineId = db.routineDao().insert(
                Routine(title = "Força", startMinute = 420, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT),
            )
            val supino = db.exerciseItemDao().insert(
                ExerciseItem(routineId = routineId, name = "Supino", sets = 3, reps = 10, restSeconds = 60, position = 0, createdAt = 0),
            )
            val sessionId = workouts.start(routineId)!!.session.id
            workouts.markSet(sessionId, supino, 1)
            sessionId to supino
        }
        val routines = testRoutineRepository(db)
        val vm = testDb.track(
            WorkoutSessionViewModel(
                SavedStateHandle(mapOf(WORKOUT_SESSION_ID_ARG to sessionId)),
                workouts,
                ExerciseRepository(db.exerciseItemDao(), clock),
                testUndoOffers(testDb, routines, clock = { clock.nowMillis() }, workouts = workouts),
                alerts,
                appScope,
            ),
        )
        owner.registry.currentState = Lifecycle.State.RESUMED
        compose.setContent {
            CompositionLocalProvider(LocalAppClock provides clock, LocalLifecycleOwner provides owner) {
                KalendrysTheme {
                    if (visible) {
                        key(generation) {
                            WorkoutSessionScreen(onBack = {}, viewModel = vm)
                            DisposableEffect(Unit) {
                                mounted++
                                onDispose {}
                            }
                        }
                    }
                }
            }
        }
        waitFor { compose.onAllNodes(hasTestTag("workout_set_${supino}_1")).fetchSemanticsNodes().isNotEmpty() }
        val end = runBlocking { db.workoutDao().sessionById(sessionId)!!.restEndsAt!! }
        return sessionId to end
    }

    @Test
    fun `abrir a tela cancela o que houver, parar agenda o fim do descanso e voltar cancela`() {
        val (sessionId, end) = showResting()
        assertTrue("montar a tela já na frente conta como voltar", alerts.cancels >= 1)
        assertNull(alerts.active)

        owner.registry.currentState = Lifecycle.State.CREATED // app fora da tela
        waitFor { alerts.active != null }
        assertEquals(sessionId to end, alerts.active)

        owner.registry.currentState = Lifecycle.State.RESUMED
        assertNull("voltar cancela na hora", alerts.active)
        settle()
        assertNull(alerts.active)
    }

    @Test
    fun `girar a tela - parar, desmontar, montar e voltar - nao deixa alarme`() {
        showResting()

        repeat(3) {
            val cancelsBefore = alerts.cancels
            val mountedBefore = mounted
            owner.registry.currentState = Lifecycle.State.CREATED
            change { generation++ }
            waitFor { mounted == mountedBefore + 1 }
            owner.registry.currentState = Lifecycle.State.RESUMED
            waitFor { alerts.cancels > cancelsBefore }
            settle()

            assertNull("giro ${it + 1}", alerts.active)
        }
    }

    @Test
    fun `desmontar e montar a tela ja na frente (troca de configuracao sem parar) nao deixa alarme`() {
        showResting()
        val cancelsBefore = alerts.cancels
        val mountedBefore = mounted

        change { generation++ }
        waitFor { mounted == mountedBefore + 1 }
        waitFor { alerts.cancels > cancelsBefore }
        settle()

        assertNull(alerts.active)
    }

    @Test
    fun `sair do modo treino com o descanso correndo deixa o alarme, e abrir de novo cancela`() {
        val (sessionId, end) = showResting()

        change { visible = false }
        waitFor { alerts.active != null }
        assertEquals(sessionId to end, alerts.active)

        val mountedBefore = mounted
        change { visible = true }
        waitFor { mounted == mountedBefore + 1 && alerts.active == null }
        settle()
        assertNull(alerts.active)
    }

    private companion object {
        const val TIMEOUT_MS = 60_000L
    }
}
