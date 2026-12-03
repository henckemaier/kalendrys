package com.kalendrys.app.data.local

import android.content.Context
import android.database.Cursor
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kalendrys.app.data.repository.BackupManager
import com.kalendrys.app.data.repository.SystemAppClock
import com.kalendrys.app.data.settings.SettingsRepository
import com.kalendrys.app.testutil.AbsolutePathOpenHelperFactory
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Migração 13 → 14 (v1.13.0, ADR-0005 14.15, B4) com banco real, no molde da 12 → 13: exercícios e salvos
 * passam sem perder linha e com `catalogKey` nula; linha nova sem a coluna fica nula (sem valor padrão); o
 * esquema migrado é o de uma instalação nova (validação contra o `14.json` e comparação coluna a coluna); a
 * cadeia inteira desde a versão 1; e banco migrado e banco restaurado de um backup 8 dão o mesmo resultado.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class Migration13To14Test {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        listOf(AppDatabase.TaskDatesSpec()),
        AbsolutePathOpenHelperFactory(),
    )

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun <T> SupportSQLiteDatabase.rows(sql: String, read: (Cursor) -> T): List<T> =
        query(sql).use { c -> buildList { while (c.moveToNext()) add(read(c)) } }

    private fun Cursor.text(i: Int): String? = if (isNull(i)) null else getString(i)

    /** Banco 13 com uma rotina de exercício, três exercícios (um de rotina apagada), dois salvos e um treino. */
    private fun SupportSQLiteDatabase.seed13() {
        execSQL(
            "INSERT INTO routines (id, title, notes, icon, color, startMinute, durationMinutes, daysOfWeek, remind, createdAt, kind) " +
                "VALUES (1, 'Força', '', 'DEFAULT', 'DEFAULT', 420, 60, 127, 1, 0, 'EXERCISE')",
        )
        execSQL(
            "INSERT INTO exercise_item (id, routineId, name, sets, reps, load, restSeconds, position, createdAt, guide) " +
                "VALUES (10, 1, 'Cadeira extensora', 3, 12, '30kg', 60, 0, 5, 'Banco no furo 4.')",
        )
        execSQL(
            "INSERT INTO exercise_item (id, routineId, name, sets, reps, load, restSeconds, position, createdAt, guide) " +
                "VALUES (11, 1, 'Remada', 4, 8, NULL, NULL, 1, 6, '')",
        )
        execSQL(
            "INSERT INTO exercise_item (id, routineId, name, sets, reps, load, restSeconds, position, createdAt, guide) " +
                "VALUES (12, 99, 'Agachamento', 5, 5, 'barra', 120, 0, 7, '')",
        )
        execSQL("INSERT INTO saved_exercise (id, name, sets, reps, load, restSeconds, createdAt, guide) VALUES (1, 'Prancha', 3, 1, NULL, 30, 8, 'Corpo reto.')")
        execSQL("INSERT INTO saved_exercise (id, name, sets, reps, load, restSeconds, createdAt, guide) VALUES (2, 'Rosca direta', 3, 12, '8kg', NULL, 9, '')")
        execSQL("INSERT INTO workout_session (id, routineId, routineName, startedAt, finishedAt) VALUES (1, 1, 'Força', 100, 200)")
        execSQL("INSERT INTO workout_set (sessionId, exerciseId, setNumber, doneAt, exerciseName, reps, load) VALUES (1, 10, 1, 150, 'Cadeira extensora', 12, '30kg')")
    }

    private fun migrate(name: String): SupportSQLiteDatabase {
        helper.createDatabase(name, 13).use { it.seed13() }
        // runMigrationsAndValidate confere o resultado contra o 14.json e lança se divergir.
        return helper.runMigrationsAndValidate(name, 14, true, Migration13To14)
    }

    @Test
    fun `migra 13 para 14 sem perder linha e com a chave nula em tudo`() {
        migrate("m14-dados").use { db ->
            assertEquals(
                listOf(
                    listOf("10", "1", "Cadeira extensora", "3", "12", "30kg", "60", "0", "5", "Banco no furo 4.", null),
                    listOf("11", "1", "Remada", "4", "8", null, null, "1", "6", "", null),
                    listOf("12", "99", "Agachamento", "5", "5", "barra", "120", "0", "7", "", null),
                ),
                db.rows(
                    "SELECT id, routineId, name, sets, reps, load, restSeconds, position, createdAt, guide, catalogKey FROM exercise_item ORDER BY id",
                ) { c -> (0..10).map { c.text(it) } },
            )
            assertEquals(
                listOf(
                    listOf("1", "Prancha", "3", "1", null, "30", "8", "Corpo reto.", null),
                    listOf("2", "Rosca direta", "3", "12", "8kg", null, "9", "", null),
                ),
                db.rows("SELECT id, name, sets, reps, load, restSeconds, createdAt, guide, catalogKey FROM saved_exercise ORDER BY id") { c ->
                    (0..8).map { c.text(it) }
                },
            )
            // O treino (workout_session e workout_set) não muda.
            assertEquals(listOf(listOf("1", "Força", "100", "200")), db.rows("SELECT id, routineName, startedAt, finishedAt FROM workout_session") { c -> (0..3).map { c.text(it) } })
            assertEquals(listOf(1L), db.rows("SELECT COUNT(*) FROM workout_set") { it.getLong(0) })
            // 14.35: a tabela dos ajustes nasce vazia.
            assertEquals(listOf(0L), db.rows("SELECT COUNT(*) FROM workout_set_draft") { it.getLong(0) })
        }
    }

    @Test
    fun `ajustes - tabela nova com indice unico na sessao, exercicio e serie (14_35)`() {
        migrate("m14-ajustes").use { db ->
            db.execSQL("INSERT INTO workout_set_draft (sessionId, exerciseId, setNumber, reps, load) VALUES (1, 10, 2, 12, '22,5 kg')")
            db.execSQL("INSERT OR REPLACE INTO workout_set_draft (sessionId, exerciseId, setNumber, reps, load) VALUES (1, 10, 2, 11, NULL)")
            assertEquals(listOf(listOf("1", "10", "2", "11", null)), db.rows("SELECT sessionId, exerciseId, setNumber, reps, load FROM workout_set_draft") { c -> (0..4).map { c.text(it) } })
            val unique = db.rows("PRAGMA index_list(`workout_set_draft`)") { c -> c.getString(c.getColumnIndexOrThrow("name")) to c.getInt(c.getColumnIndexOrThrow("unique")) }
            assertTrue(unique.toString(), ("index_workout_set_draft_sessionId_exerciseId_setNumber" to 1) in unique)
        }
    }

    @Test
    fun `linha nova sem a chave fica nula - sem valor padrao`() {
        migrate("m14-default").use { db ->
            db.execSQL("INSERT INTO exercise_item (routineId, name, sets, reps, position, createdAt) VALUES (1, 'Novo', 1, 1, 2, 10)")
            db.execSQL("INSERT INTO saved_exercise (name, sets, reps, createdAt) VALUES ('Novo', 1, 1, 10)")
            assertEquals(listOf<String?>(null), db.rows("SELECT catalogKey FROM exercise_item WHERE name = 'Novo'") { it.text(0) })
            assertEquals(listOf<String?>(null), db.rows("SELECT catalogKey FROM saved_exercise WHERE name = 'Novo'") { it.text(0) })
            db.execSQL("UPDATE exercise_item SET catalogKey = '-' WHERE name = 'Novo'")
            assertEquals(listOf("-"), db.rows("SELECT catalogKey FROM exercise_item WHERE name = 'Novo'") { it.text(0) })
        }
    }

    @Test
    fun `esquema migrado e igual ao de uma instalacao nova`() {
        val tables = listOf("exercise_item", "saved_exercise", "workout_session", "workout_set", "workout_set_draft")
        val migrated = migrate("m14-esquema").use { db -> tables.associateWith { db.shape(it) } }
        val fresh = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val installed = fresh.openHelper.readableDatabase.let { db -> tables.associateWith { db.shape(it) } }
            assertEquals(installed, migrated)
            // Conferência do caso: catalogKey é TEXT, pode ser nula, sem padrão, nas duas tabelas.
            for (table in listOf("exercise_item", "saved_exercise")) {
                assertTrue(table, installed.getValue(table).contains(listOf("catalogKey", "TEXT", "0", null, "0")))
            }
        } finally {
            fresh.close()
        }
    }

    @Test
    fun `cadeia completa v1 ate v14 preserva tarefa, conclusao e exercicio, com a chave nula`() {
        val name = "kalendrys-migration-v1-v14"
        helper.createDatabase(name, 1).use { v1 ->
            v1.execSQL("INSERT INTO tasks (id, title, notes, createdAt, reminderAt) VALUES (1, 'Tarefa v1', 'nota', 0, 1000)")
            v1.execSQL("INSERT INTO completion_log (id, taskId, completedAt) VALUES (3, 1, 777)")
        }
        helper.runMigrationsAndValidate(name, 9, true, AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3).use { v9 ->
            v9.execSQL(
                "INSERT INTO routines (id, title, notes, icon, color, startMinute, durationMinutes, daysOfWeek, remind, createdAt) " +
                    "VALUES (5, 'Treino', '', 'DEFAULT', 'DEFAULT', 420, 60, 127, 1, 0)",
            )
            v9.execSQL(
                "INSERT INTO exercise_item (id, routineId, name, sets, reps, load, restSeconds, position, createdAt) " +
                    "VALUES (8, 5, 'Supino', 3, 10, '20kg', 90, 0, 1)",
            )
        }
        helper.runMigrationsAndValidate(
            name, 14, true, AppDatabase.MIGRATION_9_10, Migration11To12, Migration12To13, Migration13To14,
        ).use { v14 ->
            assertEquals(listOf("Tarefa v1"), v14.rows("SELECT title FROM tasks") { it.getString(0) })
            assertEquals(listOf(3L), v14.rows("SELECT id FROM completion_log") { it.getLong(0) })
            assertEquals(
                listOf(listOf<String?>("8", "Supino", "20kg", "90", "", null)),
                v14.rows("SELECT id, name, load, restSeconds, guide, catalogKey FROM exercise_item") { c -> (0..5).map { c.text(it) } },
            )
        }
    }

    @Test
    fun `migracao 13 para 14 e restauro do backup 8 dao o mesmo banco`() = runBlocking {
        val migrated = migrate("m14-cruzado").use { it.state() }
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val settings = SettingsRepository(
                PreferenceDataStoreFactory.create { File(context.cacheDir, "m14-cruzado-${System.nanoTime()}.preferences_pb") },
            )
            BackupManager(db, context.contentResolver, settings, clock = SystemAppClock).restore(backupV8())
            assertEquals(migrated, db.openHelper.readableDatabase.state())
        } finally {
            db.close()
        }
        // Conferência do caso, para o teste não passar com os dois lados errados do mesmo jeito.
        assertEquals(listOf("10", "11", "12"), migrated.exercises.map { it[0] })
        assertEquals(listOf<String?>(null, null, null), migrated.exercises.map { it[10] })
        assertEquals(listOf<String?>(null, null), migrated.saved.map { it[8] })
    }

    private data class State(val exercises: List<List<String?>>, val saved: List<List<String?>>)

    private fun SupportSQLiteDatabase.state() = State(
        exercises = rows(
            "SELECT id, routineId, name, sets, reps, load, restSeconds, position, createdAt, guide, catalogKey FROM exercise_item ORDER BY id",
        ) { c -> (0..10).map { c.text(it) } },
        saved = rows("SELECT id, name, sets, reps, load, restSeconds, createdAt, guide, catalogKey FROM saved_exercise ORDER BY id") { c ->
            (0..8).map { c.text(it) }
        },
    )

    /** Os mesmos exercícios e salvos do [seed13], num backup 8 (sem catalogKey). */
    private fun backupV8(): String {
        fun exercise(id: Long, routineId: Long, name: String, sets: Int, reps: Int, load: String?, rest: Int?, position: Int, createdAt: Long, guide: String) =
            JSONObject().put("id", id).put("routineId", routineId).put("name", name).put("sets", sets).put("reps", reps)
                .put("load", load ?: JSONObject.NULL).put("restSeconds", rest ?: JSONObject.NULL).put("position", position)
                .put("createdAt", createdAt).put("guide", guide)
        fun saved(id: Long, name: String, sets: Int, reps: Int, load: String?, rest: Int?, createdAt: Long, guide: String) =
            JSONObject().put("id", id).put("name", name).put("sets", sets).put("reps", reps)
                .put("load", load ?: JSONObject.NULL).put("restSeconds", rest ?: JSONObject.NULL).put("createdAt", createdAt).put("guide", guide)
        return JSONObject()
            .put("schemaVersion", 8)
            .put("databaseVersion", 13)
            .put("tasks", JSONArray())
            .put("completionLogs", JSONArray())
            .put(
                "routines",
                JSONArray().put(
                    JSONObject().put("id", 1).put("title", "Força").put("notes", "").put("icon", "DEFAULT").put("color", "DEFAULT")
                        .put("startMinute", 420).put("durationMinutes", 60).put("daysOfWeek", 127).put("remind", true).put("createdAt", 0)
                        .put("kind", "EXERCISE"),
                ),
            )
            .put("routineCompletions", JSONArray())
            .put("routineCategories", JSONArray())
            .put("routineOverrides", JSONArray())
            .put("shoppingLists", JSONArray())
            .put("shoppingItems", JSONArray())
            .put(
                "exerciseItems",
                JSONArray()
                    .put(exercise(10, 1, "Cadeira extensora", 3, 12, "30kg", 60, 0, 5, "Banco no furo 4."))
                    .put(exercise(11, 1, "Remada", 4, 8, null, null, 1, 6, ""))
                    .put(exercise(12, 99, "Agachamento", 5, 5, "barra", 120, 0, 7, "")),
            )
            .put(
                "savedExercises",
                JSONArray()
                    .put(saved(1, "Prancha", 3, 1, null, 30, 8, "Corpo reto."))
                    .put(saved(2, "Rosca direta", 3, 12, "8kg", null, 9, "")),
            )
            .put("workoutSessions", JSONArray())
            .put("workoutSets", JSONArray())
            .toString()
    }

    /** Colunas (nome, tipo, não nulo, padrão, chave) de [table]. */
    private fun SupportSQLiteDatabase.shape(table: String): Set<List<String?>> =
        rows("PRAGMA table_info(`$table`)") { c ->
            listOf(
                c.text(c.getColumnIndexOrThrow("name")), c.text(c.getColumnIndexOrThrow("type")), c.text(c.getColumnIndexOrThrow("notnull")),
                c.text(c.getColumnIndexOrThrow("dflt_value")), c.text(c.getColumnIndexOrThrow("pk")),
            )
        }.toSet()
}
