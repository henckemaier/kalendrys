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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Backup versão 8 (v1.12.0, ADR-0004 4.1 e 5.1): guias, sessões e séries vão e voltam; backup ≤ 7
 * restaura sem sessões e com guias vazios; sessão em andamento no arquivo volta encerrada (com séries)
 * ou não volta (sem séries); versão futura é recusada sem tocar nos dados.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BackupV8Test {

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
        SettingsRepository(PreferenceDataStoreFactory.create { File(context.cacheDir, "v8-$name-${System.nanoTime()}.preferences_pb") }),
        clock = SystemAppClock,
    )

    private val routine = Routine(id = 1, title = "Força", startMinute = 420, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT)
    private val supino = ExerciseItem(
        id = 10, routineId = 1, name = "Supino", sets = 3, reps = 10, load = "20kg", restSeconds = 90,
        position = 0, createdAt = 5, guide = "Escápulas presas.\nDesça devagar.",
    )
    private val remada = ExerciseItem(id = 11, routineId = 1, name = "Remada", sets = 2, reps = 8, position = 1, createdAt = 6)
    private val prancha = SavedExercise(id = 3, name = "Prancha", sets = 3, reps = 1, restSeconds = 30, createdAt = 7, guide = "Corpo reto.")

    private fun set(id: Long, sessionId: Long, exerciseId: Long, number: Int, doneAt: Long) = WorkoutSet(
        id = id, sessionId = sessionId, exerciseId = exerciseId, setNumber = number, doneAt = doneAt,
        exerciseName = if (exerciseId == 10L) "Supino" else "Remada", reps = 10, load = if (exerciseId == 10L) "20kg" else null,
    )

    private suspend fun seedSource() {
        sourceDb.routineDao().insertAll(listOf(routine))
        sourceDb.exerciseItemDao().insertAll(listOf(supino, remada))
        sourceDb.savedExerciseDao().insertAll(listOf(prancha))
        sourceDb.workoutDao().insertAllSessions(
            listOf(
                WorkoutSession(id = 1, routineId = 1, routineName = "Força", startedAt = 1_000, finishedAt = 2_000),
                // Rotina já apagada: a sessão fica no histórico com o nome copiado.
                WorkoutSession(id = 2, routineId = 77, routineName = "Antiga", startedAt = 3_000, finishedAt = 4_000),
            ),
        )
        sourceDb.workoutDao().insertAllSets(
            listOf(set(1, 1, 10, 1, 1_100), set(2, 1, 10, 2, 1_300), set(3, 1, 11, 1, 1_500), set(4, 2, 99, 1, 3_500)),
        )
    }

    @Test
    fun `ida e volta do backup 8 devolve os mesmos guias, sessoes e series`() = runTest {
        seedSource()
        val (json, stats) = backup(sourceDb, "src").serialize()
        val root = JSONObject(json)
        assertEquals(9, root.getInt("schemaVersion"))
        assertEquals(14, root.getInt("databaseVersion"))
        assertEquals(2, stats.workoutSessions)
        assertEquals(4, stats.workoutSets)

        val restored = backup(destDb, "dest").restore(json)

        assertEquals(stats, restored)
        assertEquals(sourceDb.exerciseItemDao().all(), destDb.exerciseItemDao().all())
        assertEquals(sourceDb.savedExerciseDao().all(), destDb.savedExerciseDao().all())
        assertEquals(sourceDb.workoutDao().allSessions(), destDb.workoutDao().allSessions())
        assertEquals(sourceDb.workoutDao().allSets(), destDb.workoutDao().allSets())
        // Conferência do caso: o guia com quebra de linha passou inteiro.
        assertEquals("Escápulas presas.\nDesça devagar.", destDb.exerciseItemDao().all().first { it.id == 10L }.guide)
        assertEquals("Corpo reto.", destDb.savedExerciseDao().all().single().guide)
    }

    @Test
    fun `restaurar substitui as sessoes e series que ja havia`() = runTest {
        seedSource()
        val (json, _) = backup(sourceDb, "src-sub").serialize()
        destDb.workoutDao().insertAllSessions(listOf(WorkoutSession(id = 50, routineId = 1, routineName = "Velha", startedAt = 1)))
        destDb.workoutDao().insertAllSets(listOf(set(60, 50, 10, 1, 2)))

        backup(destDb, "dest-sub").restore(json)

        assertEquals(listOf(1L, 2L), destDb.workoutDao().allSessions().map { it.id })
        assertEquals(listOf(1L, 2L, 3L, 4L), destDb.workoutDao().allSets().map { it.id })
    }

    @Test
    fun `backup 7 restaura sem sessoes e com guias vazios, apagando o treino que havia`() = runTest {
        seedSource()
        destDb.workoutDao().insertAllSessions(listOf(WorkoutSession(id = 50, routineId = 1, routineName = "Velha", startedAt = 1, finishedAt = 2)))
        destDb.workoutDao().insertAllSets(listOf(set(60, 50, 10, 1, 2)))
        val v7 = v7Of(backup(sourceDb, "src-7").serialize().first)

        val stats = backup(destDb, "dest-7").restore(v7)

        assertEquals(0, stats.workoutSessions)
        assertEquals(0, stats.workoutSets)
        assertTrue(destDb.workoutDao().allSessions().isEmpty())
        assertTrue(destDb.workoutDao().allSets().isEmpty())
        assertEquals(listOf("", ""), destDb.exerciseItemDao().all().map { it.guide })
        assertEquals(listOf(""), destDb.savedExerciseDao().all().map { it.guide })
        // O resto passa como sempre.
        assertEquals(sourceDb.exerciseItemDao().all().map { it.copy(guide = "") }, destDb.exerciseItemDao().all())
        assertEquals(sourceDb.savedExerciseDao().all().map { it.copy(guide = "") }, destDb.savedExerciseDao().all())
    }

    @Test
    fun `sessao em andamento com series volta encerrada no instante da ultima serie e sem descanso`() = runTest {
        sourceDb.workoutDao().insertAllSessions(
            listOf(WorkoutSession(id = 5, routineId = 1, routineName = "Força", startedAt = 1_000, restExerciseId = 10, restEndsAt = 9_999)),
        )
        // A última série feita (maior doneAt) não é a de maior id nem a de maior número.
        sourceDb.workoutDao().insertAllSets(listOf(set(1, 5, 10, 1, 1_100), set(2, 5, 11, 1, 1_700), set(3, 5, 10, 2, 1_400)))
        val (json, _) = backup(sourceDb, "src-open").serialize()

        backup(destDb, "dest-open").restore(json)

        val session = destDb.workoutDao().allSessions().single()
        assertEquals(1_700L, session.finishedAt)
        assertNull(session.restExerciseId)
        assertNull(session.restEndsAt)
        assertEquals(1_000L, session.startedAt)
        assertNull("nenhum treino em andamento no aparelho novo", destDb.workoutDao().inProgress())
        assertEquals(listOf(1L, 2L, 3L), destDb.workoutDao().allSets().map { it.id })
    }

    @Test
    fun `sessao em andamento sem series nao volta`() = runTest {
        sourceDb.workoutDao().insertAllSessions(
            listOf(
                WorkoutSession(id = 5, routineId = 1, routineName = "Força", startedAt = 1_000, restExerciseId = 10, restEndsAt = 9_999),
                WorkoutSession(id = 6, routineId = 1, routineName = "Força", startedAt = 100, finishedAt = 200),
            ),
        )
        sourceDb.workoutDao().insertAllSets(listOf(set(1, 6, 10, 1, 150)))
        val (json, _) = backup(sourceDb, "src-empty").serialize()

        val stats = backup(destDb, "dest-empty").restore(json)

        assertEquals(listOf(6L), destDb.workoutDao().allSessions().map { it.id })
        assertEquals(1, stats.workoutSessions)
        assertNull(destDb.workoutDao().inProgress())
    }

    @Test
    fun `serie sem sessao, com numero invalido ou repetida nao entra e nao derruba o restauro`() = runTest {
        seedSource()
        val root = JSONObject(backup(sourceDb, "src-bad").serialize().first)
        val sets = root.getJSONArray("workoutSets")
        sets.put(JSONObject().put("id", 90).put("sessionId", 404).put("exerciseId", 10).put("setNumber", 1).put("doneAt", 1).put("exerciseName", "Órfã").put("reps", 1).put("load", JSONObject.NULL))
        sets.put(JSONObject().put("id", 91).put("sessionId", 1).put("exerciseId", 10).put("setNumber", 0).put("doneAt", 1).put("exerciseName", "Zero").put("reps", 1).put("load", JSONObject.NULL))
        sets.put(JSONObject().put("id", 92).put("sessionId", 1).put("exerciseId", 10).put("setNumber", 1).put("doneAt", 1).put("exerciseName", "Repetida").put("reps", 1).put("load", JSONObject.NULL))

        backup(destDb, "dest-bad").restore(root.toString())

        assertEquals(listOf(1L, 2L, 3L, 4L), destDb.workoutDao().allSets().map { it.id })
    }

    @Test
    fun `backup de versao 10 e recusado sem tocar nos dados`() = runTest {
        seedSource()
        destDb.routineDao().insertAll(listOf(routine.copy(title = "Do aparelho")))
        destDb.exerciseItemDao().insertAll(listOf(supino.copy(guide = "Do aparelho")))
        destDb.workoutDao().insertAllSessions(listOf(WorkoutSession(id = 50, routineId = 1, routineName = "Do aparelho", startedAt = 1)))
        destDb.workoutDao().insertAllSets(listOf(set(60, 50, 10, 1, 2)))
        val before = listOf(
            destDb.routineDao().all(), destDb.exerciseItemDao().all(), destDb.workoutDao().allSessions(), destDb.workoutDao().allSets(),
        )
        val v10 = JSONObject(backup(sourceDb, "src-10").serialize().first).put("schemaVersion", 10).toString()

        val error = runCatching { backup(destDb, "dest-10").restore(v10) }.exceptionOrNull()

        assertTrue(error is IOException)
        assertEquals(
            before,
            listOf(destDb.routineDao().all(), destDb.exerciseItemDao().all(), destDb.workoutDao().allSessions(), destDb.workoutDao().allSets()),
        )
    }

    @Test
    fun `backup 8 sem a chave guide num exercicio restaura com guia vazio`() = runTest {
        seedSource()
        val root = JSONObject(backup(sourceDb, "src-noguide").serialize().first)
        val items = root.getJSONArray("exerciseItems")
        val supinoJson = (0 until items.length()).map { items.getJSONObject(it) }.single { it.getLong("id") == 10L }
        supinoJson.remove("guide")

        backup(destDb, "dest-noguide").restore(root.toString())

        assertEquals("", destDb.exerciseItemDao().all().single { it.id == 10L }.guide)
        assertFalse(destDb.savedExerciseDao().all().single().guide.isEmpty())
    }

    @Test
    fun `guia nulo no arquivo editado a mao restaura sem guia, e nao como o texto null (O1)`() = runTest {
        seedSource()
        val root = JSONObject(backup(sourceDb, "src-null").serialize().first)
        val items = root.getJSONArray("exerciseItems")
        (0 until items.length()).forEach { items.getJSONObject(it).put("guide", JSONObject.NULL) }
        root.getJSONArray("savedExercises").getJSONObject(0).put("guide", JSONObject.NULL)

        backup(destDb, "dest-null").restore(root.toString())

        assertEquals(listOf("", ""), destDb.exerciseItemDao().all().map { it.guide })
        assertEquals(listOf(""), destDb.savedExerciseDao().all().map { it.guide })
    }

    @Test
    fun `sessao encerrada com descanso no arquivo volta sem descanso (A1)`() = runTest {
        sourceDb.workoutDao().insertAllSessions(
            listOf(WorkoutSession(id = 7, routineId = 1, routineName = "Força", startedAt = 100, finishedAt = 900, restExerciseId = 10, restEndsAt = 950)),
        )
        sourceDb.workoutDao().insertAllSets(listOf(set(1, 7, 10, 1, 800)))
        val (json, _) = backup(sourceDb, "src-rest").serialize()

        backup(destDb, "dest-rest").restore(json)

        val session = destDb.workoutDao().allSessions().single()
        assertEquals(900L, session.finishedAt)
        assertNull(session.restExerciseId)
        assertNull(session.restEndsAt)
    }

    // --- Achados do Lince na W1 (backup adulterado) ------------------------------------------------

    @Test
    fun `O1 - a contagem de series e a do que entrou, nao a do arquivo`() = runTest {
        seedSource()
        val root = JSONObject(backup(sourceDb, "src-o1").serialize().first)
        // Mesma série (sessão 1, exercício 10, nº 1) com outro id, e outra série com id já usado.
        root.getJSONArray("workoutSets")
            .put(JSONObject().put("id", 70).put("sessionId", 1).put("exerciseId", 10).put("setNumber", 1).put("doneAt", 1).put("exerciseName", "Repetida").put("reps", 1).put("load", JSONObject.NULL))
            .put(JSONObject().put("id", 1).put("sessionId", 1).put("exerciseId", 11).put("setNumber", 2).put("doneAt", 1).put("exerciseName", "Id usado").put("reps", 1).put("load", JSONObject.NULL))

        val stats = backup(destDb, "dest-o1").restore(root.toString())

        assertEquals(4, destDb.workoutDao().allSets().size)
        assertEquals(4, stats.workoutSets)
    }

    @Test
    fun `O3 - id repetido em qualquer tabela vira falha tratada e nao toca nos dados`() = runTest {
        seedSource()
        destDb.routineDao().insertAll(listOf(routine.copy(title = "Do aparelho")))
        destDb.workoutDao().insertAllSessions(listOf(WorkoutSession(id = 50, routineId = 1, routineName = "Do aparelho", startedAt = 1)))
        val before = destDb.routineDao().all() to destDb.workoutDao().allSessions()
        val json = backup(sourceDb, "src-o3").serialize().first

        val duplicated = listOf(
            // Duas sessões com o mesmo id.
            JSONObject(json).also { r -> r.getJSONArray("workoutSessions").put(JSONObject(r.getJSONArray("workoutSessions").getJSONObject(0).toString())) },
            // Duas rotinas com o mesmo id.
            JSONObject(json).also { r -> r.getJSONArray("routines").put(JSONObject(r.getJSONArray("routines").getJSONObject(0).toString())) },
        )
        for (root in duplicated) {
            val error = runCatching { backup(destDb, "dest-o3").restore(root.toString()) }.exceptionOrNull()

            assertTrue("falha tratada como IOException (a tela mostra 'falhou'): $error", error is IOException)
            assertEquals(before, destDb.routineDao().all() to destDb.workoutDao().allSessions())
        }
    }

    @Test
    fun `O4 - nome nulo da sessao e da serie restaura vazio, nao como o texto null`() = runTest {
        seedSource()
        val root = JSONObject(backup(sourceDb, "src-o4").serialize().first)
        root.getJSONArray("workoutSessions").getJSONObject(0).put("routineName", JSONObject.NULL)
        root.getJSONArray("workoutSets").getJSONObject(0).put("exerciseName", JSONObject.NULL)

        backup(destDb, "dest-o4").restore(root.toString())

        assertEquals("", destDb.workoutDao().allSessions().first { it.id == 1L }.routineName)
        assertEquals("", destDb.workoutDao().allSets().first { it.id == 1L }.exerciseName)
    }

    /** O mesmo arquivo como a v1.10.0/v1.11.0 o exportaria: schema 7, sem guia nem treino. */
    private fun v7Of(json: String): String {
        val root = JSONObject(json).put("schemaVersion", 7).put("databaseVersion", 12)
        root.remove("workoutSessions")
        root.remove("workoutSets")
        listOf("exerciseItems", "savedExercises").forEach { key ->
            val array: JSONArray = root.getJSONArray(key)
            (0 until array.length()).forEach { array.getJSONObject(it).remove("guide") }
        }
        return root.toString()
    }
}
