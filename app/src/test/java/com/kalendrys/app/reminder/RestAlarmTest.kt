package com.kalendrys.app.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.AppLinks
import com.kalendrys.app.LaunchRequest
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/**
 * O aviso do fim do descanso com o app fora da tela (v1.12.0, ADR-0004 4.3, W4): o alarme é de
 * despertador, um só, com a sessão e o fim; o receiver lê o banco e só avisa se aquele descanso ainda é
 * o em curso; o toque abre o modo treino da sessão; cancelar tira o alarme e o aviso.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class RestAlarmTest {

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
    fun tearDown() = db.close()

    /** Treino com Supino (3 séries, 90 s), iniciado e com a série 1 marcada: descanso em curso. */
    private fun resting(): Triple<Long, Long, Long> = runBlocking {
        val routineId = db.routineDao().insert(
            Routine(title = "Força", startMinute = 420, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT),
        )
        val supino = db.exerciseItemDao().insert(
            ExerciseItem(routineId = routineId, name = "Supino", sets = 3, reps = 10, restSeconds = 90, position = 0, createdAt = 0),
        )
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.markSet(sessionId, supino, 1)
        Triple(sessionId, supino, db.workoutDao().sessionById(sessionId)!!.restEndsAt!!)
    }

    private fun restAlarm(): ShadowAlarmManager.ScheduledAlarm? =
        shadowOf(alarmManager).scheduledAlarms.singleOrNull { alarm ->
            alarm.operation?.let { shadowOf(it).savedIntent.action } == RestAlarmReceiver.ACTION_REST_END
        }

    private fun shown() = shadowOf(notificationManager).allNotifications

    @Test
    fun `agendar e despertador no fim, com a sessao e o fim no alarme, e um so`() {
        val (sessionId, _, endsAt) = resting()

        alarms.schedule(sessionId, endsAt)
        alarms.schedule(sessionId, endsAt + 30_000) // reagendar troca, não soma

        val alarm = checkNotNull(restAlarm())
        assertNotNull("despertador, como os lembretes", alarm.alarmClockInfo)
        assertEquals(endsAt + 30_000, alarm.triggerAtTime)
        val intent = shadowOf(checkNotNull(alarm.operation)).savedIntent
        assertEquals(sessionId, intent.getLongExtra(RestAlarmReceiver.EXTRA_SESSION_ID, -1))
        assertEquals(endsAt + 30_000, intent.getLongExtra(RestAlarmReceiver.EXTRA_ENDS_AT, -1))
    }

    @Test
    fun `cancelar tira o alarme e o aviso ja mostrado`() {
        val (sessionId, _, endsAt) = resting()
        alarms.schedule(sessionId, endsAt)
        runBlocking { RestAlarmReceiver.handle(workouts, notifications, sessionId, endsAt) }
        assertEquals(1, shown().size)

        alarms.cancel()

        assertNull(restAlarm())
        assertTrue(shown().isEmpty())
    }

    @Test
    fun `descanso ainda gravado avisa Descanso terminou, e o toque abre o modo treino da sessao`() {
        val (sessionId, _, endsAt) = resting()
        clock.advanceBy(Duration.ofSeconds(90))

        runBlocking { RestAlarmReceiver.handle(workouts, notifications, sessionId, endsAt) }

        val notification = shown().single()
        assertEquals("Descanso terminou", notification.extras.getCharSequence("android.title").toString())
        assertEquals("Próxima série de Supino · Força", notification.extras.getCharSequence("android.text").toString())
        val tap = shadowOf(notification.contentIntent).savedIntent
        assertEquals(LaunchRequest.OpenWorkoutSession(sessionId), AppLinks.parse(tap))
    }

    @Test
    fun `pulado, trocado por outro, concluido ou descartado - o alarme velho nao avisa`() {
        val (sessionId, supino, endsAt) = resting()

        runBlocking { workouts.skipRest(sessionId) }
        runBlocking { RestAlarmReceiver.handle(workouts, notifications, sessionId, endsAt) }
        assertTrue("pulado", shown().isEmpty())

        clock.advanceBy(Duration.ofSeconds(5))
        runBlocking { workouts.markSet(sessionId, supino, 2) } // outro descanso, outro fim
        runBlocking { RestAlarmReceiver.handle(workouts, notifications, sessionId, endsAt) }
        assertTrue("trocado", shown().isEmpty())

        val newEnd = runBlocking { db.workoutDao().sessionById(sessionId)!!.restEndsAt!! }
        runBlocking { workouts.finish(sessionId) }
        runBlocking { RestAlarmReceiver.handle(workouts, notifications, sessionId, newEnd) }
        assertTrue("concluído", shown().isEmpty())

        runBlocking { RestAlarmReceiver.handle(workouts, notifications, 404, newEnd) }
        assertTrue("sessão que não existe (descartada)", shown().isEmpty())
    }

    @Test
    fun `sem permissao de notificacao nao mostra nada`() {
        val (sessionId, _, endsAt) = resting()
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        runBlocking { RestAlarmReceiver.handle(workouts, notifications, sessionId, endsAt) }

        assertTrue(shown().isEmpty())
    }

    @Test
    fun `sem permissao de notificacao nao agenda o alarme (O1 da W4)`() {
        val (sessionId, _, endsAt) = resting()
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        alarms.schedule(sessionId, endsAt)

        assertNull(restAlarm())
    }

    @Test
    fun `o link do modo treino vira o pedido de abrir a sessao`() {
        assertEquals(LaunchRequest.OpenWorkoutSession(42), AppLinks.parse(AppLinks.openWorkoutSession(context, 42)))
    }
}
