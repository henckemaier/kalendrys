package com.kalendrys.app.data.local

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kalendrys.app.testutil.AbsolutePathOpenHelperFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Migração 12 → 13 (v1.12.0, ADR-0004 4.1 e 5.1) com banco real: rotinas, exercícios e salvos
 * passam sem perder linha e com guia vazio; as tabelas do treino nascem vazias; o esquema migrado é
 * o de uma instalação nova (validação do Room contra o `13.json` e comparação coluna a coluna).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class Migration12To13Test {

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

    /** Banco 12 com duas rotinas (uma de exercício), três exercícios e dois salvos. */
    private fun SupportSQLiteDatabase.seed12() {
        execSQL(
            "INSERT INTO routines (id, title, notes, icon, color, startMinute, durationMinutes, daysOfWeek, remind, createdAt, kind) " +
                "VALUES (1, 'Força', '', 'DEFAULT', 'DEFAULT', 420, 60, 127, 1, 0, 'EXERCISE')",
        )
        execSQL(
            "INSERT INTO routines (id, title, notes, icon, color, startMinute, durationMinutes, daysOfWeek, remind, createdAt, kind) " +
                "VALUES (2, 'Leitura', '', 'DEFAULT', 'DEFAULT', 1200, 30, 127, 0, 0, 'NONE')",
        )
        execSQL(
            "INSERT INTO exercise_item (id, routineId, name, sets, reps, load, restSeconds, position, createdAt) " +
                "VALUES (10, 1, 'Supino', 3, 10, '20kg', 90, 0, 5)",
        )
        execSQL(
            "INSERT INTO exercise_item (id, routineId, name, sets, reps, load, restSeconds, position, createdAt) " +
                "VALUES (11, 1, 'Remada', 4, 8, NULL, NULL, 1, 6)",
        )
        // Exercício de rotina já apagada: sobrevive, como sempre (sem FK).
        execSQL(
            "INSERT INTO exercise_item (id, routineId, name, sets, reps, load, restSeconds, position, createdAt) " +
                "VALUES (12, 99, 'Agachamento', 5, 5, 'barra', 120, 0, 7)",
        )
        execSQL("INSERT INTO saved_exercise (id, name, sets, reps, load, restSeconds, createdAt) VALUES (1, 'Prancha', 3, 1, NULL, 30, 8)")
        execSQL("INSERT INTO saved_exercise (id, name, sets, reps, load, restSeconds, createdAt) VALUES (2, 'Rosca', 3, 12, '8kg', NULL, 9)")
    }

    private fun migrate(name: String): SupportSQLiteDatabase {
        helper.createDatabase(name, 12).use { it.seed12() }
        // runMigrationsAndValidate confere o resultado contra o 13.json e lança se divergir.
        return helper.runMigrationsAndValidate(name, 13, true, Migration12To13)
    }

    @Test
    fun `migra 12 para 13 sem perder linha e com guia vazio em tudo`() {
        migrate("m13-dados").use { db ->
            assertEquals(
                listOf(
                    listOf("10", "1", "Supino", "3", "10", "20kg", "90", "0", "5", ""),
                    listOf("11", "1", "Remada", "4", "8", null, null, "1", "6", ""),
                    listOf("12", "99", "Agachamento", "5", "5", "barra", "120", "0", "7", ""),
                ),
                db.rows(
                    "SELECT id, routineId, name, sets, reps, load, restSeconds, position, createdAt, guide FROM exercise_item ORDER BY id",
                ) { c -> (0..9).map { c.text(it) } },
            )
            assertEquals(
                listOf(
                    listOf("1", "Prancha", "3", "1", null, "30", "8", ""),
                    listOf("2", "Rosca", "3", "12", "8kg", null, "9", ""),
                ),
                db.rows("SELECT id, name, sets, reps, load, restSeconds, createdAt, guide FROM saved_exercise ORDER BY id") { c ->
                    (0..7).map { c.text(it) }
                },
            )
            assertEquals(
                listOf(listOf("1", "Força", "EXERCISE"), listOf("2", "Leitura", "NONE")),
                db.rows("SELECT id, title, kind FROM routines ORDER BY id") { c -> (0..2).map { c.text(it) } },
            )
            assertEquals(listOf(0L), db.rows("SELECT COUNT(*) FROM workout_session") { it.getLong(0) })
            assertEquals(listOf(0L), db.rows("SELECT COUNT(*) FROM workout_set") { it.getLong(0) })
        }
    }

    @Test
    fun `linha nova sem guia explicito ganha guia vazio`() {
        migrate("m13-default").use { db ->
            db.execSQL("INSERT INTO exercise_item (routineId, name, sets, reps, position, createdAt) VALUES (1, 'Novo', 1, 1, 2, 10)")
            db.execSQL("INSERT INTO saved_exercise (name, sets, reps, createdAt) VALUES ('Novo', 1, 1, 10)")
            assertEquals(listOf(""), db.rows("SELECT guide FROM exercise_item WHERE name = 'Novo'") { it.getString(0) })
            assertEquals(listOf(""), db.rows("SELECT guide FROM saved_exercise WHERE name = 'Novo'") { it.getString(0) })
        }
    }

    @Test
    fun `serie repetida no banco migrado e recusada pelo indice unico`() {
        migrate("m13-unico").use { db ->
            db.execSQL("INSERT INTO workout_session (id, routineId, routineName, startedAt) VALUES (1, 1, 'Força', 100)")
            val insert = "INSERT INTO workout_set (sessionId, exerciseId, setNumber, doneAt, exerciseName, reps, load) " +
                "VALUES (1, 10, 1, 200, 'Supino', 10, '20kg')"
            db.execSQL(insert)
            try {
                db.execSQL(insert)
                fail("o índice único deveria recusar a mesma série")
            } catch (expected: SQLiteConstraintException) {
                // ok
            }
            // Outro número, outro exercício ou outra sessão: entram.
            db.execSQL("INSERT INTO workout_set (sessionId, exerciseId, setNumber, doneAt, exerciseName, reps) VALUES (1, 10, 2, 201, 'Supino', 10)")
            db.execSQL("INSERT INTO workout_set (sessionId, exerciseId, setNumber, doneAt, exerciseName, reps) VALUES (1, 11, 1, 202, 'Remada', 8)")
            db.execSQL("INSERT INTO workout_set (sessionId, exerciseId, setNumber, doneAt, exerciseName, reps) VALUES (2, 10, 1, 203, 'Supino', 10)")
            assertEquals(listOf(4L), db.rows("SELECT COUNT(*) FROM workout_set") { it.getLong(0) })
        }
    }

    @Test
    fun `esquema migrado e igual ao de uma instalacao nova`() {
        val tables = listOf("exercise_item", "saved_exercise", "workout_session", "workout_set")
        // Validado contra o 13.json no migrate; a instalação nova agora é a 14 (v1.13.0), então segue pela 13→14.
        migrate("m13-esquema").close()
        val migrated = helper.runMigrationsAndValidate("m13-esquema", 14, true, Migration13To14).use { db -> tables.associateWith { db.shape(it) } }
        val fresh = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val installed = fresh.openHelper.readableDatabase.let { db -> tables.associateWith { db.shape(it) } }
            assertEquals(installed, migrated)
            // Conferência do caso: o guia é TEXT NOT NULL DEFAULT '' e o índice das séries é único.
            assertTrue(installed.getValue("exercise_item").columns.contains(listOf("guide", "TEXT", "1", "''", "0")))
            assertTrue(installed.getValue("workout_set").indices.contains("index_workout_set_sessionId_exerciseId_setNumber unique=1 [sessionId, exerciseId, setNumber]"))
        } finally {
            fresh.close()
        }
    }

    private data class Shape(val columns: Set<List<String?>>, val indices: Set<String>)

    /** Colunas (nome, tipo, não nulo, padrão, chave) e índices (nome, único, colunas) de [table]. */
    private fun SupportSQLiteDatabase.shape(table: String): Shape {
        val columns = rows("PRAGMA table_info(`$table`)") { c ->
            listOf(c.text(c.getColumnIndexOrThrow("name")), c.text(c.getColumnIndexOrThrow("type")), c.text(c.getColumnIndexOrThrow("notnull")),
                c.text(c.getColumnIndexOrThrow("dflt_value")), c.text(c.getColumnIndexOrThrow("pk")))
        }.toSet()
        val indexNames = rows("PRAGMA index_list(`$table`)") { c ->
            c.getString(c.getColumnIndexOrThrow("name")) to c.getInt(c.getColumnIndexOrThrow("unique"))
        }.filterNot { it.first.startsWith("sqlite_autoindex") }
        val indices = indexNames.map { (name, unique) ->
            val cols = rows("PRAGMA index_info(`$name`)") { c -> c.getInt(c.getColumnIndexOrThrow("seqno")) to c.getString(c.getColumnIndexOrThrow("name")) }
                .sortedBy { it.first }.map { it.second }
            "$name unique=$unique $cols"
        }.toSet()
        return Shape(columns, indices)
    }
}
