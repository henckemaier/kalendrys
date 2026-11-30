package com.kalendrys.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Um treino feito ou em andamento (v1.12.0, ADR-0004 4.1): a sessão de uma rotina do tipo Exercício.
 * [routineName] é cópia, para o histórico não mudar quando a rotina for editada ou apagada.
 * [finishedAt] é nulo enquanto o treino está em andamento; "só uma em andamento" é regra do
 * repositório (o Room não declara índice parcial). [restExerciseId] e [restEndsAt] descrevem o
 * descanso em curso (os dois nulos quando não há): o fim é um instante gravado, não uma contagem.
 *
 * Sem foreign key, como o resto do banco: a sessão de uma rotina apagada continua no histórico.
 */
@Entity(
    tableName = "workout_session",
    indices = [Index("routineId")],
)
data class WorkoutSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routineId: Long,
    val routineName: String,
    val startedAt: Long,
    val finishedAt: Long? = null,
    val restExerciseId: Long? = null,
    val restEndsAt: Long? = null,
)
