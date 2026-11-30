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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Teste cruzado da v1.12.0 (ADR-0004 5.1): os MESMOS dados como banco 12 (migrado para o 13) e como
 * backup 7 (restaurado) dão o mesmo banco nas tabelas que a versão toca: exercícios e salvos com guia
 * vazio, nenhuma sessão nem série.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class Migration12To13VsBackupTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        listOf(AppDatabase.TaskDatesSpec()),
        AbsolutePathOpenHelperFactory(),
    )

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private data class E(val id: Long, val routineId: Long, val name: String, val sets: Int, val reps: Int, val load: String?, val rest: Int?, val position: Int)
    private data class S(val id: Long, val name: String, val sets: Int, val reps: Int, val load: String?, val rest: Int?)

    private val exercises = listOf(
        E(10, 1, "Supino", 3, 10, "20kg", 90, 0),
        E(11, 1, "Remada", 4, 8, null, null, 1),
        E(12, 99, "Agachamento", 5, 5, "barra", 0, 0), // rotina apagada: o exercício fica
    )
    private val saved = listOf(S(1, "Prancha", 3, 1, null, 30), S(2, "Rosca", 3, 12, "8kg", null))

    private data class State(
        val routines: List<List<String?>>,
        val exercises: List<List<String?>>,
        val saved: List<List<String?>>,
        val sessions: Long,
        val sets: Long,
    )

    private fun Cursor.text(i: Int): String? = if (isNull(i)) null else getString(i)

    private fun <T> SupportSQLiteDatabase.rows(sql: String, read: (Cursor) -> T): List<T> =
        query(sql).use { c -> buildList { while (c.moveToNext()) add(read(c)) } }

    private fun SupportSQLiteDatabase.state() = State(
        routines = rows("SELECT id, title, kind FROM routines ORDER BY id") { c -> (0..2).map { c.text(it) } },
        exercises = rows(
            "SELECT id, routineId, name, sets, reps, load, restSeconds, position, createdAt, guide FROM exercise_item ORDER BY id",
        ) { c -> (0..9).map { c.text(it) } },
        saved = rows("SELECT id, name, sets, reps, load, restSeconds, createdAt, guide FROM saved_exercise ORDER BY id") { c -> (0..7).map { c.text(it) } },
        sessions = rows("SELECT COUNT(*) FROM workout_session") { it.getLong(0) }.single(),
        sets = rows("SELECT COUNT(*) FROM workout_set") { it.getLong(0) }.single(),
    )

    private fun migrated(): State {
        val name = "m13-cruzado"
        helper.createDatabase(name, 12).use { db ->
            db.execSQL(
                "INSERT INTO routines (id, title, notes, icon, color, startMinute, durationMinutes, daysOfWeek, remind, createdAt, kind) " +
                    "VALUES (1, 'Força', '', 'DEFAULT', 'DEFAULT', 420, 60, 127, 1, 0, 'EXERCISE')",
            )
            exercises.forEach { e ->
                db.execSQL(
                    "INSERT INTO exercise_item (id, routineId, name, sets, reps, load, restSeconds, position, createdAt) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 3)",
                    arrayOf<Any?>(e.id, e.routineId, e.name, e.sets, e.reps, e.load, e.rest, e.position),
                )
            }
            saved.forEach { s ->
                db.execSQL(
                    "INSERT INTO saved_exercise (id, name, sets, reps, load, restSeconds, createdAt) VALUES (?, ?, ?, ?, ?, ?, 4)",
                    arrayOf<Any?>(s.id, s.name, s.sets, s.reps, s.load, s.rest),
                )
            }
        }
        return helper.runMigrationsAndValidate(name, 13, true, Migration12To13).use { it.state() }
    }

    private fun backupV7(): String = JSONObject()
        .put("schemaVersion", 7)
        .put("databaseVersion", 12)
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
            JSONArray(
                exercises.map { e ->
                    JSONObject().put("id", e.id).put("routineId", e.routineId).put("name", e.name).put("sets", e.sets).put("reps", e.reps)
                        .put("load", e.load ?: JSONObject.NULL).put("restSeconds", e.rest ?: JSONObject.NULL).put("position", e.position).put("createdAt", 3)
                },
            ),
        )
        .put(
            "savedExercises",
            JSONArray(
                saved.map { s ->
                    JSONObject().put("id", s.id).put("name", s.name).put("sets", s.sets).put("reps", s.reps)
                        .put("load", s.load ?: JSONObject.NULL).put("restSeconds", s.rest ?: JSONObject.NULL).put("createdAt", 4)
                },
            ),
        )
        .toString()

    @Test
    fun `migracao 12 para 13 e restauro do backup 7 dao o mesmo banco`() = runBlocking {
        val migrated = migrated()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val settings = SettingsRepository(
                PreferenceDataStoreFactory.create { File(context.cacheDir, "m13-cruzado-${System.nanoTime()}.preferences_pb") },
            )
            BackupManager(db, context.contentResolver, settings, clock = SystemAppClock).restore(backupV7())
            assertEquals(migrated, db.openHelper.readableDatabase.state())
        } finally {
            db.close()
        }
        // Conferência do caso, para o teste não passar com os dois lados errados do mesmo jeito.
        assertEquals(listOf("10", "11", "12"), migrated.exercises.map { it[0] })
        assertEquals(listOf("", "", ""), migrated.exercises.map { it[9] })
        assertEquals(listOf("", ""), migrated.saved.map { it[7] })
        assertEquals(0L, migrated.sessions)
        assertEquals(0L, migrated.sets)
    }
}
