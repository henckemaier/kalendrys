package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.SavedExercise
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A regra única de gravação de um exercício (v1.10.0, T2): criação da rotina, edição e salvos. */
class ExerciseFieldsTest {

    @Test
    fun `normalizar apara o nome, prende series e repeticoes em 1 e limpa carga e descanso invalidos`() {
        val fields = ExerciseFields(name = "  Supino  ", sets = 0, reps = -3, load = "   ", restSeconds = -1).normalized()

        assertEquals("Supino", fields.name)
        assertEquals(1, fields.sets)
        assertEquals(1, fields.reps)
        assertNull(fields.load)
        assertNull(fields.restSeconds)
    }

    @Test
    fun `normalizar mantem os valores validos`() {
        val fields = ExerciseFields(name = "Remada", sets = 4, reps = 12, load = " 30kg ", restSeconds = 0).normalized()

        assertEquals(ExerciseFields("Remada", 4, 12, "30kg", 0), fields)
    }

    @Test
    fun `sem nome nao vale`() {
        assertFalse(ExerciseFields(name = "   ", sets = 3, reps = 10).isValid)
        assertTrue(ExerciseFields(name = "Prancha", sets = 3, reps = 10).isValid)
    }

    @Test
    fun `vira exercicio da rotina normalizado e volta pelos mesmos campos`() {
        val item = ExerciseFields(" Agachamento ", 3, 10, "20kg", 60).toItem(routineId = 7, position = 2, createdAt = 99L)

        assertEquals(ExerciseItem(routineId = 7, name = "Agachamento", sets = 3, reps = 10, load = "20kg", restSeconds = 60, position = 2, createdAt = 99L), item)
        assertEquals(ExerciseFields("Agachamento", 3, 10, "20kg", 60), ExerciseFields.of(item))
    }

    // --- Guia "Como fazer" (v1.12.0, W1, ADR-0004 4.1) ---------------------------------------------

    @Test
    fun `guia - vazio por padrao, aparado no normalizar, e em branco vira vazio`() {
        assertEquals("", ExerciseFields("Supino", 3, 10).guide)
        assertEquals("Desça devagar.", ExerciseFields("Supino", 3, 10, guide = "  Desça devagar.\n ").normalized().guide)
        assertEquals("", ExerciseFields("Supino", 3, 10, guide = " \n\t ").normalized().guide)
    }

    @Test
    fun `guia - vai para o exercicio da rotina e volta, e vem do salvo`() {
        val item = ExerciseFields("Remada", 3, 12, guide = " Puxe com os cotovelos. ").toItem(routineId = 1, position = 0, createdAt = 5L)
        assertEquals("Puxe com os cotovelos.", item.guide)
        assertEquals("Puxe com os cotovelos.", ExerciseFields.of(item).guide)

        val saved = SavedExercise(id = 3, name = "Prancha", sets = 3, reps = 1, restSeconds = 30, createdAt = 1L, guide = "Corpo reto.")
        assertEquals(ExerciseFields("Prancha", 3, 1, null, 30, "Corpo reto."), ExerciseFields.of(saved))
    }

    @Test
    fun `guia - texto interno fica como o usuario escreveu`() {
        val guide = "1. Pés na largura do ombro.\n2. Desça até 90°."
        assertEquals(guide, ExerciseFields("Agachamento", 4, 6, guide = guide).normalized().guide)
    }
}
