package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.WorkoutSet
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Valores de partida de uma série (P87), a normalização e o próximo exercício com série a fazer (v1.13.0,
 * ADR-0005 14.8, itens 2 a 4): casos de borda e um oráculo independente para a procura dando a volta.
 */
class WorkoutSetValuesExtrasTest {

    private fun item(id: Long, sets: Int = 3, reps: Int = 10, load: String? = "20 kg", name: String = "Supino") =
        ExerciseItem(id = id, routineId = 1, name = name, sets = sets, reps = reps, load = load, restSeconds = 60, position = id.toInt(), createdAt = 0)

    private fun done(exerciseId: Long, number: Int, load: String? = null, reps: Int = 7, name: String = "Supino") =
        WorkoutSet(sessionId = 9, exerciseId = exerciseId, setNumber = number, doneAt = number.toLong(), exerciseName = name, reps = reps, load = load)

    // --- Valores de partida ---------------------------------------------------------------------------

    @Test
    fun `a mesma serie vale mesmo com a lista fora de ordem e misturada com outros exercicios`() {
        val last = listOf(done(2, 1, "50 kg"), done(1, 3, "26 kg"), done(1, 1, "22 kg"), done(2, 2, "55 kg"), done(1, 2, "24 kg"))
        val supino = item(1)

        assertEquals(listOf("22 kg", "24 kg", "26 kg"), (1..3).map { WorkoutSetValues.starting(supino, it, last).load })
        assertEquals(listOf("50 kg", "55 kg", "55 kg"), (1..3).map { WorkoutSetValues.starting(item(2), it, last).load })
    }

    @Test
    fun `serie que nao houve la parte da de MAIOR numero feita, nao da ultima da lista`() {
        // Série 4 marcada antes da 2 na lista (o relógio andou para trás): vale o número.
        val last = listOf(done(1, 1, "22 kg"), done(1, 4, "28 kg"), done(1, 2, "24 kg"))

        assertEquals("28 kg", WorkoutSetValues.starting(item(1, sets = 6), 3, last).load)
        assertEquals("28 kg", WorkoutSetValues.starting(item(1, sets = 6), 6, last).load)
    }

    @Test
    fun `peso em branco na serie escolhida cai para a rotina, mesmo havendo peso em outra serie de la`() {
        val last = listOf(done(1, 1, "22 kg"), done(1, 2, "   "), done(1, 3, null))
        val supino = item(1, sets = 5)

        assertEquals("22 kg", WorkoutSetValues.starting(supino, 1, last).load)
        assertEquals("20 kg", WorkoutSetValues.starting(supino, 2, last).load)
        assertEquals("20 kg", WorkoutSetValues.starting(supino, 3, last).load)
        assertEquals("a 4 não houve: a de maior número (3) está sem peso", "20 kg", WorkoutSetValues.starting(supino, 4, last).load)
    }

    @Test
    fun `o exercicio e reconhecido pelo id - outro com o mesmo nome parte da rotina`() {
        val last = listOf(done(1, 1, "40 kg", name = "Supino"))

        assertEquals("20 kg", WorkoutSetValues.starting(item(2, name = "Supino"), 1, last).load)
        assertEquals("o nome mudou, o id é o mesmo", "40 kg", WorkoutSetValues.starting(item(1, name = "Supino reto"), 1, last).load)
    }

    @Test
    fun `os valores de partida saem normalizados - rotina fora da faixa e pesos com espacos`() {
        assertEquals(SetValues(1, null), WorkoutSetValues.starting(item(1, reps = 0, load = "   "), 1, emptyList()))
        assertEquals(SetValues(999, "20 kg"), WorkoutSetValues.starting(item(1, reps = 5_000, load = "  20 kg "), 1, emptyList()))
        assertEquals(SetValues(10, "corporal"), WorkoutSetValues.starting(item(1), 1, listOf(done(1, 1, "  corporal\t"))))
        assertEquals("texto estranho passa como está", "2x10 kg | cada", WorkoutSetValues.starting(item(1), 1, listOf(done(1, 1, "2x10 kg | cada"))).load)
        assertNull("sem peso lá e sem peso na rotina", WorkoutSetValues.starting(item(1, load = null), 2, listOf(done(1, 2, null))).load)
    }

