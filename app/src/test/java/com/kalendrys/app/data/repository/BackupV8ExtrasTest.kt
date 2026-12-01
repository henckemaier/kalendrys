package com.kalendrys.app.data.repository

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.Routine
import com.kalendrys.app.data.local.entity.SavedExercise
import com.kalendrys.app.data.local.entity.WorkoutSession
import com.kalendrys.app.data.local.entity.WorkoutSet
import com.kalendrys.app.data.settings.SettingsRepository
import com.kalendrys.app.domain.RoutineKind
import com.kalendrys.app.testutil.TEST_CREATED_AT
import java.io.File
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Casos extras do backup versão 8 (v1.12.0, ADR-0004 4.1 e 5.1), além do [BackupV8Test]: arquivo
 * com mais de uma sessão em andamento, ida e volta repetida, arrays ausentes ou só pela metade,
 * guia com espaços, e arquivo quebrado (campo obrigatório ausente, sessão repetida) que tem de
 * falhar SEM tocar nos dados do aparelho.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BackupV8ExtrasTest {

    private lateinit var context: Context
    private lateinit var sourceDb: AppDatabase
    private lateinit var destDb: AppDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        sourceDb = db()
        destDb = db()
    }

    @After
    fun tearDown() {
        sourceDb.close()
        destDb.close()
    }

    private fun db() = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()

    private fun backup(db: AppDatabase, name: String) = BackupManager(
        db,
        context.contentResolver,
        SettingsRepository(PreferenceDataStoreFactory.create { File(context.cacheDir, "v8x-$name-${System.nanoTime()}.preferences_pb") }),
        clock = SystemAppClock,
    )

    private val routine = Routine(id = 1, title = "Força", startMinute = 420, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT)
    private val supino = ExerciseItem(id = 10, routineId = 1, name = "Supino", sets = 3, reps = 10, load = "20kg", restSeconds = 90, position = 0, createdAt = 5, guide = "Guia")
    private val prancha = SavedExercise(id = 3, name = "Prancha", sets = 3, reps = 1, restSeconds = 30, createdAt = 7, guide = "Corpo reto.")

    private fun set(id: Long, sessionId: Long, number: Int, doneAt: Long, exerciseId: Long = 10) = WorkoutSet(
        id = id, sessionId = sessionId, exerciseId = exerciseId, setNumber = number, doneAt = doneAt, exerciseName = "Supino", reps = 10, load = "20kg",
    )

    private suspend fun seedSource() {
        sourceDb.routineDao().insertAll(listOf(routine))
        sourceDb.exerciseItemDao().insertAll(listOf(supino))
        sourceDb.savedExerciseDao().insertAll(listOf(prancha))
        sourceDb.workoutDao().insertAllSessions(listOf(WorkoutSession(id = 1, routineId = 1, routineName = "Força", startedAt = 1_000, finishedAt = 2_000)))
        sourceDb.workoutDao().insertAllSets(listOf(set(1, 1, 1, 1_100), set(2, 1, 2, 1_300)))
    }

    /** O que o aparelho tinha antes do restauro, para provar que um arquivo recusado não mexe em nada. */
    private suspend fun seedDevice() {
        destDb.routineDao().insertAll(listOf(routine.copy(title = "Do aparelho")))
        destDb.exerciseItemDao().insertAll(listOf(supino.copy(guide = "Do aparelho")))
        destDb.savedExerciseDao().insertAll(listOf(prancha.copy(guide = "Do aparelho")))
        destDb.workoutDao().insertAllSessions(listOf(WorkoutSession(id = 50, routineId = 1, routineName = "Do aparelho", startedAt = 1)))
        destDb.workoutDao().insertAllSets(listOf(set(60, 50, 1, 2)))
    }

    private suspend fun deviceState(): List<Any> = listOf(
        destDb.routineDao().all(), destDb.exerciseItemDao().all(), destDb.savedExerciseDao().all(),
        destDb.workoutDao().allSessions(), destDb.workoutDao().allSets(),
    )

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    @Test
    fun `duas sessoes em andamento com series voltam as duas encerradas, cada uma na sua ultima serie`() = runTest {
        sourceDb.workoutDao().insertAllSessions(
            listOf(
                WorkoutSession(id = 5, routineId = 1, routineName = "Força", startedAt = 1_000, restExerciseId = 10, restEndsAt = 9_999),
                WorkoutSession(id = 6, routineId = 2, routineName = "Pernas", startedAt = 5_000),
                WorkoutSession(id = 7, routineId = 3, routineName = "Vazia", startedAt = 6_000),
            ),
        )
        sourceDb.workoutDao().insertAllSets(listOf(set(1, 5, 1, 1_100), set(2, 5, 2, 1_900), set(3, 6, 1, 5_500)))

        val stats = backup(destDb, "dest-two").restore(backup(sourceDb, "src-two").serialize().first)

        assertEquals(listOf(5L to 1_900L, 6L to 5_500L), destDb.workoutDao().allSessions().map { it.id to it.finishedAt })
        assertTrue(destDb.workoutDao().allSessions().all { it.restExerciseId == null && it.restEndsAt == null })
        assertNull(destDb.workoutDao().inProgress())
        assertEquals(2, stats.workoutSessions)
        assertEquals(3, stats.workoutSets)
    }

    @Test
    fun `exportar de novo o que foi restaurado e restaurar outra vez nao muda mais nada`() = runTest {
        seedSource()
        sourceDb.workoutDao().insertAllSessions(
            listOf(WorkoutSession(id = 5, routineId = 1, routineName = "Força", startedAt = 3_000, restExerciseId = 10, restEndsAt = 9_999)),
        )
        sourceDb.workoutDao().insertAllSets(listOf(set(3, 5, 1, 3_100)))
        backup(destDb, "dest-first").restore(backup(sourceDb, "src-first").serialize().first)
        val third = db()
        try {
            val (json, stats) = backup(destDb, "dest-again").serialize()

            val restored = backup(third, "third").restore(json)

            assertEquals(stats, restored)
            assertEquals(destDb.workoutDao().allSessions(), third.workoutDao().allSessions())
            assertEquals(destDb.workoutDao().allSets(), third.workoutDao().allSets())
            assertEquals(destDb.exerciseItemDao().all(), third.exerciseItemDao().all())
            assertEquals(destDb.savedExerciseDao().all(), third.savedExerciseDao().all())
            // Conferência do caso: a sessão que estava aberta já entrou fechada na primeira volta.
            assertEquals(3_100L, third.workoutDao().sessionById(5)?.finishedAt)
        } finally {
            third.close()
        }
    }

    @Test
    fun `banco sem treino exporta as duas arrays vazias e restaura sem treino`() = runTest {
        sourceDb.routineDao().insertAll(listOf(routine))
        sourceDb.exerciseItemDao().insertAll(listOf(supino))
        seedDevice()
        val (json, stats) = backup(sourceDb, "src-none").serialize()
        val root = JSONObject(json)

        assertEquals(0, root.getJSONArray("workoutSessions").length())
        assertEquals(0, root.getJSONArray("workoutSets").length())
        assertEquals(0, stats.workoutSessions + stats.workoutSets)

        backup(destDb, "dest-none").restore(json)

        assertTrue(destDb.workoutDao().allSessions().isEmpty())
        assertTrue(destDb.workoutDao().allSets().isEmpty())
        assertEquals("Guia", destDb.exerciseItemDao().all().single().guide)
    }

    @Test
    fun `series no arquivo sem a array de sessoes nao entram`() = runTest {
        seedSource()
        val root = JSONObject(backup(sourceDb, "src-nosess").serialize().first)
        root.remove("workoutSessions")

        val stats = backup(destDb, "dest-nosess").restore(root.toString())

        assertTrue(destDb.workoutDao().allSessions().isEmpty())
        assertTrue(destDb.workoutDao().allSets().isEmpty())
        assertEquals(0, stats.workoutSessions)
        assertEquals(0, stats.workoutSets)
    }

    @Test
    fun `sessoes no arquivo sem a array de series - a encerrada entra e a em andamento nao`() = runTest {
        seedSource()
        sourceDb.workoutDao().insertAllSessions(listOf(WorkoutSession(id = 5, routineId = 1, routineName = "Força", startedAt = 3_000)))
        sourceDb.workoutDao().insertAllSets(listOf(set(3, 5, 1, 3_100)))
        val root = JSONObject(backup(sourceDb, "src-nosets").serialize().first)
        root.remove("workoutSets")

        backup(destDb, "dest-nosets").restore(root.toString())

        assertEquals(listOf(1L), destDb.workoutDao().allSessions().map { it.id })
        assertTrue(destDb.workoutDao().allSets().isEmpty())
    }

    @Test
    fun `sessao em andamento so com series que nao entram nao volta, e as outras sessoes ficam`() = runTest {
        seedSource()
        sourceDb.workoutDao().insertAllSessions(listOf(WorkoutSession(id = 5, routineId = 1, routineName = "Força", startedAt = 3_000)))
        sourceDb.workoutDao().insertAllSets(listOf(set(3, 5, 1, 3_100)))
        val root = JSONObject(backup(sourceDb, "src-zero").serialize().first)
        // A única série da sessão aberta vira número 0 (arquivo adulterado).
        root.getJSONArray("workoutSets").objects().single { it.getLong("sessionId") == 5L }.put("setNumber", 0)

        backup(destDb, "dest-zero").restore(root.toString())

        assertEquals(listOf(1L), destDb.workoutDao().allSessions().map { it.id })
        assertEquals(listOf(1L, 2L), destDb.workoutDao().allSets().map { it.id })
    }

    @Test
    fun `guia com espacos em volta entra aparado, no exercicio e no salvo, e o de dentro fica`() = runTest {
        seedSource()
        val root = JSONObject(backup(sourceDb, "src-trim").serialize().first)
        root.getJSONArray("exerciseItems").getJSONObject(0).put("guide", "  \n Desça devagar.\n  Suba rápido. \n")
        root.getJSONArray("savedExercises").getJSONObject(0).put("guide", "   ")

        backup(destDb, "dest-trim").restore(root.toString())

        assertEquals("Desça devagar.\n  Suba rápido.", destDb.exerciseItemDao().all().single().guide)
        assertEquals("", destDb.savedExerciseDao().all().single().guide)
    }

    @Test
    fun `sessao sem campo obrigatorio no arquivo - o restauro falha sem tocar nos dados`() = runTest {
        seedSource()
        seedDevice()
        val before = deviceState()
        val root = JSONObject(backup(sourceDb, "src-broken").serialize().first)
        root.getJSONArray("workoutSessions").getJSONObject(0).remove("startedAt")

        val error = runCatching { backup(destDb, "dest-broken").restore(root.toString()) }.exceptionOrNull()

        assertNotNull("arquivo quebrado não pode restaurar pela metade", error)
        assertEquals(before, deviceState())
    }

    @Test
    fun `serie sem campo obrigatorio no arquivo - o restauro falha sem tocar nos dados`() = runTest {
        seedSource()
        seedDevice()
        val before = deviceState()
        val root = JSONObject(backup(sourceDb, "src-broken-set").serialize().first)
        root.getJSONArray("workoutSets").getJSONObject(1).remove("setNumber")

        val error = runCatching { backup(destDb, "dest-broken-set").restore(root.toString()) }.exceptionOrNull()

        assertNotNull("arquivo quebrado não pode restaurar pela metade", error)
        assertEquals(before, deviceState())
    }

    @Test
    fun `duas sessoes com o mesmo id no arquivo - o restauro falha inteiro e os dados do aparelho ficam`() = runTest {
        seedSource()
        seedDevice()
        val before = deviceState()
        val root = JSONObject(backup(sourceDb, "src-dup").serialize().first)
        val sessions = root.getJSONArray("workoutSessions")
        sessions.put(JSONObject(sessions.getJSONObject(0).toString()).put("routineName", "Repetida"))

        val error = runCatching { backup(destDb, "dest-dup").restore(root.toString()) }.exceptionOrNull()

        // A transação do restauro desfaz tudo: nem as tabelas já limpas ficam vazias.
        // Desde o 8c0907b (O3 da W1) a falha sobe como IOException, que a tela trata como "falhou".
        assertTrue("esperava IOException, veio $error", error is IOException)
        assertEquals(before, deviceState())
    }
}
