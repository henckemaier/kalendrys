package com.kalendrys.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * O ajuste de uma série AINDA POR FAZER (v1.13.0, ADR-0005 14.35, decisão 2): as repetições e o peso que a
 * pessoa deixou na página, gravados para sobreviver a sair do treino e a recriar o processo. O valor de uma
 * série é o gravado se ela está feita ([WorkoutSet]); senão este ajuste, se houver; senão a partida da P87.
 *
 * Uma linha por série (índice ÚNICO em [sessionId], [exerciseId] e [setNumber]); gravar de novo substitui.
 * Marcar a série apaga o ajuste dela na mesma transação; descartar o treino apaga os dele; iniciar um treino
 * novo apaga os que sobraram; concluir não apaga (o Desfazer reabre o treino com eles). A rotina não muda.
 * Sem foreign key, como o resto do banco. Não vai no backup; restaurar esvazia a tabela.
 */
@Entity(
    tableName = "workout_set_draft",
    indices = [Index(value = ["sessionId", "exerciseId", "setNumber"], unique = true)],
)
data class WorkoutSetDraft(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val exerciseId: Long,
    val setNumber: Int,
    val reps: Int,
    val load: String? = null,
)
