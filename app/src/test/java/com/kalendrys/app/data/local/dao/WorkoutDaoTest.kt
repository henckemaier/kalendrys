package com.kalendrys.app.data.local.dao

import android.content.Context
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
 * DAO do treino (v1.12.0, ADR-0004 4.1 e 5.1): índice único da série com inserção que ignora o
 * conflito, descartar apaga sessão e séries numa transação, último treino encerrado por rotina.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WorkoutDaoTest {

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

    private fun session(routineId: Long, startedAt: Long, finishedAt: Long? = null, name: String = "Rotina $routineId") =
        WorkoutSession(routineId = routineId, routineName = name, startedAt = startedAt, finishedAt = finishedAt)

    private fun set(sessionId: Long, exerciseId: Long, number: Int, doneAt: Long = 100L + number) = WorkoutSet(
        sessionId = sessionId, exerciseId = exerciseId, setNumber = number, doneAt = doneAt,
        exerciseName = "Supino", reps = 10, load = "20kg",
    )

    @Test
    fun `a mesma serie de novo nao cria linha nem falha`() = runTest {
        val sessionId = dao.insertSession(session(routineId = 1, startedAt = 10))

        val first = dao.insertSet(set(sessionId, exerciseId = 7, number = 1))
        val again = dao.insertSet(set(sessionId, exerciseId = 7, number = 1, doneAt = 999))

        assertTrue(first > 0)
        assertEquals(-1L, again)
        val sets = dao.setsOf(sessionId)
        assertEquals(1, sets.size)
        assertEquals("a primeira gravação fica", 101L, sets.single().doneAt)
    }

    @Test
    fun `outro numero, outro exercicio ou outra sessao sao series diferentes`() = runTest {
        val a = dao.insertSession(session(routineId = 1, startedAt = 10))
        val b = dao.insertSession(session(routineId = 2, startedAt = 20, finishedAt = 30))

        // Na ordem em que foram feitas (doneAt), que é a ordem da consulta.
        dao.insertSet(set(a, exerciseId = 7, number = 1, doneAt = 201))
        dao.insertSet(set(a, exerciseId = 7, number = 2, doneAt = 202))
        dao.insertSet(set(a, exerciseId = 8, number = 1, doneAt = 203))
        dao.insertSet(set(b, exerciseId = 7, number = 1, doneAt = 204))

        assertEquals(3, dao.setsOf(a).size)
        assertEquals(1, dao.setsOf(b).size)
        assertEquals(listOf(1 to 7L, 2 to 7L, 1 to 8L), dao.setsOf(a).map { it.setNumber to it.exerciseId })
    }

    @Test
    fun `descartar apaga a sessao e as series dela, e so dela`() = runTest {
        val kept = dao.insertSession(session(routineId = 1, startedAt = 10, finishedAt = 20))
        val discarded = dao.insertSession(session(routineId = 1, startedAt = 30))
        dao.insertSet(set(kept, exerciseId = 7, number = 1))
        dao.insertSet(set(discarded, exerciseId = 7, number = 1))
        dao.insertSet(set(discarded, exerciseId = 7, number = 2))

        dao.discard(discarded)

        assertNull(dao.sessionById(discarded))
        assertTrue(dao.setsOf(discarded).isEmpty())
        assertEquals(listOf(kept), dao.allSessions().map { it.id })
        assertEquals(1, dao.allSets().size)
    }

    @Test
    fun `em andamento e a sessao sem fim`() = runTest {
        dao.insertSession(session(routineId = 1, startedAt = 10, finishedAt = 20))
        assertNull(dao.inProgress())
        assertNull(dao.observeInProgress().first())

        val open = dao.insertSession(session(routineId = 2, startedAt = 30))

        assertEquals(open, dao.inProgress()?.id)
        assertEquals(open, dao.observeInProgress().first()?.id)
    }

    @Test
    fun `ultimo treino por rotina e o encerrado mais recente, sem o em andamento`() = runTest {
        dao.insertSession(session(routineId = 1, startedAt = 10, finishedAt = 20))
        val last1 = dao.insertSession(session(routineId = 1, startedAt = 30, finishedAt = 40))
        dao.insertSession(session(routineId = 1, startedAt = 50)) // em andamento: não conta
        val last2 = dao.insertSession(session(routineId = 2, startedAt = 5, finishedAt = 60))
        dao.insertSession(session(routineId = 3, startedAt = 70)) // só em andamento: rotina fica de fora
        // Rotina apagada continua no histórico: a consulta não depende da tabela de rotinas.
        val gone = dao.insertSession(session(routineId = 99, startedAt = 1, finishedAt = 2, name = "Apagada"))

        val last = dao.observeLastFinishedByRoutine().first().associate { it.routineId to it.id }

        assertEquals(mapOf(1L to last1, 2L to last2, 99L to gone), last)
        assertEquals(last1, dao.lastFinished(1)?.id)
        assertNull(dao.lastFinished(3))
    }

    @Test
    fun `ultimo treino com fim empatado fica com o de id maior`() = runTest {
        dao.insertSession(session(routineId = 1, startedAt = 10, finishedAt = 40))
        val newer = dao.insertSession(session(routineId = 1, startedAt = 20, finishedAt = 40))

        assertEquals(listOf(newer), dao.observeLastFinishedByRoutine().first().map { it.id })
        assertEquals(newer, dao.lastFinished(1)?.id)
    }
}
