package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.WorkoutSession
import com.kalendrys.app.data.local.entity.WorkoutSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** O que do treino de um backup entra no banco (v1.12.0, ADR-0004 4.1). */
class WorkoutRestoreTest {

    private fun session(id: Long, finishedAt: Long? = null, restEndsAt: Long? = null) = WorkoutSession(
        id = id, routineId = 1, routineName = "Força", startedAt = 100, finishedAt = finishedAt,
        restExerciseId = restEndsAt?.let { 10L }, restEndsAt = restEndsAt,
    )

    private fun set(id: Long, sessionId: Long, number: Int, doneAt: Long) = WorkoutSet(
        id = id, sessionId = sessionId, exerciseId = 10, setNumber = number, doneAt = doneAt, exerciseName = "Supino", reps = 10,
    )

    @Test
    fun `sessao encerrada entra como esta, com as series`() {
        val done = session(1, finishedAt = 500)
        val sets = listOf(set(1, 1, 1, 200), set(2, 1, 2, 300))

        assertEquals(WorkoutRestore.Plan(listOf(done), sets), WorkoutRestore.plan(listOf(done), sets))
    }

    @Test
    fun `sessao encerrada com descanso no arquivo volta sem descanso, com o resto igual (A1)`() {
        val done = session(1, finishedAt = 500, restEndsAt = 9_000)
        val sets = listOf(set(1, 1, 1, 200))

        val plan = WorkoutRestore.plan(listOf(done), sets)

        assertEquals(listOf(done.copy(restExerciseId = null, restEndsAt = null)), plan.sessions)
        assertEquals(500L, plan.sessions.single().finishedAt)
        assertEquals(sets, plan.sets)
    }

    @Test
    fun `nenhuma sessao restaurada traz descanso`() {
        val plan = WorkoutRestore.plan(
            listOf(session(1, finishedAt = 500, restEndsAt = 9_000), session(2, restEndsAt = 9_500), session(3, finishedAt = 50)),
            listOf(set(1, 2, 1, 700)),
        )

        assertEquals(listOf(1L, 2L, 3L), plan.sessions.map { it.id })
        assertTrue(plan.sessions.all { it.restExerciseId == null && it.restEndsAt == null })
    }

    @Test
    fun `em andamento com series fecha na ultima serie e perde o descanso`() {
        val plan = WorkoutRestore.plan(
            listOf(session(1, restEndsAt = 9_000)),
            listOf(set(1, 1, 1, 200), set(2, 1, 2, 700), set(3, 1, 3, 400)),
        )

        val restored = plan.sessions.single()
        assertEquals(700L, restored.finishedAt)
        assertEquals(null, restored.restExerciseId)
        assertEquals(null, restored.restEndsAt)
        assertEquals(100L, restored.startedAt)
        assertEquals(3, plan.sets.size)
    }

    @Test
    fun `em andamento sem series nao entra`() {
        val plan = WorkoutRestore.plan(listOf(session(1, restEndsAt = 9_000), session(2, finishedAt = 50)), emptyList())

        assertEquals(listOf(2L), plan.sessions.map { it.id })
    }

    @Test
    fun `em andamento so com serie invalida conta como sem series`() {
        val plan = WorkoutRestore.plan(listOf(session(1)), listOf(set(1, 1, 0, 200)))

        assertTrue(plan.sessions.isEmpty())
        assertTrue(plan.sets.isEmpty())
    }

    @Test
    fun `serie sem sessao ou com numero menor que 1 nao entra`() {
        val plan = WorkoutRestore.plan(
            listOf(session(1, finishedAt = 500)),
            listOf(set(1, 1, 1, 200), set(2, 404, 1, 200), set(3, 1, 0, 200), set(4, 1, -1, 200)),
        )

        assertEquals(listOf(1L), plan.sets.map { it.id })
    }

    @Test
    fun `O2 - serie repetida sai antes da conta do fim da sessao em andamento`() {
        // A repetida (mesma sessão, exercício e número) tem o maior instante: não pode virar o fim.
        val plan = WorkoutRestore.plan(
            listOf(session(1, restEndsAt = 9_000)),
            listOf(set(1, 1, 1, 200), set(2, 1, 2, 300), set(3, 1, 1, 900)),
        )

        assertEquals(300L, plan.sessions.single().finishedAt)
        assertEquals("fica a primeira", listOf(1L, 2L), plan.sets.map { it.id })
    }

    @Test
    fun `nada no arquivo, nada no plano`() {
        assertEquals(WorkoutRestore.Plan(emptyList(), emptyList()), WorkoutRestore.plan(emptyList(), emptyList()))
    }
}
