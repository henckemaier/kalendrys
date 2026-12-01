package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.WorkoutSet
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Casos extras da regra do treino e da conta do descanso (v1.12.0, ADR-0004 4.2 e 5.2), além do
 * [WorkoutRulesTest]: um treino inteiro simulado com marcações e desmarcações sorteadas (semente
 * fixa) conferindo as invariantes a cada passo, dados estranhos (série repetida, buraco, séries
 * zeradas ou negativas) e os limites da conta do descanso.
 */
class WorkoutRulesExtrasTest {

    private fun exercise(id: Long, sets: Int, rest: Int? = 60) = ExerciseItem(
        id = id, routineId = 1, name = "Ex $id", sets = sets, reps = 10, load = null, restSeconds = rest, position = id.toInt(), createdAt = 0,
    )

    private fun done(exerciseId: Long, number: Int, doneAt: Long = 0) = WorkoutSet(
        sessionId = 1, exerciseId = exerciseId, setNumber = number, doneAt = doneAt, exerciseName = "Ex $exerciseId", reps = 10,
    )

    // ---- Treino simulado ----

    @Test
    fun `treino simulado - marcando so a proxima e desmarcando so a ultima, as contas fecham a cada passo`() {
        val random = Random(52)
        repeat(200) {
            val exercises = List(random.nextInt(1, 5)) { exercise(it + 1L, sets = random.nextInt(1, 6), rest = listOf(null, 0, 30, 90).random(random)) }
            val total = exercises.sumOf { it.sets }
            var sets = emptyList<WorkoutSet>()
            var steps = 0
            while (!WorkoutRules.isComplete(exercises, sets) && steps++ < 500) {
                val exercise = exercises.random(random)
                val undoable = WorkoutRules.undoableSet(exercise.id, sets)
                if (undoable != null && random.nextInt(4) == 0) {
                    sets = sets.filterNot { it.exerciseId == exercise.id && it.setNumber == undoable }
                } else {
                    val next = WorkoutRules.nextSet(exercise, sets) ?: continue
                    val rest = WorkoutRules.restAfterMark(exercise, next, exercises, sets)
                    val after = sets + done(exercise.id, next, doneAt = random.nextLong(0, 1_000)) // instantes fora de ordem
                    // Descansa se, e só se, há descanso cadastrado maior que zero e o treino não acabou com esta série.
                    val expectsRest = (exercise.restSeconds ?: 0) > 0 && !WorkoutRules.isComplete(exercises, after)
                    assertEquals(if (expectsRest) exercise.restSeconds else null, rest)
                    sets = after
                }
                // Invariantes: séries de cada exercício são 1..k, o que falta fecha com o cadastrado, a próxima é k+1.
                for (e in exercises) {
                    val numbers = WorkoutRules.doneNumbers(e.id, sets)
                    assertEquals((1..numbers.size).toSet(), numbers)
                    assertEquals(e.sets - numbers.size, WorkoutRules.remaining(e, sets))
                    assertEquals(if (numbers.size < e.sets) numbers.size + 1 else null, WorkoutRules.nextSet(e, sets))
                    assertEquals(numbers.size.takeIf { it > 0 }, WorkoutRules.undoableSet(e.id, sets))
                }
                assertEquals(sets.size == total, WorkoutRules.isComplete(exercises, sets))
            }
            assertTrue("o treino simulado tem de acabar", WorkoutRules.isComplete(exercises, sets))
            assertEquals(total, sets.size)
        }
    }

    @Test
    fun `desmarcar a serie que completou o treino o reabre, e remarcar volta a nao descansar`() {
        val a = exercise(1, sets = 2)
        val b = exercise(2, sets = 1)
        val all = listOf(done(1, 1), done(1, 2), done(2, 1))
        assertTrue(WorkoutRules.isComplete(listOf(a, b), all))

        val reopened = all.filterNot { it.exerciseId == 1L && it.setNumber == 2 }

        assertFalse(WorkoutRules.isComplete(listOf(a, b), reopened))
        assertEquals(2, WorkoutRules.nextSet(a, reopened))
        assertNull(WorkoutRules.restAfterMark(a, 2, listOf(a, b), reopened))
        // Enquanto falta outra série no treino, a mesma marcação descansa.
        assertEquals(60, WorkoutRules.restAfterMark(a, 2, listOf(a, b), listOf(done(1, 1))))
    }

    // ---- Dados estranhos ----

    @Test
    fun `serie repetida na lista conta uma vez`() {
        val a = exercise(1, sets = 3)
        val sets = listOf(done(1, 1), done(1, 1), done(1, 2), done(1, 2))

        assertEquals(setOf(1, 2), WorkoutRules.doneNumbers(1, sets))
        assertEquals(1, WorkoutRules.remaining(a, sets))
        assertEquals(3, WorkoutRules.nextSet(a, sets))
        assertEquals(2, WorkoutRules.undoableSet(1, sets))
    }

