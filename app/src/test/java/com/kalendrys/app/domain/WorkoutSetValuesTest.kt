package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.WorkoutSet
import org.junit.Assert.assertEquals
import org.junit.Test

/** Valores de partida e normalização de uma série (v1.13.0, ADR-0005 14.8, itens 2 e 4 do domínio; P87). */
class WorkoutSetValuesTest {

    private val bench = ExerciseItem(
        id = 7, routineId = 1, name = "Supino", sets = 3, reps = 10, load = "20 kg", restSeconds = 60,
        position = 0, createdAt = 0,
    )

    private fun done(exerciseId: Long, setNumber: Int, reps: Int, load: String?) = WorkoutSet(
        sessionId = 99, exerciseId = exerciseId, setNumber = setNumber, doneAt = setNumber * 1000L,
        exerciseName = "x", reps = reps, load = load,
    )

    @Test
    fun `mesma serie no ultimo treino - o peso dela, as repeticoes da rotina`() {
        val last = listOf(done(7, 1, 12, "22 kg"), done(7, 2, 8, "24 kg"), done(7, 3, 6, "26 kg"))
        assertEquals(SetValues(10, "24 kg"), WorkoutSetValues.starting(bench, 2, last))
        assertEquals(SetValues(10, "26 kg"), WorkoutSetValues.starting(bench, 3, last))
    }

    @Test
    fun `menos series no ultimo treino - o peso da ultima feita do exercicio`() {
        val last = listOf(done(7, 1, 10, "22 kg"), done(7, 2, 10, "24 kg"))
        assertEquals(SetValues(10, "24 kg"), WorkoutSetValues.starting(bench, 3, last))
    }

    @Test
    fun `exercicio ausente do ultimo treino, ou sem ultimo treino - o peso da rotina`() {
        val other = listOf(done(8, 1, 10, "50 kg"))
        assertEquals(SetValues(10, "20 kg"), WorkoutSetValues.starting(bench, 1, other))
        assertEquals(SetValues(10, "20 kg"), WorkoutSetValues.starting(bench, 1, emptyList()))
    }

    @Test
    fun `serie sem peso no ultimo treino nao conta - parte do peso da rotina (A1)`() {
        assertEquals(SetValues(10, "20 kg"), WorkoutSetValues.starting(bench, 1, listOf(done(7, 1, 10, null))))
        assertEquals(SetValues(10, "20 kg"), WorkoutSetValues.starting(bench, 1, listOf(done(7, 1, 10, "  "))))
        // Menos series la e a ultima feita sem peso: tambem a rotina.
        assertEquals(SetValues(10, "20 kg"), WorkoutSetValues.starting(bench, 2, listOf(done(7, 1, 10, null))))
    }

    @Test
    fun `repeticoes sempre da rotina, mesmo com outras no ultimo treino`() {
        val last = listOf(done(7, 1, 3, "22 kg"))
        assertEquals(10, WorkoutSetValues.starting(bench, 1, last).reps)
    }

    @Test
    fun `normalizacao - repeticoes de 1 a 999, peso aparado e em branco vira sem peso`() {
        assertEquals(SetValues(1, null), SetValues(0, "   ").normalized())
        assertEquals(SetValues(1, "20 kg"), SetValues(-5, "  20 kg ").normalized())
        assertEquals(SetValues(999, null), SetValues(5000, "").normalized())
        assertEquals(SetValues(12, "corporal"), SetValues(12, "corporal").normalized())
        assertEquals(SetValues(12, null), SetValues(12, null).normalized())
    }
}
