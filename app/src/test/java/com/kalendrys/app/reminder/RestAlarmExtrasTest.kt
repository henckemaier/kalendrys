package com.kalendrys.app.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.Routine
import com.kalendrys.app.data.repository.WorkoutRepository
import com.kalendrys.app.domain.RoutineKind
import com.kalendrys.app.testutil.FakeAppClock
import com.kalendrys.app.testutil.TEST_CREATED_AT
import com.kalendrys.app.testutil.testRoutineRepository
import java.time.Duration
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/**
 * Casos extras do aviso do fim do descanso (v1.12.0, W4; ADR-0004 4.3 e 5.2.3), além do [RestAlarmTest]:
 * o alarme com um fim que já não é o gravado fica calado em todos os caminhos que mudam o descanso
 * (+30 s, desmarcar, marcar de novo, concluir e desfazer, outra sessão), o alarme atrasado ainda avisa
 * e não empilha avisos, o exercício apagado não derruba o aviso, e a leitura do fim em curso
 * ([WorkoutRepository.runningRestEnd]) segue a conta do descanso com o relógio para frente e para trás.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class RestAlarmExtrasTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val app = context as Application
    private val alarmManager = context.getSystemService(AlarmManager::class.java)
    private val notificationManager = context.getSystemService(NotificationManager::class.java)
    private val clock = FakeAppClock.at(LocalDateTime.of(2026, 11, 30, 10, 0))
    private lateinit var db: AppDatabase
    private lateinit var workouts: WorkoutRepository
    private val notifications = RestNotifications(context)
    private val alarms = RestAlarms(context, notifications)

    @Before
    fun setup() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        workouts = WorkoutRepository(db, testRoutineRepository(db), clock)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private data class Resting(val sessionId: Long, val exerciseId: Long, val endsAt: Long, val routineId: Long)

    /** Treino com Supino (3 séries, 90 s), iniciado e com a série 1 marcada: descanso em curso. */
    private fun resting(title: String = "Força"): Resting = runBlocking {
        val routineId = db.routineDao().insert(
            Routine(title = title, startMinute = 420, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT),
        )
        val supino = db.exerciseItemDao().insert(
            ExerciseItem(routineId = routineId, name = "Supino", sets = 3, reps = 10, restSeconds = 90, position = 0, createdAt = 0),
        )
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.markSet(sessionId, supino, 1)
        Resting(sessionId, supino, db.workoutDao().sessionById(sessionId)!!.restEndsAt!!, routineId)
    }

    private fun restAlarms() = shadowOf(alarmManager).scheduledAlarms.filter { alarm ->
        alarm.operation?.let { shadowOf(it).savedIntent.action } == RestAlarmReceiver.ACTION_REST_END
    }

    private fun shown() = shadowOf(notificationManager).allNotifications

    private fun fire(sessionId: Long, endsAt: Long) = runBlocking { RestAlarmReceiver.handle(workouts, notifications, sessionId, endsAt) }

    private fun storedEnd(sessionId: Long): Long? = runBlocking { db.workoutDao().sessionById(sessionId)?.restEndsAt }

    // ---- Alarme com fim antigo ----

    @Test
    fun `mais 30 s - o alarme do fim antigo fica calado e o do fim novo avisa`() {
        val (sessionId, _, endsAt) = resting()

        runBlocking { workouts.extendRest(sessionId) }
        fire(sessionId, endsAt)
        assertTrue("fim antigo", shown().isEmpty())

        fire(sessionId, endsAt + 30_000)
        assertEquals(1, shown().size)
    }

    @Test
    fun `desmarcar a serie do descanso cala o alarme, e marcar de novo depois vale so o fim novo`() {
        val (sessionId, supino, endsAt) = resting()

        runBlocking { workouts.unmarkSet(sessionId, supino, 1) }
        fire(sessionId, endsAt)
        assertTrue("desmarcada", shown().isEmpty())

        clock.advanceBy(Duration.ofSeconds(7))
        runBlocking { workouts.markSet(sessionId, supino, 1) }
        val newEnd = storedEnd(sessionId)!!
        assertEquals(endsAt + 7_000, newEnd)
        fire(sessionId, endsAt)
        assertTrue("fim da primeira marcação", shown().isEmpty())
        fire(sessionId, newEnd)
        assertEquals(1, shown().size)
    }

    @Test
    fun `treino concluido e reaberto pelo Desfazer nao tem descanso - o alarme antigo continua calado`() {
        val (sessionId, _, endsAt) = resting()
        val finish = runBlocking { workouts.finish(sessionId) }!!

        assertTrue(runBlocking { workouts.undoFinish(finish) })

        assertNull("concluir limpou o descanso e o desfazer não o devolve", storedEnd(sessionId))
        fire(sessionId, endsAt)
        assertTrue(shown().isEmpty())
        assertNull(runBlocking { workouts.runningRestEnd(sessionId) })
    }

    @Test
    fun `o alarme so vale para a sessao e o instante exatos`() {
        val (sessionId, _, endsAt) = resting()

        fire(sessionId + 1, endsAt)
        fire(sessionId, endsAt - 1)
        fire(sessionId, endsAt + 1)
        // Alarme sem os dados (os valores que o receptor lê na falta deles).
        fire(-1, -1)
        fire(sessionId, -1)

        assertTrue(shown().isEmpty())
    }

    @Test
    fun `descartado e iniciado de novo - o alarme da sessao antiga nao avisa na nova`() {
        val old = resting()
        runBlocking { workouts.discard(old.sessionId) }
        clock.advanceBy(Duration.ofSeconds(3))
        val newSession = runBlocking { workouts.start(old.routineId)!!.session.id }
        runBlocking { workouts.markSet(newSession, old.exerciseId, 1) }

        fire(old.sessionId, old.endsAt)
        fire(newSession, old.endsAt)
        assertTrue(shown().isEmpty())

        fire(newSession, storedEnd(newSession)!!)
        assertEquals(1, shown().size)
    }

    // ---- O aviso ----

    @Test
    fun `alarme atrasado ainda avisa, e um segundo disparo nao empilha avisos`() {
        val (sessionId, _, endsAt) = resting()
        clock.advanceBy(Duration.ofMinutes(25))

        fire(sessionId, endsAt)
        fire(sessionId, endsAt)

        assertEquals(1, shown().size)
    }

    @Test
    fun `exercicio do descanso apagado da rotina - avisa so com o nome do treino`() {
        val (sessionId, supino, endsAt, routineId) = resting()
        runBlocking { db.exerciseItemDao().delete(db.exerciseItemDao().byRoutine(routineId).single { it.id == supino }) }

        val notice = runBlocking { workouts.restEndedNotice(sessionId, endsAt) }
        assertEquals(WorkoutRepository.RestNotice(sessionId, "Força", exerciseName = null), notice)
        fire(sessionId, endsAt)

        assertEquals("Força", shown().single().extras.getCharSequence("android.text").toString())
    }

    @Test
    fun `aviso de um treino e trocado pelo do treino seguinte - um so na barra`() {
        val first = resting("A")
        fire(first.sessionId, first.endsAt)
        runBlocking { workouts.finish(first.sessionId) }
        clock.advanceBy(Duration.ofMinutes(2))
        val second = resting("B")

        fire(second.sessionId, second.endsAt)

        assertEquals("Próxima série de Supino · B", shown().single().extras.getCharSequence("android.text").toString())
    }

    // ---- O alarme ----

    @Test
    fun `agendar varias vezes deixa um alarme so, com o ultimo fim, e cancelar duas vezes nao quebra`() {
        val (sessionId, _, endsAt) = resting()

        alarms.cancel() // sem nada agendado
        alarms.schedule(sessionId, endsAt)
        alarms.schedule(sessionId + 5, endsAt + 1_000)
        alarms.schedule(sessionId, endsAt + 60_000)

        val alarm = restAlarms().single()
        val intent = shadowOf(checkNotNull(alarm.operation)).savedIntent
        assertEquals(sessionId, intent.getLongExtra(RestAlarmReceiver.EXTRA_SESSION_ID, -1))
        assertEquals(endsAt + 60_000, intent.getLongExtra(RestAlarmReceiver.EXTRA_ENDS_AT, -1))

        alarms.cancel()
        alarms.cancel()
        assertTrue(restAlarms().isEmpty())
    }

    @Test
    fun `cancelar e agendar de novo - o alarme leva os dados novos, nao os do cancelamento`() {
        val (sessionId, _, endsAt) = resting()
        alarms.schedule(sessionId, endsAt)
        alarms.cancel()

        alarms.schedule(sessionId, endsAt + 30_000)

        val intent = shadowOf(checkNotNull(restAlarms().single().operation)).savedIntent
        assertEquals(sessionId, intent.getLongExtra(RestAlarmReceiver.EXTRA_SESSION_ID, -1))
        assertEquals(endsAt + 30_000, intent.getLongExtra(RestAlarmReceiver.EXTRA_ENDS_AT, -1))
    }

    @Test
    fun `permissao de notificacao retirada depois de agendar - o alarme dispara e nao mostra nada`() {
        val (sessionId, _, endsAt) = resting()
        alarms.schedule(sessionId, endsAt)
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        fire(sessionId, endsAt)

        assertTrue(shown().isEmpty())
        // E voltar ao treino ainda limpa o alarme.
        alarms.cancel()
        assertTrue(restAlarms().isEmpty())
    }

    // ---- O fim em curso, lido sob a trava ----

    @Test
    fun `fim em curso - segue a conta do descanso, com o relogio para frente e para tras`() = runBlocking {
        val (sessionId, _, endsAt) = resting()

        assertEquals(endsAt, workouts.runningRestEnd(sessionId))
        clock.advanceBy(Duration.ofMillis(89_999))
        assertEquals("falta 1 ms", endsAt, workouts.runningRestEnd(sessionId))
        clock.advanceBy(Duration.ofMillis(1))
        assertNull("venceu no instante do fim", workouts.runningRestEnd(sessionId))
        assertEquals("o fim continua gravado", endsAt, storedEnd(sessionId))

        // Relógio atrasado pelo usuário: o descanso volta a correr, com o mesmo fim.
        clock.advanceBy(Duration.ofHours(-3))
        assertEquals(endsAt, workouts.runningRestEnd(sessionId))
    }

    @Test
    fun `fim em curso - nulo sem descanso, pulado, com o treino concluido, descartado ou inexistente`() = runBlocking {
        val (sessionId, supino, _) = resting()
        assertNull("sessão que não existe", workouts.runningRestEnd(404))

        workouts.skipRest(sessionId)
        assertNull("pulado", workouts.runningRestEnd(sessionId))

        workouts.markSet(sessionId, supino, 2)
        assertEquals(storedEnd(sessionId), workouts.runningRestEnd(sessionId))
        workouts.finish(sessionId)
        assertNull("concluído", workouts.runningRestEnd(sessionId))

        val again = resting("Outro")
        workouts.discard(again.sessionId)
        assertNull("descartado", workouts.runningRestEnd(again.sessionId))
    }
}
