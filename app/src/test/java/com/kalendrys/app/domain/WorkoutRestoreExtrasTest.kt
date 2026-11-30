package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.WorkoutSession
import com.kalendrys.app.data.local.entity.WorkoutSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Casos extras do [WorkoutRestore] (v1.12.0, ADR-0004 4.1), além do [WorkoutRestoreTest]: mais de
 * uma sessão em andamento, série inválida que não pode decidir o instante do fim, sessão encerrada
 * sem séries, e a ordem do arquivo.
 */
class WorkoutRestoreExtrasTest {

    private fun session(id: Long, startedAt: Long = 100, finishedAt: Long? = null, rest: Long? = null) = WorkoutSession(
        id = id, routineId = id * 10, routineName = "Rotina $id", startedAt = startedAt, finishedAt = finishedAt,
        restExerciseId = rest?.let { 10L }, restEndsAt = rest,
    )

    private fun set(id: Long, sessionId: Long, number: Int, doneAt: Long, exerciseId: Long = 10) = WorkoutSet(
        id = id, sessionId = sessionId, exerciseId = exerciseId, setNumber = number, doneAt = doneAt, exerciseName = "Supino", reps = 10, load = "20kg",
    )

    @Test
    fun `duas sessoes em andamento fecham cada uma na sua ultima serie`() {
        val plan = WorkoutRestore.plan(
            listOf(session(1, rest = 9_000), session(2, rest = 8_000)),
            listOf(set(1, 1, 1, 200), set(2, 2, 1, 900), set(3, 1, 2, 300), set(4, 2, 2, 700)),
        )

        assertEquals(listOf(1L to 300L, 2L to 900L), plan.sessions.map { it.id to it.finishedAt })
        assertTrue(plan.sessions.all { it.restExerciseId == null && it.restEndsAt == null })
        assertEquals(4, plan.sets.size)
    }

    @Test
    fun `serie invalida nao decide o instante do fim da sessao em andamento`() {
        // A série de número 0 é a mais recente, mas não entra: o fim é o da última série que entra.
        val plan = WorkoutRestore.plan(listOf(session(1)), listOf(set(1, 1, 1, 200), set(2, 1, 0, 900), set(3, 1, 2, 300)))

        assertEquals(300L, plan.sessions.single().finishedAt)
        assertEquals(listOf(1L, 3L), plan.sets.map { it.id })
    }

    @Test
    fun `serie de outra sessao nao segura uma sessao em andamento sem series`() {
        val plan = WorkoutRestore.plan(
            listOf(session(1), session(2, finishedAt = 500)),
            listOf(set(1, 2, 1, 200), set(2, 404, 1, 300)),
        )

        assertEquals(listOf(2L), plan.sessions.map { it.id })
        assertEquals(listOf(1L), plan.sets.map { it.id })
    }

    @Test
    fun `sessao encerrada sem series entra como esta`() {
        val done = session(1, finishedAt = 500)

        assertEquals(WorkoutRestore.Plan(listOf(done), emptyList()), WorkoutRestore.plan(listOf(done), emptyList()))
    }

    @Test
    fun `sessao encerrada so com series invalidas fica, sem elas`() {
        val done = session(1, finishedAt = 500)

        val plan = WorkoutRestore.plan(listOf(done), listOf(set(1, 1, 0, 200), set(2, 1, -3, 300)))

        assertEquals(listOf(done), plan.sessions)
        assertTrue(plan.sets.isEmpty())
    }

    @Test
    fun `o plano guarda a ordem do arquivo e nao mexe nos outros campos`() {
        val open = session(7, startedAt = 50, rest = 9_000)
        val sets = listOf(set(9, 7, 2, 400), set(3, 2, 1, 150, exerciseId = 11), set(5, 7, 1, 300))

        val plan = WorkoutRestore.plan(listOf(open, session(2, finishedAt = 200)), sets)

        assertEquals(listOf(7L, 2L), plan.sessions.map { it.id })
        assertEquals(sets, plan.sets)
        assertEquals(open.copy(finishedAt = 400, restExerciseId = null, restEndsAt = null), plan.sessions.first())
    }

    @Test
    fun `nenhuma sessao que estava em andamento sai do plano em andamento`() {
        val sessions = (1L..6L).map { session(it, finishedAt = if (it % 2 == 0L) 1_000 + it else null, rest = if (it % 3 == 0L) 9_000 else null) }
        val sets = listOf(set(1, 1, 1, 200), set(2, 3, 1, 300), set(3, 4, 1, 400))

        val plan = WorkoutRestore.plan(sessions, sets)

        assertTrue(plan.sessions.none { it.finishedAt == null })
        // Abertas com série (1 e 3) e todas as encerradas (2, 4 e 6); a 5, aberta e sem série, fica de fora.
        assertEquals(listOf(1L, 2L, 3L, 4L, 6L), plan.sessions.map { it.id })
    }
}
