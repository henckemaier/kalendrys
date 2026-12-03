package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.WorkoutSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** O próximo exercício com série a fazer (v1.13.0, ADR-0005 14.8, item 3), por caso da 14.8. */
class WorkoutRulesNextExerciseTest {

    private fun exercise(id: Long, sets: Int) = ExerciseItem(
        id = id, routineId = 1, name = "Ex $id", sets = sets, reps = 10, load = null, restSeconds = 60, position = id.toInt(), createdAt = 0,
    )

    private fun done(exerciseId: Long, vararg numbers: Int) = numbers.map {
        WorkoutSet(sessionId = 1, exerciseId = exerciseId, setNumber = it, doneAt = 100L * it, exerciseName = "Ex $exerciseId", reps = 10)
    }

    // Índices 0..3, duas séries cada.
    private val exercises = listOf(exercise(1, 2), exercise(2, 2), exercise(3, 2), exercise(4, 2))

    private fun next(done: List<WorkoutSet>, current: Int) = WorkoutRules.nextExerciseWithSetToDo(exercises, done, current)

    @Test
    fun `procura para a frente, pulando os que acabaram`() {
        // O 1 (índice 1) acabou: do 0 vai para o 2.
        assertEquals(2, next(done(2, 1, 2), current = 0))
        // Nada feito: o seguinte.
        assertEquals(1, next(emptyList(), current = 0))
    }

    @Test
    fun `da a volta quando os de depois acabaram`() {
        val sets = done(3, 1, 2) + done(4, 1, 2)
        // Do índice 1, o 2 e o 3 acabaram: volta para o 0.
        assertEquals(0, next(sets, current = 1))
        // Do último, volta para o primeiro.
        assertEquals(0, next(emptyList(), current = 3))
    }

    @Test
    fun `exercicio com serie parcial ainda tem serie a fazer`() {
        assertEquals(1, next(done(2, 1), current = 0))
    }

    @Test
    fun `tudo feito nao tem proximo`() {
        val all = done(1, 1, 2) + done(2, 1, 2) + done(3, 1, 2) + done(4, 1, 2)
        assertNull(next(all, current = 0))
        assertNull(next(all, current = 2))
    }

    @Test
    fun `o atual e o unico com serie a fazer - null`() {
        val others = done(1, 1, 2) + done(2, 1, 2) + done(4, 1, 2)
        assertNull(next(others, current = 2))
    }

    @Test
    fun `indice atual fora da faixa nao quebra e procura do primeiro`() {
        // Fora da faixa nenhum índice é o atual: devolve o primeiro com série a fazer.
        assertEquals(0, next(emptyList(), current = -1))
        assertEquals(0, next(emptyList(), current = 4))
        assertEquals(0, next(emptyList(), current = Int.MAX_VALUE))
        assertEquals(1, next(done(1, 1, 2), current = 99))
        val all = done(1, 1, 2) + done(2, 1, 2) + done(3, 1, 2) + done(4, 1, 2)
        assertNull(next(all, current = -5))
    }

    @Test
    fun `lista vazia - null`() {
        assertNull(WorkoutRules.nextExerciseWithSetToDo(emptyList(), emptyList(), current = 0))
        assertNull(WorkoutRules.nextExerciseWithSetToDo(emptyList(), done(1, 1), current = -1))
    }

    @Test
    fun `exercicio sem serie cadastrada nao tem serie a fazer`() {
        val list = listOf(exercise(1, 2), exercise(2, 0), exercise(3, 1))
        assertEquals(2, WorkoutRules.nextExerciseWithSetToDo(list, emptyList(), current = 0))
    }
}