    @Test
    fun `repeticoes de la nunca entram, em nenhuma serie`() {
        val last = (1..3).map { done(1, it, "30 kg", reps = 3) }

        assertEquals(listOf(12, 12, 12, 12), (1..4).map { WorkoutSetValues.starting(item(1, sets = 4, reps = 12), it, last).reps })
    }

    // --- Normalização ---------------------------------------------------------------------------------

    @Test
    fun `normalizar - extremos e repetir nao muda mais nada`() {
        assertEquals(SetValues(1, null), SetValues(Int.MIN_VALUE, null).normalized())
        assertEquals(SetValues(999, "x"), SetValues(Int.MAX_VALUE, "\t x \n").normalized())
        assertEquals(SetValues(1, null), SetValues(-3, "").normalized())
        val random = Random(20261203)
        repeat(300) {
            val load = listOf(null, "", " ", "20 kg", "  12,5  ", "corporal ", " a | b ")[random.nextInt(7)]
            val once = SetValues(random.nextInt(-50, 1_200), load).normalized()
            assertEquals(once, once.normalized())
            assertEquals(true, once.reps in 1..999)
            val text = once.load
            assertEquals("peso aparado e nunca em branco", true, text == null || (text.isNotEmpty() && text == text.trim()))
        }
    }

    // --- Próximo exercício com série a fazer ----------------------------------------------------------

    /** Oráculo: anda de um em um a partir do atual, dando a volta, sem a conta de módulo da regra. */
    private fun expectedNext(sets: List<Int>, doneNumbers: List<Set<Int>>, current: Int): Int? {
        val size = sets.size
        if (size == 0) return null
        fun toDo(i: Int) = (1..sets[i]).any { it !in doneNumbers[i] }
        val order = if (current in 0 until size) {
            ((current + 1) until size).toList() + (0 until current).toList()
        } else {
            (0 until size).toList()
        }
        return order.firstOrNull { toDo(it) }
    }

    @Test
    fun `proximo exercicio - 2000 treinos sorteados contra o oraculo`() {
        val random = Random(1130)
        repeat(2_000) { round ->
            val size = random.nextInt(0, 7)
            val sets = List(size) { random.nextInt(0, 4) }
            // Séries feitas: algumas dentro do cadastro, algumas de número acima dele (exercício editado no meio).
            val doneNumbers = List(size) { i -> (1..sets[i] + 2).filter { random.nextInt(100) < 55 }.toSet() }
            val exercises = List(size) { i -> item(id = 10L + i, sets = sets[i]) }
            // Séries de um exercício que não está mais na rotina não contam.
            val doneSets = doneNumbers.flatMapIndexed { i, numbers -> numbers.map { done(10L + i, it) } } + done(999, 1) + done(999, 2)
            val current = random.nextInt(-2, size + 2)

            assertEquals(
                "rodada $round: séries $sets, feitas $doneNumbers, atual $current",
                expectedNext(sets, doneNumbers, current),
                WorkoutRules.nextExerciseWithSetToDo(exercises, doneSets.shuffled(random), current),
            )
        }
    }

    @Test
    fun `proximo exercicio - nunca devolve o atual nem um que acabou, e so da null quando nao ha outro`() {
        val random = Random(77)
        repeat(1_000) {
            val size = random.nextInt(1, 6)
            val exercises = List(size) { i -> item(id = 1L + i, sets = random.nextInt(1, 4)) }
            val doneSets = exercises.flatMap { e -> (1..e.sets).filter { random.nextBoolean() }.map { n -> done(e.id, n) } }
            val current = random.nextInt(0, size)

            val next = WorkoutRules.nextExerciseWithSetToDo(exercises, doneSets, current)

            val others = exercises.indices.filter { it != current && WorkoutRules.nextSet(exercises[it], doneSets) != null }
            if (next == null) {
                assertEquals("null só sem outro com série a fazer", emptyList<Int>(), others)
            } else {
                assertEquals("o devolvido é outro e tem série a fazer", true, next in others)
            }
        }
    }
}