    @Test
    fun `buraco nas series - a proxima e a do buraco e a desmarcavel e a de maior numero`() {
        val a = exercise(1, sets = 4)
        val sets = listOf(done(1, 1), done(1, 3))

        assertEquals(2, WorkoutRules.nextSet(a, sets))
        assertEquals(3, WorkoutRules.undoableSet(1, sets))
        assertEquals(2, WorkoutRules.remaining(a, sets))
        assertFalse(WorkoutRules.isComplete(listOf(a), sets))
    }

    @Test
    fun `exercicio com series zeradas ou negativas nao tem o que marcar e nao segura o treino`() {
        val zero = exercise(1, sets = 0)
        val negative = exercise(2, sets = -3)
        val normal = exercise(3, sets = 1)

        for (e in listOf(zero, negative)) {
            assertEquals(0, WorkoutRules.remaining(e, emptyList()))
            assertNull(WorkoutRules.nextSet(e, emptyList()))
        }
        assertFalse(WorkoutRules.isComplete(listOf(zero, negative, normal), emptyList()))
        assertTrue(WorkoutRules.isComplete(listOf(zero, negative, normal), listOf(done(3, 1))))
        // A única série de verdade completa o treino: sem descanso.
        assertNull(WorkoutRules.restAfterMark(normal, 1, listOf(zero, negative, normal), emptyList()))
    }

    @Test
    fun `serie de numero zero, negativo ou acima do cadastrado nao conta para o que falta`() {
        val a = exercise(1, sets = 2)
        val sets = listOf(done(1, 0), done(1, -1), done(1, 7))

        assertEquals(2, WorkoutRules.remaining(a, sets))
        assertEquals(1, WorkoutRules.nextSet(a, sets))
        assertFalse(WorkoutRules.isComplete(listOf(a), sets))
    }

    @Test
    fun `descanso negativo cadastrado vale como sem descanso`() {
        val a = exercise(1, sets = 3, rest = -20)

        assertNull(WorkoutRules.restAfterMark(a, 1, listOf(a), emptyList()))
    }

    @Test
    fun `a marcacao que completa o proprio exercicio ainda descansa se falta serie em outro`() {
        val a = exercise(1, sets = 1, rest = 45)
        val b = exercise(2, sets = 2, rest = null)

        assertEquals(45, WorkoutRules.restAfterMark(a, 1, listOf(a, b), emptyList()))
        assertEquals(45, WorkoutRules.restAfterMark(a, 1, listOf(a, b), listOf(done(2, 1))))
        assertNull(WorkoutRules.restAfterMark(a, 1, listOf(a, b), listOf(done(2, 1), done(2, 2))))
    }

    // ---- Conta do descanso ----

    @Test
    fun `descanso - o que falta nunca e negativo e nunca passa do que foi pedido se o relogio so anda para a frente`() {
        val random = Random(4)
        repeat(500) {
            val now = random.nextLong(0, 4_000_000_000_000)
            val rest = random.nextInt(0, 3_600)
            val end = RestTimer.endsAt(now, rest)
            val later = now + random.nextLong(0, 7_200_000)

            val remaining = RestTimer.remainingMillis(end, later)

            assertTrue(remaining >= 0)
            assertTrue(remaining <= rest * 1_000L)
            assertEquals("em curso se, e só se, ainda falta", remaining > 0, RestTimer.isRunning(end, later))
        }
    }

    @Test
    fun `descanso - limites da conta`() {
        assertEquals("descanso negativo não volta no tempo", 1_000L, RestTimer.endsAt(1_000, -30))
        assertEquals(1_000L, RestTimer.endsAt(1_000, 0))
        assertFalse("descanso de zero segundo já nasce vencido", RestTimer.isRunning(RestTimer.endsAt(1_000, 0), 1_000))
        assertEquals("um dia inteiro não estoura a conta", 86_400_000L, RestTimer.endsAt(0, 86_400))
        assertEquals(Int.MAX_VALUE * 1_000L, RestTimer.endsAt(0, Int.MAX_VALUE))
        assertEquals(1L, RestTimer.remainingMillis(1_001, 1_000))
        assertEquals(0L, RestTimer.remainingMillis(1_000, 1_000))
        assertTrue(RestTimer.isRunning(1_001, 1_000))
        assertFalse(RestTimer.isRunning(1_000, 1_000))
        assertFalse(RestTimer.isRunning(null, Long.MIN_VALUE))
    }

    @Test
    fun `mais 30 s soma sempre 30 s, tambem sobre um fim que ja passou`() {
        var end = RestTimer.endsAt(10_000, 60)
        repeat(5) { end = RestTimer.extended(end) }

        assertEquals(10_000L + 60_000 + 5 * RestTimer.EXTEND_MILLIS, end)
        assertEquals(30_000L, RestTimer.EXTEND_MILLIS)
        // A conta é pura: quem impede "+30 s" sobre descanso vencido é o repositório.
        assertEquals(30_500L, RestTimer.extended(500))
    }
}
