package com.kalendrys.app.data.local.dao

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.entity.WorkoutSession
import com.kalendrys.app.data.local.entity.WorkoutSet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Casos extras do DAO do treino (v1.12.0, ADR-0004 4.1 e 5.1), além do [WorkoutDaoTest]: ordem das
 * séries, mais de uma sessão em andamento (defeito que a consulta tem de aguentar), inserção em
 * lote do restauro, e o último treino depois de descartar.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WorkoutDaoExtrasTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: WorkoutDao

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        dao = db.workoutDao()
    }

    @After
    fun tearDown() = db.close()

    private fun session(routineId: Long, startedAt: Long, finishedAt: Long? = null, id: Long = 0) =
        WorkoutSession(id = id, routineId = routineId, routineName = "Rotina $routineId", startedAt = startedAt, finishedAt = finishedAt)

    private fun set(sessionId: Long, exerciseId: Long, number: Int, doneAt: Long, id: Long = 0, load: String? = "20kg") = WorkoutSet(
        id = id, sessionId = sessionId, exerciseId = exerciseId, setNumber = number, doneAt = doneAt, exerciseName = "Supino", reps = 10, load = load,
    )

    @Test
    fun `com duas sessoes em andamento vale a de inicio mais recente, e no empate a de id maior`() = runTest {
        val older = dao.insertSession(session(routineId = 1, startedAt = 100))
        val newer = dao.insertSession(session(routineId = 2, startedAt = 300))
        dao.insertSession(session(routineId = 3, startedAt = 900, finishedAt = 950)) // encerrada: não conta

        assertEquals(newer, dao.inProgress()?.id)
        assertEquals(newer, dao.observeInProgress().first()?.id)

        val tied = dao.insertSession(session(routineId = 4, startedAt = 300))
        assertEquals(tied, dao.inProgress()?.id)

        dao.discard(tied)
        dao.discard(newer)
        assertEquals(older, dao.inProgress()?.id)
    }

    @Test
    fun `as series saem na ordem em que foram feitas, e no mesmo instante pela ordem de gravacao`() = runTest {
        val a = dao.insertSession(session(routineId = 1, startedAt = 10))
        val b = dao.insertSession(session(routineId = 1, startedAt = 20))
        dao.insertSet(set(a, exerciseId = 7, number = 2, doneAt = 500))
        dao.insertSet(set(b, exerciseId = 7, number = 1, doneAt = 50))
        dao.insertSet(set(a, exerciseId = 8, number = 1, doneAt = 300))
        dao.insertSet(set(a, exerciseId = 7, number = 1, doneAt = 300))

        val expected = listOf(8L to 1, 7L to 1, 7L to 2)
        assertEquals(expected, dao.setsOf(a).map { it.exerciseId to it.setNumber })
        assertEquals(expected, dao.observeSetsOf(a).first().map { it.exerciseId to it.setNumber })
        assertEquals(1, dao.setsOf(b).size)
        assertTrue(dao.setsOf(404).isEmpty())
    }

    @Test
    fun `a serie guarda as copias como foram gravadas, carga nula inclusive`() = runTest {
        val sessionId = dao.insertSession(session(routineId = 1, startedAt = 10))
        dao.insertSet(set(sessionId, exerciseId = 7, number = 1, doneAt = 100, load = null))
        dao.insertSet(set(sessionId, exerciseId = 7, number = 2, doneAt = 200, load = "40 kg"))

        val sets = dao.setsOf(sessionId)

        assertEquals(listOf(null, "40 kg"), sets.map { it.load })
        assertEquals(listOf("Supino", "Supino"), sets.map { it.exerciseName })
        assertEquals(listOf(10, 10), sets.map { it.reps })
    }

    @Test
    fun `insercao em lote guarda os ids e ignora a serie repetida, ficando a primeira`() = runTest {
        dao.insertAllSessions(listOf(session(routineId = 1, startedAt = 10, finishedAt = 20, id = 40), session(routineId = 2, startedAt = 30, id = 7)))

        dao.insertAllSets(
            listOf(
                set(40, exerciseId = 7, number = 1, doneAt = 100, id = 90),
                set(40, exerciseId = 7, number = 1, doneAt = 999, id = 91), // mesma série
                set(40, exerciseId = 7, number = 2, doneAt = 200, id = 92),
                set(7, exerciseId = 7, number = 1, doneAt = 300, id = 90), // mesmo id de linha
                set(7, exerciseId = 7, number = 1, doneAt = 400, id = 93),
            ),
        )

        assertEquals(listOf(7L, 40L), dao.allSessions().map { it.id })
        assertEquals(listOf(90L to 100L, 92L to 200L, 93L to 400L), dao.allSets().map { it.id to it.doneAt })
    }

    @Test
    fun `sessao com id repetido no lote falha e nao deixa nenhuma das duas`() = runTest {
        val error = runCatching {
            dao.insertAllSessions(listOf(session(routineId = 1, startedAt = 10, id = 5), session(routineId = 2, startedAt = 20, id = 5)))
        }.exceptionOrNull()

        assertTrue("esperava SQLiteConstraintException, veio $error", error is SQLiteConstraintException)
        assertTrue(dao.allSessions().isEmpty())
    }

    @Test
    fun `limpar as series e as sessoes esvazia tudo, e o id novo nao repete um antigo`() = runTest {
        val first = dao.insertSession(session(routineId = 1, startedAt = 10))
        dao.insertSet(set(first, exerciseId = 7, number = 1, doneAt = 100))

        dao.clearSets()
        dao.clearSessions()

        assertTrue(dao.allSets().isEmpty())
        assertTrue(dao.allSessions().isEmpty())
        assertNull(dao.inProgress())
        // AUTOINCREMENT: a sessão nova não reaproveita o id da apagada (séries antigas não "voltam").
        assertTrue(dao.insertSession(session(routineId = 1, startedAt = 20)) > first)
    }

    @Test
    fun `descartar sessao que nao existe nao muda nada`() = runTest {
        val kept = dao.insertSession(session(routineId = 1, startedAt = 10))
        dao.insertSet(set(kept, exerciseId = 7, number = 1, doneAt = 100))

        dao.discard(404)

        assertEquals(listOf(kept), dao.allSessions().map { it.id })
        assertEquals(1, dao.allSets().size)
    }

    @Test
    fun `descartado o ultimo treino da rotina, o anterior volta a ser o ultimo`() = runTest {
        val previous = dao.insertSession(session(routineId = 1, startedAt = 10, finishedAt = 20))
        val last = dao.insertSession(session(routineId = 1, startedAt = 30, finishedAt = 40))
        val other = dao.insertSession(session(routineId = 2, startedAt = 50, finishedAt = 60))
        assertEquals(setOf(last, other), dao.observeLastFinishedByRoutine().first().map { it.id }.toSet())

        dao.discard(last)

        assertEquals(setOf(previous, other), dao.observeLastFinishedByRoutine().first().map { it.id }.toSet())
        assertEquals(previous, dao.lastFinished(1)?.id)

        dao.discard(previous)

        assertEquals(listOf(other), dao.observeLastFinishedByRoutine().first().map { it.id })
        assertNull(dao.lastFinished(1))
    }

    @Test
    fun `o ultimo treino e o de fim mais recente, mesmo que tenha comecado antes`() = runTest {
        // Começou antes e terminou depois (relógio ajustado ou restauro): o que vale é o fim.
        val longOne = dao.insertSession(session(routineId = 1, startedAt = 10, finishedAt = 900))
        dao.insertSession(session(routineId = 1, startedAt = 100, finishedAt = 200))

        assertEquals(longOne, dao.lastFinished(1)?.id)
        assertEquals(listOf(longOne), dao.observeLastFinishedByRoutine().first().map { it.id })
    }
}
