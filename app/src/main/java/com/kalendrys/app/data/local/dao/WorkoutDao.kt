package com.kalendrys.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.kalendrys.app.data.local.entity.WorkoutSession
import com.kalendrys.app.data.local.entity.WorkoutSet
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

    /** Descartar um treino: apaga a sessão e as séries dela, numa transação. */
    @Transaction
    suspend fun discard(sessionId: Long) {
        deleteSetsOf(sessionId)
        deleteSession(sessionId)
    }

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
