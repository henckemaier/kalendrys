package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.WorkoutSet

/**
 * Os valores de uma série do treino (v1.13.0, ADR-0005 14.8): as repetições FEITAS e o peso usado (texto
 * livre, como no editor; null = sem peso). Lógica pura.
 */
data class SetValues(val reps: Int, val load: String?) {

    /**
     * A normalização única dos valores de uma série (14.8, item 4 do domínio), igual à do editor
     * ([ExerciseFields.normalized]) e com o teto da tela: repetições entre 1 e [MAX_REPS]; peso aparado, e
     * em branco vira sem peso.
     */
    fun normalized(): SetValues = SetValues(
        reps = reps.coerceIn(1, MAX_REPS),
        load = load?.trim()?.takeIf { it.isNotEmpty() },
    )

    companion object {
        const val MAX_REPS = 999
    }
}

/**
 * De onde parte cada série (14.8, item 2 do domínio; P87). Lógica pura.
 *
 * - Repetições: SEMPRE as do exercício na rotina (o modo treino nunca altera a rotina).
 * - Peso: o da MESMA série do mesmo exercício no último treino concluído da rotina ([lastSets]); se lá houve
 *   menos séries, o da última feita desse exercício (a de maior número); se o exercício não aparece lá (ou
 *   não há último treino), o da rotina. Peso VAZIO na série escolhida lá não conta: cai para o da rotina
 *   (A1 do Esquadro na revisão da T1).
 *
 * O exercício é reconhecido pelo id ([WorkoutSet.exerciseId]): é o mesmo exercício da rotina enquanto ele
 * não for apagado. Limite aceito no desenho (14.8): mudar o peso numa série não muda a partida das
 * seguintes do mesmo treino.
 */
object WorkoutSetValues {

    fun starting(exercise: ExerciseItem, setNumber: Int, lastSets: List<WorkoutSet>): SetValues {
        val previous = lastSets.filter { it.exerciseId == exercise.id }
        val chosen = previous.firstOrNull { it.setNumber == setNumber } ?: previous.maxByOrNull { it.setNumber }
        // A1 do Esquadro: peso vazio la nao conta; a serie parte do peso da rotina.
        val load = chosen?.load?.takeIf { it.isNotBlank() } ?: exercise.load
        return SetValues(reps = exercise.reps, load = load).normalized()
    }
}
