package com.kalendrys.app.data.local

import android.content.Context
import android.database.Cursor
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kalendrys.app.data.local.entity.WorkoutSession
import com.kalendrys.app.data.local.entity.WorkoutSet
import com.kalendrys.app.testutil.AbsolutePathOpenHelperFactory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Casos extras da migração 12 → 13 (v1.12.0, ADR-0004 5.1), além do [Migration12To13Test]:
 *
 * - "sem perder linha" conferido em TODAS as tabelas do banco 12, não só nas que a versão toca;
 * - "esquema migrado = instalação nova" conferido em TODAS as tabelas e índices, vindo do 12 e
 *   vindo do 1 (a cadeia inteira);
 * - o caminho de produção ([AppDatabase.create]) abre um banco 12 de verdade: prova que a
 *   [Migration12To13] está registrada no construtor do banco, e não só entregue ao helper de teste.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class Migration12To13ExtrasTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        listOf(AppDatabase.TaskDatesSpec()),
        AbsolutePathOpenHelperFactory(),
    )

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun Cursor.text(i: Int): String? = if (isNull(i)) null else getString(i)

    private fun <T> SupportSQLiteDatabase.rows(sql: String, read: (Cursor) -> T): List<T> =
        query(sql).use { c -> buildList { while (c.moveToNext()) add(read(c)) } }

    /** As tabelas do app: sem as internas do SQLite, do Android e do Room. */
    private fun SupportSQLiteDatabase.tables(): List<String> = rows(
        "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' " +
            "AND name NOT IN ('android_metadata', 'room_master_table') ORDER BY name",
    ) { it.getString(0) }

    /** Todas as linhas de [table], cada uma como coluna → texto. */
    private fun SupportSQLiteDatabase.dump(table: String): List<Map<String, String?>> =
        rows("SELECT * FROM `$table` ORDER BY id") { c -> (0 until c.columnCount).associate { c.getColumnName(it) to c.text(it) } }

    /** Banco 12 com linha em TODAS as tabelas, inclusive nulos, vínculos órfãos e textos com aspas e quebra de linha. */
    private fun SupportSQLiteDatabase.seedAll12() {
        execSQL("INSERT INTO shopping_list (id, name, createdAt, lastResetKey) VALUES (1, 'Mercado', 7, '2026-11-30')")
        execSQL("INSERT INTO shopping_list (id, name, createdAt, lastResetKey) VALUES (2, 'Feira', 8, NULL)")
        execSQL(
            "INSERT INTO tasks (id, title, notes, createdAt, dueDate, reminderAt, reminderRepeat, intervalEvery, intervalUnit, byWeekdays, location, shoppingListId) " +
                "VALUES (1, 'Comprar', 'nota com ''aspas''', 10, 20400, 1000, 'WEEKLY', 2, 'WEEK', 5, 'Casa', 1)",
        )
        execSQL("INSERT INTO tasks (id, title, notes, createdAt, reminderRepeat) VALUES (2, 'Simples', '', 11, 'NONE')")
        execSQL(
            "INSERT INTO completion_log (id, taskId, completedAt, previousDueDate, previousReminderAt, rewrittenDueDate) VALUES (3, 1, 777, 20405, 99, 20400)",
        )
        execSQL("INSERT INTO completion_log (id, taskId, completedAt) VALUES (4, 99, 778)")
        execSQL("INSERT INTO routine_category (id, name, color, kind) VALUES (1, 'Academia', 'BLUE', 'EXERCISE')")
        execSQL(
            "INSERT INTO routines (id, title, notes, icon, color, startMinute, durationMinutes, daysOfWeek, remind, createdAt, archivedAt, " +
                "categoryId, pausedAt, weekInterval, startEpochDay, endEpochDay, shoppingListId, kind) " +
                "VALUES (1, 'Força', 'linha 1' || char(10) || 'linha 2', 'STAR', 'BLUE', 420, 60, 127, 1, 5, 50, 1, 60, 2, 20000, 20500, NULL, 'EXERCISE')",
        )
        execSQL(
            "INSERT INTO routines (id, title, notes, icon, color, startMinute, durationMinutes, daysOfWeek, remind, createdAt) " +
                "VALUES (2, 'Leitura', '', 'DEFAULT', 'DEFAULT', 1200, 30, 62, 0, 6)",
        )
        execSQL("INSERT INTO routine_completion (id, routineId, epochDay, completedAt) VALUES (1, 1, 20400, 900)")
        execSQL("INSERT INTO routine_completion (id, routineId, epochDay, completedAt) VALUES (2, 99, 20401, 901)")
        execSQL(
            "INSERT INTO routine_override (id, routineId, epochDay, type, newStartMinute, newEpochDay, createdAt) VALUES (1, 1, 20402, 'MOVE', 600, 20403, 12)",
        )
        execSQL("INSERT INTO routine_override (id, routineId, epochDay, type, createdAt) VALUES (2, 2, 20402, 'SKIP', 13)")
        execSQL(
            "INSERT INTO shopping_item (id, listId, name, quantity, priceCents, picked, position, createdAt, pickedBeforeReset) VALUES (1, 1, 'Arroz', 2, 150, 1, 0, 14, 1)",
        )
        execSQL("INSERT INTO shopping_item (id, listId, name, quantity, priceCents, picked, position, createdAt) VALUES (2, 99, 'Órfão', 1, NULL, 0, 0, 15)")
        execSQL(
            "INSERT INTO exercise_item (id, routineId, name, sets, reps, load, restSeconds, position, createdAt) VALUES (10, 1, 'Supino', 3, 10, '20kg', 90, 0, 16)",
        )
        execSQL(
            "INSERT INTO exercise_item (id, routineId, name, sets, reps, load, restSeconds, position, createdAt) VALUES (11, 99, 'Órfão', 1, 1, NULL, NULL, 0, 17)",
        )
        execSQL("INSERT INTO saved_exercise (id, name, sets, reps, load, restSeconds, createdAt) VALUES (1, 'Prancha', 3, 1, NULL, 30, 18)")
        execSQL("INSERT INTO saved_exercise (id, name, sets, reps, load, restSeconds, createdAt) VALUES (2, 'Rosca', 3, 12, '8kg', NULL, 19)")
    }

    @Test
    fun `todas as tabelas do banco 12 passam linha a linha, so com o guia a mais`() {
        val name = "m13x-todas"
        val before = helper.createDatabase(name, 12).use { db ->
            db.seedAll12()
            db.tables().associateWith { db.dump(it) }
        }
        // Conferência do caso: o banco 12 tem as dez tabelas e todas com linha (senão o teste não prova nada).
        assertEquals(
            setOf(
                "tasks", "completion_log", "routines", "routine_completion", "routine_category", "routine_override",
                "shopping_list", "shopping_item", "exercise_item", "saved_exercise",
            ),
            before.keys,
        )
        before.forEach { (table, rows) -> assertTrue("linhas semeadas em $table", rows.isNotEmpty()) }

        helper.runMigrationsAndValidate(name, 13, true, Migration12To13).use { db ->
            val withGuide = setOf("exercise_item", "saved_exercise")
            before.forEach { (table, rows) ->
                val expected = if (table in withGuide) rows.map { it + ("guide" to "") } else rows
                assertEquals("tabela $table depois da migração", expected, db.dump(table))
            }
            assertEquals(before.keys + setOf("workout_session", "workout_set"), db.tables().toSet())
            assertTrue(db.dump("workout_session").isEmpty())
            assertTrue(db.dump("workout_set").isEmpty())
        }
    }

    @Test
    fun `todas as tabelas e indices do banco migrado do 12 sao os da instalacao nova`() {
        val name = "m13x-esquema"
        helper.createDatabase(name, 12).use { it.seedAll12() }
        helper.runMigrationsAndValidate(name, 13, true, Migration12To13).close()
        // A instalação nova agora é a 14 (v1.13.0): segue pela 13→14 antes de comparar.
        val migrated = helper.runMigrationsAndValidate(name, 14, true, Migration13To14).use { it.schema() }

        assertEquals(freshSchema(), migrated)
        // 12 tabelas do banco 13, mais a workout_set_draft da 13→14 (ADR-0005 14.35).
        assertEquals(13, migrated.size)
    }

    @Test
    fun `todas as tabelas e indices da cadeia do 1 ao 13 sao os da instalacao nova`() {
        val name = "m13x-cadeia"
        helper.createDatabase(name, 1).use { v1 ->
            v1.execSQL("INSERT INTO tasks (id, title, notes, createdAt, reminderAt) VALUES (1, 'Tarefa v1', 'nota', 0, 1000)")
        }
        helper.runMigrationsAndValidate(
            name, 13, true,
            AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_9_10, Migration11To12, Migration12To13,
        ).close()
        // A instalação nova agora é a 14 (v1.13.0): segue pela 13→14 antes de comparar.
        val migrated = helper.runMigrationsAndValidate(name, 14, true, Migration13To14).use { db ->
            assertEquals(listOf("Tarefa v1"), db.rows("SELECT title FROM tasks") { it.getString(0) })
            db.schema()
        }

        val fresh = freshSchema()
        assertEquals(fresh.keys, migrated.keys)
        // O que o treino acrescenta é idêntico. Nas tabelas antigas o Room aceita diferenças de forma
        // que não mudam o comportamento (como o padrão escrito de outro jeito), e quem as valida é o
        // runMigrationsAndValidate acima contra o 13.json.
        listOf("exercise_item", "saved_exercise", "workout_session", "workout_set").forEach { table ->
            assertEquals("tabela $table", fresh.getValue(table), migrated.getValue(table))
        }
        // Em todas: mesmas colunas (nome, tipo, não nulo, chave) e mesmos índices.
        fresh.forEach { (table, shape) ->
            val other = migrated.getValue(table)
            assertEquals("colunas de $table", shape.columns.map { it.take(3) + it[4] }.toSet(), other.columns.map { it.take(3) + it[4] }.toSet())
            assertEquals("índices de $table", shape.indices, other.indices)
        }
    }

    @Test
    fun `o app abre um banco 12 de verdade - a migracao esta registrada e o treino ja grava`() {
        // O nome é o do banco do app: AppDatabase.create abre este arquivo com as migrações de produção.
        val name = "kalendrys.db"
        context.deleteDatabase(name)
        helper.createDatabase(name, 12).use { it.seedAll12() }

        val db = AppDatabase.create(context)
        try {
            runBlocking {
                assertEquals(listOf(10L to "", 11L to ""), db.exerciseItemDao().all().sortedBy { it.id }.map { it.id to it.guide })
                assertEquals(listOf(1L to "", 2L to ""), db.savedExerciseDao().all().sortedBy { it.id }.map { it.id to it.guide })
                // O app abre na versão mais nova (14 desde a v1.13.0): a 12→13 e a 13→14 registradas.
                assertEquals(14, db.openHelper.readableDatabase.version)

                val dao = db.workoutDao()
                assertTrue(dao.allSessions().isEmpty())
                val sessionId = dao.insertSession(WorkoutSession(routineId = 1, routineName = "Força", startedAt = 100))
                val set = WorkoutSet(sessionId = sessionId, exerciseId = 10, setNumber = 1, doneAt = 200, exerciseName = "Supino", reps = 10, load = "20kg")
                assertTrue(dao.insertSet(set) > 0)
                assertEquals("a mesma série de novo não cria linha nem falha", -1L, dao.insertSet(set.copy(doneAt = 300)))
                assertEquals(listOf(200L), dao.setsOf(sessionId).map { it.doneAt })
                // O dado antigo segue lá depois de o app abrir e gravar.
                assertEquals(listOf("Força", "Leitura"), db.routineDao().all().sortedBy { it.id }.map { it.title })
            }
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    private data class Shape(val columns: Set<List<String?>>, val indices: Set<String>)

    private fun freshSchema(): Map<String, Shape> {
        val fresh = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            return fresh.openHelper.readableDatabase.schema()
        } finally {
            fresh.close()
        }
    }

    private fun SupportSQLiteDatabase.schema(): Map<String, Shape> = tables().associateWith { shape(it) }

    /** Colunas (nome, tipo, não nulo, padrão, chave) e índices (nome, único, colunas) de [table]. */
    private fun SupportSQLiteDatabase.shape(table: String): Shape {
        val columns = rows("PRAGMA table_info(`$table`)") { c ->
            listOf(
                c.text(c.getColumnIndexOrThrow("name")), c.text(c.getColumnIndexOrThrow("type")), c.text(c.getColumnIndexOrThrow("notnull")),
                c.text(c.getColumnIndexOrThrow("dflt_value")), c.text(c.getColumnIndexOrThrow("pk")),
            )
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
