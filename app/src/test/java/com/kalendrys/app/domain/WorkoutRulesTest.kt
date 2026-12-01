package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.WorkoutSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A regra do treino (v1.12.0, ADR-0004 4.2 e 5.2), pura, por caso da 5.2. */
class WorkoutRulesTest {

    private fun exercise(id: Long, sets: Int, rest: Int? = 60) = ExerciseItem(
        id = id, routineId = 1, name = "Ex $id", sets = sets, reps = 10, load = null, restSeconds = rest, position = id.toInt(), createdAt = 0,
    )

    private fun done(exerciseId: Long, number: Int, doneAt: Long = 100L * number) = WorkoutSet(
        sessionId = 1, exerciseId = exerciseId, setNumber = number, doneAt = doneAt, exerciseName = "Ex $exerciseId", reps = 10,
    )

    private val a = exercise(1, sets = 3)
    private val b = exercise(2, sets = 2)

    @Test
    fun `sem nada feito falta tudo e a proxima e a 1`() {
        assertEquals(3, WorkoutRules.remaining(a, emptyList()))
        assertEquals(1, WorkoutRules.nextSet(a, emptyList()))
        assertNull(WorkoutRules.undoableSet(a.id, emptyList()))
        assertFalse(WorkoutRules.isComplete(listOf(a, b), emptyList()))
    }

    @Test
    fun `exercicios em qualquer ordem, series do exercicio em ordem`() {
        val sets = listOf(done(2, 1), done(1, 1), done(1, 2))

        assertEquals(1, WorkoutRules.remaining(a, sets))
        assertEquals(3, WorkoutRules.nextSet(a, sets))
        assertEquals(2, WorkoutRules.nextSet(b, sets))
        assertEquals(2, WorkoutRules.undoableSet(a.id, sets))
        assertEquals(1, WorkoutRules.undoableSet(b.id, sets))
    }

    @Test
    fun `series contadas pelo numero, nao pela ordem dos instantes (relogio para tras)`() {
        // A série 2 foi feita "antes" da 1 pelo relógio: continua sendo a 2, e a desmarcável é a 2.
        val sets = listOf(done(1, 1, doneAt = 900), done(1, 2, doneAt = 100))

        assertEquals(3, WorkoutRules.nextSet(a, sets))
        assertEquals(2, WorkoutRules.undoableSet(a.id, sets))
        assertEquals(1, WorkoutRules.remaining(a, sets))
    }

    @Test
    fun `treino acaba quando nenhum exercicio tem serie faltando`() {
        val all = listOf(done(1, 1), done(1, 2), done(1, 3), done(2, 1), done(2, 2))

        assertTrue(WorkoutRules.isComplete(listOf(a, b), all))
        assertNull(WorkoutRules.nextSet(a, all))
        assertEquals(0, WorkoutRules.remaining(b, all))
    }

    @Test
    fun `treino sem exercicio nao acaba`() {
        assertFalse(WorkoutRules.isComplete(emptyList(), emptyList()))
    }

    @Test
    fun `marcacao em exercicio com descanso inicia o descanso cadastrado`() {
        assertEquals(60, WorkoutRules.restAfterMark(a, 1, listOf(a, b), emptyList()))
    }

    @Test
    fun `sem descanso cadastrado ou com descanso zero nao ha temporizador`() {
        val noRest = exercise(3, sets = 2, rest = null)
        val zero = exercise(4, sets = 2, rest = 0)

        assertNull(WorkoutRules.restAfterMark(noRest, 1, listOf(noRest, zero), emptyList()))
        assertNull(WorkoutRules.restAfterMark(zero, 1, listOf(noRest, zero), emptyList()))
    }

    @Test
    fun `a serie que completa o treino nao inicia descanso`() {
        val before = listOf(done(1, 1), done(1, 2), done(1, 3), done(2, 1))

        assertNull(WorkoutRules.restAfterMark(b, 2, listOf(a, b), before))
        // A última série de UM exercício, com o treino ainda aberto, inicia.
        assertEquals(60, WorkoutRules.restAfterMark(a, 3, listOf(a, b), listOf(done(1, 1), done(1, 2))))
    }

    @Test
    fun `exercicio de uma serie so - a unica serie completa e nao descansa`() {
        val single = exercise(5, sets = 1, rest = 90)

        assertEquals(1, WorkoutRules.nextSet(single, emptyList()))
        assertNull(WorkoutRules.restAfterMark(single, 1, listOf(single), emptyList()))
        assertTrue(WorkoutRules.isComplete(listOf(single), listOf(done(5, 1))))
    }

    @Test
    fun `serie de exercicio que nao existe mais nao conta nem quebra`() {
        val sets = listOf(done(99, 1), done(99, 2), done(1, 1))

        assertEquals(2, WorkoutRules.remaining(a, sets))
        assertFalse(WorkoutRules.isComplete(listOf(a), sets))
        assertEquals(2, WorkoutRules.undoableSet(99, sets))
    }

    @Test
    fun `exercicio editado para menos series no meio - o que passou nao conta e ele acaba`() {
        val sets = listOf(done(1, 1), done(1, 2), done(1, 3))
        val shrunk = exercise(1, sets = 2)

        assertEquals(0, WorkoutRules.remaining(shrunk, sets))
        assertNull(WorkoutRules.nextSet(shrunk, sets))
        assertTrue(WorkoutRules.isComplete(listOf(shrunk), sets))
        assertEquals(3, WorkoutRules.undoableSet(1, sets))
    }
}

/** A conta do descanso (ADR-0004 4.2), com instantes como parâmetro. */
class RestTimerTest {

    @Test
    fun `fim e o agora mais o descanso`() {
        assertEquals(1_000L + 90_000L, RestTimer.endsAt(1_000L, 90))
    }

    @Test
    fun `restante e a diferenca ate o fim, nunca negativo`() {
        val end = RestTimer.endsAt(0L, 60)

        assertEquals(60_000L, RestTimer.remainingMillis(end, 0L))
        assertEquals(1L, RestTimer.remainingMillis(end, 59_999L))
        assertEquals(0L, RestTimer.remainingMillis(end, 60_000L))
        assertEquals(0L, RestTimer.remainingMillis(end, 999_999L))
    }

    @Test
    fun `relogio que anda para tras aumenta o que falta, sem quebrar`() {
        val end = RestTimer.endsAt(10_000L, 30)

        assertEquals(35_000L, RestTimer.remainingMillis(end, 5_000L))
        assertTrue(RestTimer.isRunning(end, 5_000L))
    }

    @Test
    fun `em curso so antes do fim e com fim gravado`() {
        assertTrue(RestTimer.isRunning(100L, 99L))
        assertFalse(RestTimer.isRunning(100L, 100L))
        assertFalse(RestTimer.isRunning(null, 0L))
    }

    @Test
    fun `mais 30 s anda o fim 30 s`() {
        assertEquals(130_000L, RestTimer.extended(100_000L))
        assertEquals(RestTimer.EXTEND_MILLIS, RestTimer.remainingMillis(RestTimer.extended(50L), 50L))
    }
}
