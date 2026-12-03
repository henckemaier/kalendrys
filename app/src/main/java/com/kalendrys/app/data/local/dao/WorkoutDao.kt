package com.kalendrys.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.kalendrys.app.data.local.entity.WorkoutSession
import com.kalendrys.app.data.local.entity.WorkoutSet
import com.kalendrys.app.data.local.entity.WorkoutSetDraft
import kotlinx.coroutines.flow.Flow

/**
 * Sessões e séries do treino (v1.12.0, ADR-0004 4.1). As regras (um treino por vez, ordem das
 * séries, descanso) são do repositório do treino, sob a trava dele; aqui só o acesso.
 */
@Dao
interface WorkoutDao {

    // --- Sessão ----------------------------------------------------------------------------------

    @Insert
    suspend fun insertSession(session: WorkoutSession): Long

    @Query("SELECT * FROM workout_session WHERE id = :id")
    suspend fun sessionById(id: Long): WorkoutSession?

    /** A sessão [id], reativa (o modo treino mostra o banco; v1.12.0, W3). */
    @Query("SELECT * FROM workout_session WHERE id = :id")
    fun observeSession(id: Long): Flow<WorkoutSession?>

    /** A sessão em andamento (sem fim); a mais recente, se por defeito houver mais de uma. */
    @Query("SELECT * FROM workout_session WHERE finishedAt IS NULL ORDER BY startedAt DESC, id DESC LIMIT 1")
    suspend fun inProgress(): WorkoutSession?

    @Query("SELECT * FROM workout_session WHERE finishedAt IS NULL ORDER BY startedAt DESC, id DESC LIMIT 1")
    fun observeInProgress(): Flow<WorkoutSession?>

    /**
     * O último treino ENCERRADO de cada rotina (a aba mostra só o último, P62): por rotina, o de
     * [WorkoutSession.finishedAt] mais recente (empate: o de id maior). Inclui rotinas já apagadas.
     */
    @Query(
        "SELECT * FROM workout_session AS s WHERE s.id = (SELECT x.id FROM workout_session AS x " +
            "WHERE x.routineId = s.routineId AND x.finishedAt IS NOT NULL ORDER BY x.finishedAt DESC, x.id DESC LIMIT 1)",
    )
    fun observeLastFinishedByRoutine(): Flow<List<WorkoutSession>>

    /** O último treino encerrado da rotina [routineId], leitura única. */
    @Query(
        "SELECT * FROM workout_session WHERE routineId = :routineId AND finishedAt IS NOT NULL " +
            "ORDER BY finishedAt DESC, id DESC LIMIT 1",
    )
    suspend fun lastFinished(routineId: Long): WorkoutSession?

    @Query("DELETE FROM workout_session WHERE id = :id")
    suspend fun deleteSession(id: Long)

    // --- Gravações da sessão (W2): por id, só as colunas que mudam ---------------------------------

    /** Descanso em curso: do exercício [exerciseId] até [endsAt]. */
    @Query("UPDATE workout_session SET restExerciseId = :exerciseId, restEndsAt = :endsAt WHERE id = :id")
    suspend fun setRest(id: Long, exerciseId: Long, endsAt: Long)

    @Query("UPDATE workout_session SET restExerciseId = NULL, restEndsAt = NULL WHERE id = :id")
    suspend fun clearRest(id: Long)

    @Query("UPDATE workout_session SET restEndsAt = :endsAt WHERE id = :id")
    suspend fun setRestEnd(id: Long, endsAt: Long)

    /** Encerra a sessão em [finishedAt] e limpa o descanso em curso (5.1.1). */
    @Query("UPDATE workout_session SET finishedAt = :finishedAt, restExerciseId = NULL, restEndsAt = NULL WHERE id = :id")
    suspend fun finish(id: Long, finishedAt: Long)

    /** Desfazer o concluir: a sessão volta a estar em andamento, sem descanso. */
    @Query("UPDATE workout_session SET finishedAt = NULL WHERE id = :id")
    suspend fun reopen(id: Long)

