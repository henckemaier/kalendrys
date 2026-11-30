package com.kalendrys.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Uma série feita num treino (v1.12.0, ADR-0004 4.1). [setNumber] começa em 1. [exerciseName],
 * [reps] e [load] são cópias do que estava cadastrado no exercício ao marcar, para o histórico não
 * mudar quando o exercício for editado ou apagado.
 *
 * O índice ÚNICO em ([sessionId], [exerciseId], [setNumber]) com a inserção que ignora o conflito
 * ([com.kalendrys.app.data.local.dao.WorkoutDao.insertSet]) torna o toque duplo inofensivo.
 * Sem foreign key, como o resto do banco.
 */
@Entity(
    tableName = "workout_set",
    indices = [Index(value = ["sessionId", "exerciseId", "setNumber"], unique = true)],
)
data class WorkoutSet(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val exerciseId: Long,
    val setNumber: Int,
    val doneAt: Long,
    val exerciseName: String,
    val reps: Int,
    val load: String? = null,
)
