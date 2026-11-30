package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.WorkoutSession
import com.kalendrys.app.data.local.entity.WorkoutSet

/**
 * O que do treino de um backup entra no banco (v1.12.0, ADR-0004 4.1). Lógica pura, sem relógio: o
 * restauro não inventa instante.
 *
 * - Sessão **em andamento** no arquivo (sem fim): com séries, volta **encerrada** no instante da última
 *   série e sem descanso em curso; sem séries, não volta. Um aparelho novo não herda treino aberto
 *   nem descanso correndo.
 * - Série **sem sessão** no arquivo, ou com número menor que 1 (arquivo adulterado), não entra.
 * - Sessão encerrada entra como está, mas sem descanso em curso: nenhuma sessão restaurada traz
 *   descanso (A1 da revisão da W1, ADR-0004 5.1.1).
 *
 * Série repetida (mesma sessão, exercício e número) fica só a primeira, já no plano: o fim de uma
 * sessão em andamento sai das séries que de fato entram.
 */
object WorkoutRestore {

    data class Plan(val sessions: List<WorkoutSession>, val sets: List<WorkoutSet>)

    fun plan(sessions: List<WorkoutSession>, sets: List<WorkoutSet>): Plan {
        // Série repetida (mesma sessão, exercício e número) sai ANTES de qualquer conta, ficando a
        // primeira, a mesma que o índice único guardaria (O2 do Lince na W1).
        val validSets = sets.filter { it.setNumber >= 1 }.distinctBy { Triple(it.sessionId, it.exerciseId, it.setNumber) }
        val setsBySession = validSets.groupBy { it.sessionId }
        val restored = sessions.mapNotNull { session ->
            val finishedAt = session.finishedAt
                ?: setsBySession[session.id]?.maxOf { it.doneAt }
                ?: return@mapNotNull null
            // Nenhuma sessão restaurada traz descanso em curso, nem a já encerrada (A1 da revisão da W1).
            session.copy(finishedAt = finishedAt, restExerciseId = null, restEndsAt = null)
        }
        val ids = restored.mapTo(HashSet()) { it.id }
        return Plan(sessions = restored, sets = validSets.filter { it.sessionId in ids })
    }
}