    // --- Séries ----------------------------------------------------------------------------------

    /**
     * Grava a série; a mesma série de novo (mesma sessão, exercício e número) não cria linha nem
     * falha: devolve -1 (índice único + IGNORE).
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSet(set: WorkoutSet): Long

    /** As séries de uma sessão, na ordem em que foram feitas. */
    @Query("SELECT * FROM workout_set WHERE sessionId = :sessionId ORDER BY doneAt, id")
    suspend fun setsOf(sessionId: Long): List<WorkoutSet>

    @Query("SELECT * FROM workout_set WHERE sessionId = :sessionId ORDER BY doneAt, id")
    fun observeSetsOf(sessionId: Long): Flow<List<WorkoutSet>>

    @Query("DELETE FROM workout_set WHERE sessionId = :sessionId")
    suspend fun deleteSetsOf(sessionId: Long)

    /**
     * Corrige as repetições e o peso de uma série feita (v1.13.0, ADR-0005 14.8): só essas duas colunas; a
     * hora da série fica. Devolve quantas linhas mudaram (0 ou 1).
     */
    @Query("UPDATE workout_set SET reps = :reps, load = :load WHERE sessionId = :sessionId AND exerciseId = :exerciseId AND setNumber = :setNumber")
    suspend fun updateSetValues(sessionId: Long, exerciseId: Long, setNumber: Int, reps: Int, load: String?): Int

    /** Desmarca uma série; devolve quantas linhas saíram (0 ou 1). */
    @Query("DELETE FROM workout_set WHERE sessionId = :sessionId AND exerciseId = :exerciseId AND setNumber = :setNumber")
    suspend fun deleteSet(sessionId: Long, exerciseId: Long, setNumber: Int): Int

    /** Descartar um treino: apaga a sessão, as séries e os ajustes dela, numa transação. */
    @Transaction
    suspend fun discard(sessionId: Long) {
        deleteDraftsOf(sessionId)
        deleteSetsOf(sessionId)
        deleteSession(sessionId)
    }

    // --- Ajustes das séries por fazer (v1.13.0, ADR-0005 14.35, decisão 2) ---------------------------

    /** Grava o ajuste de uma série; a mesma série de novo substitui (índice único + REPLACE). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDraft(draft: WorkoutSetDraft)

    @Query("SELECT * FROM workout_set_draft WHERE sessionId = :sessionId ORDER BY exerciseId, setNumber")
    suspend fun draftsOf(sessionId: Long): List<WorkoutSetDraft>

    @Query("DELETE FROM workout_set_draft WHERE sessionId = :sessionId AND exerciseId = :exerciseId AND setNumber = :setNumber")
    suspend fun deleteDraft(sessionId: Long, exerciseId: Long, setNumber: Int)

    @Query("DELETE FROM workout_set_draft WHERE sessionId = :sessionId")
    suspend fun deleteDraftsOf(sessionId: Long)

    /** Todos os ajustes: ao iniciar um treino novo (os que sobraram) e ao restaurar o backup. */
    @Query("DELETE FROM workout_set_draft")
    suspend fun clearDrafts()

    // --- Backup ----------------------------------------------------------------------------------

    @Query("SELECT * FROM workout_session ORDER BY id")
    suspend fun allSessions(): List<WorkoutSession>

    @Query("SELECT * FROM workout_set ORDER BY id")
    suspend fun allSets(): List<WorkoutSet>

    /** Reinsere em lote preservando os ids (restauro de backup); use dentro de uma transação. */
    @Insert
    suspend fun insertAllSessions(sessions: List<WorkoutSession>)

    /**
     * Reinsere em lote preservando os ids (restauro de backup); use dentro de uma transação. Série
     * repetida num arquivo adulterado é ignorada pelo índice único, em vez de derrubar o restauro: o
     * id dela volta -1 na lista, para quem conta o que entrou.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllSets(sets: List<WorkoutSet>): List<Long>

    @Query("DELETE FROM workout_session")
    suspend fun clearSessions()

    @Query("DELETE FROM workout_set")
    suspend fun clearSets()
}
