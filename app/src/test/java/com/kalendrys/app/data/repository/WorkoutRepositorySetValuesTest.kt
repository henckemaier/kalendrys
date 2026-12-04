package com.kalendrys.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.Routine
import com.kalendrys.app.data.settings.SettingsRepository
import com.kalendrys.app.domain.RoutineKind
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.kalendrys.app.domain.SetValues
import com.kalendrys.app.testutil.FakeAppClock
import com.kalendrys.app.testutil.FakeRoutineAlarms
import com.kalendrys.app.testutil.FakeRoutineNotifications
import com.kalendrys.app.testutil.InMemoryRoutineCatchUpMark
import com.kalendrys.app.testutil.TEST_CREATED_AT
import java.io.File
import java.time.Duration
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * O repositório do treino na T1 das páginas (v1.13.0, ADR-0005 14.8): marcar com valores informados ou com
 * os de partida (P87), corrigir série feita (P85) e as séries do último treino concluído.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WorkoutRepositorySetValuesTest {

    private lateinit var db: AppDatabase
    private lateinit var workouts: WorkoutRepository
    private val clock = FakeAppClock.at(LocalDateTime.of(2026, 12, 2, 10, 0))

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val routines = RoutineRepository(
            db.routineDao(),
            db.routineCompletionDao(),
            db.routineOverrideDao(),
            FakeRoutineAlarms(context) { clock.zone() },
            FakeRoutineNotifications(context),
            InMemoryRoutineCatchUpMark(),
            clock = clock,
        )
        workouts = WorkoutRepository(db, routines, clock)
    }

    @After
    fun tearDown() = db.close()

    private suspend fun routine(): Long = db.routineDao().insert(
        Routine(title = "Força", startMinute = 6 * 60, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT),
    )

    private suspend fun exercise(routineId: Long, sets: Int = 3, load: String? = "20 kg", position: Int = 0): Long =
        db.exerciseItemDao().insert(
            ExerciseItem(
                routineId = routineId, name = "Supino $position", sets = sets, reps = 10, load = load, restSeconds = 60,
                position = position, createdAt = TEST_CREATED_AT,
            ),
        )

    private suspend fun setsOf(sessionId: Long) = db.workoutDao().setsOf(sessionId)

    /** Um treino concluído da rotina com os [values] em cada série, na ordem; devolve a sessão. */
    private suspend fun finishedWith(routineId: Long, exerciseId: Long, vararg values: SetValues): Long {
        val id = workouts.start(routineId)!!.session.id
        values.forEachIndexed { i, v -> assertTrue(workouts.markSet(id, exerciseId, i + 1, v)) }
        clock.advanceBy(Duration.ofMinutes(1))
        assertTrue(workouts.finish(id) != null)
        clock.advanceBy(Duration.ofMinutes(1))
        return id
    }

    // --- Marcar (R1) ---------------------------------------------------------------------------------

    @Test
    fun `marcar com valores grava os informados, normalizados`() = runBlocking {
        val routineId = routine()
        val exerciseId = exercise(routineId)
        val id = workouts.start(routineId)!!.session.id

        assertTrue(workouts.markSet(id, exerciseId, 1, SetValues(12, "  22,5 kg ")))
        assertTrue(workouts.markSet(id, exerciseId, 2, SetValues(0, "   ")))

        val sets = setsOf(id)
        assertEquals(listOf(12, 1), sets.map { it.reps })
        assertEquals(listOf("22,5 kg", null), sets.map { it.load })
    }

    @Test
    fun `marcar sem valores e sem treino anterior grava os da rotina`() = runBlocking {
        val routineId = routine()
        val exerciseId = exercise(routineId)
        val id = workouts.start(routineId)!!.session.id

        assertTrue(workouts.markSet(id, exerciseId, 1))

        val set = setsOf(id).single()
        assertEquals(10, set.reps)
        assertEquals("20 kg", set.load)
    }

    @Test
    fun `marcar sem valores com treino anterior grava o peso da mesma serie la e as repeticoes da rotina`() = runBlocking {
        val routineId = routine()
        val exerciseId = exercise(routineId)
        finishedWith(routineId, exerciseId, SetValues(8, "22 kg"), SetValues(7, "24 kg"))
        val id = workouts.start(routineId)!!.session.id

        assertTrue(workouts.markSet(id, exerciseId, 1))
        assertTrue(workouts.markSet(id, exerciseId, 2))
        // Lá houve só duas séries: a terceira parte do peso da última feita.
        assertTrue(workouts.markSet(id, exerciseId, 3))

        val sets = setsOf(id)
        assertEquals(listOf(10, 10, 10), sets.map { it.reps })
        assertEquals(listOf("22 kg", "24 kg", "24 kg"), sets.map { it.load })
    }

    @Test
    fun `a partida vem do ULTIMO treino concluido, nao do em andamento nem de um mais antigo`() = runBlocking {
        val routineId = routine()
        val exerciseId = exercise(routineId, sets = 1)
        finishedWith(routineId, exerciseId, SetValues(10, "18 kg"))
        val latest = finishedWith(routineId, exerciseId, SetValues(10, "21 kg"))

        assertEquals(listOf("21 kg"), workouts.lastFinishedSets(routineId).map { it.load })
        assertEquals(setOf(latest), workouts.lastFinishedSets(routineId).map { it.sessionId }.toSet())
        val id = workouts.start(routineId)!!.session.id
        assertTrue(workouts.markSet(id, exerciseId, 1))
        assertEquals("21 kg", setsOf(id).single().load)
    }

    @Test
    fun `sem treino concluido, as series do ultimo treino sao vazias`() = runBlocking {
        val routineId = routine()
        val exerciseId = exercise(routineId)
        val id = workouts.start(routineId)!!.session.id
        workouts.markSet(id, exerciseId, 1)

        assertTrue(workouts.lastFinishedSets(routineId).isEmpty())
    }

    @Test
    fun `dois toques na mesma serie com valores diferentes gravam um registro, o primeiro`() = runBlocking {
        val routineId = routine()
        val exerciseId = exercise(routineId)
        val id = workouts.start(routineId)!!.session.id

        val results = listOf(SetValues(11, "30 kg"), SetValues(5, "10 kg")).map { v ->
            async(Dispatchers.IO) { workouts.markSet(id, exerciseId, 1, v) }
        }.awaitAll()

        assertEquals(1, results.count { it })
        val set = setsOf(id).single()
        assertTrue(set.reps to set.load in setOf(11 to "30 kg", 5 to "10 kg"))
    }

    // --- Corrigir (R2) -------------------------------------------------------------------------------

    @Test
    fun `corrigir troca so repeticoes e peso - hora da serie, descanso e outras series iguais`() = runBlocking {
        val routineId = routine()
        val exerciseId = exercise(routineId)
        val id = workouts.start(routineId)!!.session.id
        workouts.markSet(id, exerciseId, 1, SetValues(10, "20 kg"))
        clock.advanceBy(Duration.ofSeconds(30))
        workouts.markSet(id, exerciseId, 2, SetValues(10, "20 kg"))
        val before = setsOf(id)
        val sessionBefore = db.workoutDao().sessionById(id)!!
        clock.advanceBy(Duration.ofSeconds(5))

        assertTrue(workouts.correctSet(id, exerciseId, 1, SetValues(8, " 22,5 kg ")))

        val after = setsOf(id)
        assertEquals(before[0].copy(reps = 8, load = "22,5 kg"), after[0])
        assertEquals(before[1], after[1])
        assertEquals(sessionBefore, db.workoutDao().sessionById(id))
    }

    @Test
    fun `corrigir recusa treino concluido, inexistente e serie que nao existe`() = runBlocking {
        val routineId = routine()
        val exerciseId = exercise(routineId)
        val done = finishedWith(routineId, exerciseId, SetValues(10, "20 kg"))

        assertFalse(workouts.correctSet(done, exerciseId, 1, SetValues(5, "1 kg")))
        assertEquals("20 kg", setsOf(done).single().load)
        assertFalse(workouts.correctSet(12345, exerciseId, 1, SetValues(5, "1 kg")))
        val id = workouts.start(routineId)!!.session.id
        assertFalse(workouts.correctSet(id, exerciseId, 1, SetValues(5, "1 kg")))
        workouts.markSet(id, exerciseId, 1)
        assertFalse(workouts.correctSet(id, exerciseId, 2, SetValues(5, "1 kg")))
        assertFalse(workouts.correctSet(id, exerciseId + 100, 1, SetValues(5, "1 kg")))
    }

    @Test
    fun `corrigida, a serie fica corrigida depois de concluir o treino e no backup exportado`() = runBlocking {
        val routineId = routine()
        val exerciseId = exercise(routineId, sets = 1)
        val id = workouts.start(routineId)!!.session.id
        workouts.markSet(id, exerciseId, 1, SetValues(10, "20 kg"))
        assertTrue(workouts.correctSet(id, exerciseId, 1, SetValues(9, "27,5 kg")))
        assertTrue(workouts.finish(id) != null)

        assertEquals(9 to "27,5 kg", setsOf(id).single().let { it.reps to it.load })
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsRepository(
            PreferenceDataStoreFactory.create { File(context.cacheDir, "t1-backup-${System.nanoTime()}.preferences_pb") },
        )
        val json = BackupManager(db, context.contentResolver, settings, clock = SystemAppClock).serialize().first
        assertTrue("backup sem a série corrigida", "27,5 kg" in json)
    }
}
