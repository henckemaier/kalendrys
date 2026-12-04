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
import com.kalendrys.app.data.local.entity.WorkoutSetDraft
import com.kalendrys.app.data.settings.SettingsRepository
import com.kalendrys.app.domain.RoutineKind
import com.kalendrys.app.domain.guide.GuideMatch
import com.kalendrys.app.testutil.TEST_CREATED_AT
import java.io.File
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Backup versão 9 (v1.13.0, ADR-0005 14.15, B4): a chave do catálogo do guia ilustrado (`catalogKey`) nos
 * exercícios da rotina e nos salvos vai e volta (escolhida, o reservado, nula e desconhecida). Só é lida de
 * arquivo 9 ou mais: o 8 (e o 8 com o campo posto à mão) dá nula. Valor aceito na leitura: o reservado, ou o
 * formato da chave com até 64 caracteres; o resto, vazio inclusive (14.20), vira nulo. O arquivo 10 é
 * recusado sem tocar nos dados.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BackupV9Test {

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
        SettingsRepository(PreferenceDataStoreFactory.create { File(context.cacheDir, "v9-$name-${System.nanoTime()}.preferences_pb") }),
        clock = SystemAppClock,
    )

    private val routine = Routine(id = 1, title = "Pernas", startMinute = 420, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT)

    private fun item(id: Long, key: String?) =
        ExerciseItem(id = id, routineId = 1, name = "E$id", sets = 3, reps = 10, position = id.toInt(), createdAt = 5, catalogKey = key)

    private fun saved(id: Long, key: String?) = SavedExercise(id = id, name = "S$id", sets = 3, reps = 10, createdAt = 6, catalogKey = key)

    private suspend fun seed(keys: List<String?>) {
        sourceDb.routineDao().insertAll(listOf(routine))
        sourceDb.exerciseItemDao().insertAll(keys.mapIndexed { i, k -> item(10L + i, k) })
        sourceDb.savedExerciseDao().insertAll(keys.mapIndexed { i, k -> saved(1L + i, k) })
    }

    /** O backup de [sourceDb] com os exercícios e salvos trocados: cada um com o valor de [raw] em catalogKey. */
    private suspend fun withRawKeys(version: Int, raw: List<Any?>): String {
        seed(raw.map { null })
        val root = JSONObject(backup(sourceDb, "src-raw").serialize().first).put("schemaVersion", version)
        for (array in listOf("exerciseItems", "savedExercises")) {
            val items = root.getJSONArray(array)
            for (i in 0 until items.length()) {
                val value = raw[i]
                if (value == ABSENT) items.getJSONObject(i).remove("catalogKey") else items.getJSONObject(i).put("catalogKey", value ?: JSONObject.NULL)
            }
        }
        return root.toString()
    }

    @Test
    fun `ida e volta do backup 9 com chave escolhida, reservada, nula e desconhecida`() = runTest {
        val keys = listOf("cadeira_extensora", GuideMatch.NO_ILLUSTRATION, null, "agachamento_sumo")
        seed(keys)
        val (json, stats) = backup(sourceDb, "src").serialize()
        val root = JSONObject(json)
        assertEquals(9, root.getInt("schemaVersion"))
        assertEquals(14, root.getInt("databaseVersion"))

        val restored = backup(destDb, "dest").restore(json)

        assertEquals(stats, restored)
        assertEquals(sourceDb.exerciseItemDao().all(), destDb.exerciseItemDao().all())
        assertEquals(sourceDb.savedExerciseDao().all(), destDb.savedExerciseDao().all())
        assertEquals(keys, destDb.exerciseItemDao().all().map { it.catalogKey })
        assertEquals(keys, destDb.savedExerciseDao().all().map { it.catalogKey })
    }

    @Test
    fun `ajustes das series por fazer nao vao no backup e restaurar esvazia a tabela (14_35)`() = runTest {
        seed(listOf(null))
        sourceDb.workoutDao().upsertDraft(WorkoutSetDraft(sessionId = 1, exerciseId = 10, setNumber = 2, reps = 12, load = "22,5 kg"))
        val (json, _) = backup(sourceDb, "src-draft").serialize()
        assertEquals(9, JSONObject(json).getInt("schemaVersion"))
        assertTrue("o ajuste não vai no arquivo", "22,5 kg" !in json && "draft" !in json.lowercase())

        destDb.workoutDao().upsertDraft(WorkoutSetDraft(sessionId = 7, exerciseId = 70, setNumber = 1, reps = 5, load = null))
        backup(destDb, "dest-draft").restore(json)
        assertTrue("restaurar esvazia a tabela", destDb.workoutDao().draftsOf(7).isEmpty() && destDb.workoutDao().draftsOf(1).isEmpty())
    }

    @Test
    fun `backup 8 restaura com a chave nula`() = runTest {
        val json = withRawKeys(8, listOf(ABSENT, ABSENT))
        backup(destDb, "dest-8").restore(json)
        assertEquals(listOf<String?>(null, null), destDb.exerciseItemDao().all().map { it.catalogKey })
        assertEquals(listOf<String?>(null, null), destDb.savedExerciseDao().all().map { it.catalogKey })
    }

    @Test
    fun `backup 8 com o campo posto a mao e ignorado`() = runTest {
        val json = withRawKeys(8, listOf("cadeira_extensora", GuideMatch.NO_ILLUSTRATION))
        backup(destDb, "dest-8x").restore(json)
        assertEquals(listOf<String?>(null, null), destDb.exerciseItemDao().all().map { it.catalogKey })
        assertEquals(listOf<String?>(null, null), destDb.savedExerciseDao().all().map { it.catalogKey })
    }

    @Test
    fun `valor fora do formato, vazio, longo demais ou de outro tipo vira nulo - o reservado e o formato entram`() = runTest {
        val long = "a" + "_b".repeat(32) // 65 caracteres, no formato
        val max = "a" + "_b".repeat(31) + "c" // 64 caracteres, no formato
        val raw = listOf<Any?>("", "  ", "Cadeira Extensora", "cadeira-extensora", "--", long, 42, max, GuideMatch.NO_ILLUSTRATION, "rosca_direta", ABSENT)
        val json = withRawKeys(9, raw)
        backup(destDb, "dest-raw").restore(json)
        val expected = listOf(null, null, null, null, null, null, null, max, GuideMatch.NO_ILLUSTRATION, "rosca_direta", null)
        assertEquals(65, long.length)
        assertEquals(64, max.length)
        assertEquals(expected, destDb.exerciseItemDao().all().map { it.catalogKey })
        assertEquals(expected, destDb.savedExerciseDao().all().map { it.catalogKey })
    }

    @Test
    fun `backup de versao 10 e recusado sem tocar nos dados`() = runTest {
        seed(listOf("cadeira_extensora"))
        destDb.routineDao().insertAll(listOf(routine.copy(title = "Do aparelho")))
        destDb.exerciseItemDao().insertAll(listOf(item(50, GuideMatch.NO_ILLUSTRATION)))
        val before = destDb.exerciseItemDao().all()
        val v10 = JSONObject(backup(sourceDb, "src-10").serialize().first).put("schemaVersion", 10).toString()

        val error = runCatching { backup(destDb, "dest-10").restore(v10) }.exceptionOrNull()

        assertTrue(error is IOException)
        assertEquals(before, destDb.exerciseItemDao().all())
    }

    private companion object {
        /** Marca "campo ausente" no arquivo. */
        val ABSENT = Any()
    }
}
