package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.WorkoutSet

/**
 * A regra do treino (v1.12.0, ADR-0004 3 e 4.2), pura: dado o treino (os exercícios ATUAIS da rotina,
 * com séries e descanso) e as séries já feitas na sessão, o que falta, qual é a próxima série, qual
 * pode ser desmarcada, se o treino acabou e se uma marcação inicia descanso.
 *
 * - Os exercícios podem ser feitos em qualquer ordem; dentro de um exercício as séries vão em ordem.
 * - As séries de um exercício são contadas pelo **número da série**, nunca pela ordem dos instantes
 *   (o relógio pode andar para trás; 5.1.1).
 * - Exercício editado ou apagado no meio da sessão: as séries feitas ficam (guardam cópia); série de
 *   exercício que não existe mais, ou de número acima das séries cadastradas agora, não conta para o
 *   que falta e não quebra nada.
 */
object WorkoutRules {

    /** Os números de série já feitos do exercício [exerciseId]. */
    fun doneNumbers(exerciseId: Long, done: List<WorkoutSet>): Set<Int> =
        done.asSequence().filter { it.exerciseId == exerciseId }.map { it.setNumber }.toSet()

    /** Quantas séries faltam no [exercise] (nunca negativo). */
    fun remaining(exercise: ExerciseItem, done: List<WorkoutSet>): Int {
        val numbers = doneNumbers(exercise.id, done)
        return (1..exercise.sets.coerceAtLeast(0)).count { it !in numbers }
    }

    /** A próxima série do [exercise] a marcar (as séries vão em ordem), ou null se ele acabou. */
    fun nextSet(exercise: ExerciseItem, done: List<WorkoutSet>): Int? {
        val numbers = doneNumbers(exercise.id, done)
        return (1..exercise.sets.coerceAtLeast(0)).firstOrNull { it !in numbers }
    }

    /** A série que pode ser desmarcada no exercício [exerciseId]: só a última feita (maior número), ou null. */
    fun undoableSet(exerciseId: Long, done: List<WorkoutSet>): Int? = doneNumbers(exerciseId, done).maxOrNull()

    /**
     * O treino acabou: há exercício e nenhum tem série faltando. Treino sem exercício não acaba (não há
     * o que fazer nele).
     */
    fun isComplete(exercises: List<ExerciseItem>, done: List<WorkoutSet>): Boolean =
        exercises.isNotEmpty() && exercises.all { remaining(it, done) == 0 }

    /**
     * O descanso que a marcação da série [setNumber] do [exercise] inicia, em segundos, ou null quando
     * não inicia: sem descanso cadastrado (ou zero), ou se essa série completa o treino inteiro.
     * [done] são as séries feitas ANTES desta marcação.
     */
    fun restAfterMark(exercise: ExerciseItem, setNumber: Int, exercises: List<ExerciseItem>, done: List<WorkoutSet>): Int? {
        val rest = exercise.restSeconds?.takeIf { it > 0 } ?: return null
        val after = done + WorkoutSet(
            sessionId = 0, exerciseId = exercise.id, setNumber = setNumber, doneAt = 0,
            exerciseName = exercise.name, reps = exercise.reps, load = exercise.load,
        )
        return if (isComplete(exercises, after)) null else rest
    }

    /**
     * O próximo exercício com série a fazer (v1.13.0, ADR-0005 14.8, item 3): dados os [exercises] em
     * ordem, as séries feitas [done] e o índice atual [current], o PRIMEIRO índice diferente de
     * [current], procurando para a frente e dando a volta, cujo exercício ainda tem série a fazer
     * ([nextSet] não nulo); null se nenhum (lista vazia, tudo feito, ou só o atual tem série a fazer).
     *
     * [current] fora da faixa (negativo ou além do último) não quebra: nenhum índice é o atual, e a
     * procura começa do primeiro, devolvendo o primeiro exercício com série a fazer.
     */
    fun nextExerciseWithSetToDo(exercises: List<ExerciseItem>, done: List<WorkoutSet>, current: Int): Int? {
        val size = exercises.size
        if (size == 0) return null
        val start = if (current in exercises.indices) current + 1 else 0
        return (0 until size).asSequence()
            .map { (start + it) % size }
            .firstOrNull { it != current && nextSet(exercises[it], done) != null }
    }
}

/**
 * A conta do descanso (v1.12.0, ADR-0004 4.2), pura: o fim é um INSTANTE gravado; o que falta é a
 * diferença até ele, nunca negativa. O agora entra como parâmetro (relógio único do app).
 */
object RestTimer {

    /** "+30 s". */
    const val EXTEND_MILLIS = 30_000L

    /** Instante de fim de um descanso de [restSeconds] que começa em [nowMillis]. */
    fun endsAt(nowMillis: Long, restSeconds: Int): Long = nowMillis + restSeconds.coerceAtLeast(0) * 1_000L

    /** Quanto falta em [nowMillis] para [endsAtMillis]; zero se já passou (nunca negativo). */
    fun remainingMillis(endsAtMillis: Long, nowMillis: Long): Long = (endsAtMillis - nowMillis).coerceAtLeast(0L)

    /** Descanso em curso: há fim gravado e ele ainda não chegou. */
    fun isRunning(endsAtMillis: Long?, nowMillis: Long): Boolean = endsAtMillis != null && endsAtMillis > nowMillis

    /** "+30 s" sobre um descanso em curso: o fim anda 30 s. */
    fun extended(endsAtMillis: Long): Long = endsAtMillis + EXTEND_MILLIS
}
