package com.kalendrys.app.data.repository

import androidx.room.withTransaction
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.Routine
import com.kalendrys.app.data.local.entity.WorkoutSession
import com.kalendrys.app.data.local.entity.WorkoutSet
import com.kalendrys.app.data.local.entity.WorkoutSetDraft
import com.kalendrys.app.domain.RestTimer
import com.kalendrys.app.domain.RoutineKind
import com.kalendrys.app.domain.RoutineSchedule
import com.kalendrys.app.domain.SetValues
import com.kalendrys.app.domain.WorkoutRules
import com.kalendrys.app.domain.WorkoutSetValues
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * O treino (v1.12.0, ADR-0004 4.2 e 5.2): iniciar, marcar e desmarcar série, pular e estender o
 * descanso, concluir, desfazer a conclusão e descartar; observar a sessão em andamento e o último
 * treino de cada rotina. A regra é a do [WorkoutRules] e a conta do descanso a do [RestTimer].
 *
 * - **Uma trava própria** ([mutex]): toda operação lê o estado ATUAL do banco dentro dela, e cada
 *   gravação é uma transação. Duas marcações da mesma série gravam uma série e um descanso; "só uma
 *   sessão em andamento" é garantido aqui (o Room não declara índice parcial).
 * - **Ordem das travas:** a do treino por fora, a das rotinas por dentro ([RoutineRepository.complete]
 *   e [RoutineRepository.uncomplete] são chamados com a do treino tomada). O [RoutineRepository] não
 *   conhece o treino. A conclusão da rotina fica FORA da transação do treino: o `complete` toma a trava
 *   das rotinas, e esperar por ela segurando a transação do banco podia travar as duas.
 * - **Relógio:** só pelo [AppClock] (ADR-0002 16.3); o "hoje" do concluir sai do mesmo instante.
 * - **Concluir** decide "a rotina ocorre hoje, está ativa e não concluída" pelo [RoutineSchedule] e
 *   pela pausa/exclusão da linha, ANTES de chamar o `complete` (que só confere se a rotina existe), sem
 *   repetir a regra do [RoutineSchedule]. O Boolean do `complete` diz se a conclusão foi gravada por
 *   este concluir, e só então o desfazer chama o `uncomplete`.
 */
class WorkoutRepository(
    private val database: AppDatabase,
    private val routines: RoutineRepository,
    private val clock: AppClock,
) {

    private val dao = database.workoutDao()

    /** Uma operação do treino por vez. Não é reentrante. */
    private val mutex = Mutex()

    /** A sessão em andamento, com o descanso em curso ([WorkoutSession.restEndsAt]); null se não há. */
    val inProgress: Flow<WorkoutSession?> = dao.observeInProgress()

    /** O último treino encerrado de cada rotina, por id da rotina (a aba mostra só o último, P62). */
    val lastFinishedByRoutine: Flow<Map<Long, WorkoutSession>> =
        dao.observeLastFinishedByRoutine().map { sessions -> sessions.associateBy { it.routineId } }

    /** A sessão [sessionId] como está no banco (null se descartada); o modo treino não guarda cópia. */
    fun observeSession(sessionId: Long): Flow<WorkoutSession?> = dao.observeSession(sessionId)

    /** As séries feitas na sessão [sessionId], na ordem em que foram feitas. */
    fun observeSets(sessionId: Long): Flow<List<WorkoutSet>> = dao.observeSetsOf(sessionId)

    /** As séries feitas na sessão [sessionId], leitura única. */
    suspend fun setsOf(sessionId: Long): List<WorkoutSet> = dao.setsOf(sessionId)

    /** O que o aviso do fim do descanso mostra (W4): o treino e o exercício do descanso. */
    data class RestNotice(val sessionId: Long, val routineName: String, val exerciseName: String?)

    /**
     * O aviso do fim do descanso que venceu em [endsAtMillis] na sessão [sessionId] (ADR-0004 4.3, W4),
     * lido do banco: só se a sessão está em andamento e o descanso gravado ainda é aquele (mesmo fim).
     * Pulado, trocado por outro, "+30 s" (outro fim, com alarme novo), treino concluído ou descartado:
     * null. Só leitura.
     */
    suspend fun restEndedNotice(sessionId: Long, endsAtMillis: Long): RestNotice? {
        val session = openSession(sessionId) ?: return null
        if (session.restEndsAt != endsAtMillis) return null
        val exerciseName = session.restExerciseId?.let { id -> exercisesOf(session).firstOrNull { it.id == id }?.name }
        return RestNotice(session.id, session.routineName, exerciseName)
    }

    /**
     * O fim do descanso EM CURSO da sessão [sessionId], para agendar o aviso com a tela fora (A1 da revisão
     * da W4): lido sob a trava do treino, então espera uma marcação em andamento e devolve o fim NOVO. Null
     * se a sessão não está em andamento ou se a conta do descanso diz que não há descanso correndo.
     */
    suspend fun runningRestEnd(sessionId: Long): Long? = locked {
        val session = openSession(sessionId) ?: return@locked null
        session.restEndsAt?.takeIf { RestTimer.isRunning(it, clock.nowMillis()) }
    }

    /** O resultado de [start]: a [session] em andamento, e se ela foi criada agora ([created]). */
    data class Start(val session: WorkoutSession, val created: Boolean)

    /**
     * Inicia o treino da rotina [routineId], em qualquer dia e hora (P55). Com um treino já em andamento
     * (desta ou de outra rotina) NÃO cria outro: devolve o que existe, com [Start.created] falso, e a tela
     * pergunta se encerra o atual (P63). Sem treino em andamento, rotina inexistente, excluída
     * ([Routine.archivedAt]) ou que não é do tipo Exercício não abre sessão: null (A1 da revisão da W2).
     * Pausada pode treinar (P55: qualquer dia e hora).
     */
    suspend fun start(routineId: Long): Start? = locked {
        dao.inProgress()?.let { return@locked Start(it, created = false) }
        val routine = database.routineDao().byId(routineId) ?: return@locked null
        if (routine.archivedAt != null || RoutineKind.fromKey(routine.kind) != RoutineKind.EXERCISE) return@locked null
        val session = WorkoutSession(routineId = routine.id, routineName = routine.title, startedAt = clock.nowMillis())
        val id = database.withTransaction {
            // Treino novo: os ajustes que sobraram de outro (concluído) saem (14.35).
            dao.clearDrafts()
            dao.insertSession(session)
        }
        Start(session.copy(id = id), created = true)
    }

    /**
     * As séries do último treino CONCLUÍDO da rotina [routineId] (v1.13.0, ADR-0005 14.8 R3), sobre a mesma
     * consulta que a aba Treino usa para o último treino; vazio se não há. É de onde sai o peso de partida
     * de cada série ([WorkoutSetValues.starting], P87).
     */
    suspend fun lastFinishedSets(routineId: Long): List<WorkoutSet> =
        dao.lastFinished(routineId)?.let { dao.setsOf(it.id) }.orEmpty()

    /**
     * Marca a série [setNumber] do exercício [exerciseId] na sessão em andamento [sessionId] com os
     * [values] informados (repetições feitas e peso; v1.13.0, ADR-0005 14.8 R1), normalizados
     * ([SetValues.normalized]). Sem eles, grava os VALORES DE PARTIDA ([WorkoutSetValues.starting]: as
     * repetições da rotina e o peso da mesma série no último treino concluído, P87), calculados aqui sob a
     * trava: quem marca sem informar grava o mesmo que a página mostraria. Só vale a PRÓXIMA série do exercício
     * ([WorkoutRules.nextSet]): um segundo toque na mesma série, ou uma série fora de ordem, não grava.
     * O descanso da marcação ([WorkoutRules.restAfterMark]) troca o que estava em curso; marcação que
     * não inicia descanso (sem descanso cadastrado, ou a que completa o treino) encerra o que havia,
     * porque a próxima série já começou. Devolve se gravou.
     */
    suspend fun markSet(sessionId: Long, exerciseId: Long, setNumber: Int, values: SetValues? = null): Boolean = locked {
        val session = openSession(sessionId) ?: return@locked false
        val exercises = exercisesOf(session)
        val exercise = exercises.firstOrNull { it.id == exerciseId } ?: return@locked false
        val done = dao.setsOf(sessionId)
        if (WorkoutRules.nextSet(exercise, done) != setNumber) return@locked false
        val now = clock.nowMillis()
        val rest = WorkoutRules.restAfterMark(exercise, setNumber, exercises, done)
        val recorded = values?.normalized()
            ?: WorkoutSetValues.starting(exercise, setNumber, lastFinishedSets(session.routineId))
        database.withTransaction {
            val inserted = dao.insertSet(
                WorkoutSet(
                    sessionId = sessionId,
                    exerciseId = exerciseId,
                    setNumber = setNumber,
                    doneAt = now,
                    exerciseName = exercise.name,
                    reps = recorded.reps,
                    load = recorded.load,
                ),
            ) != -1L
            if (inserted) {
                if (rest != null) dao.setRest(sessionId, exerciseId, RestTimer.endsAt(now, rest)) else dao.clearRest(sessionId)
                // A série está feita: o ajuste dela sai junto (14.35).
                dao.deleteDraft(sessionId, exerciseId, setNumber)
            }
            inserted
        }
    }

    /**
     * Desmarca a série [setNumber] do exercício [exerciseId]: só a última feita do exercício
     * ([WorkoutRules.undoableSet]). Se o descanso em curso veio dela (é deste exercício), é cancelado.
     * Vale também para série de exercício que já não existe na rotina. Devolve se desmarcou.
     */
    suspend fun unmarkSet(sessionId: Long, exerciseId: Long, setNumber: Int): Boolean = locked {
        val session = openSession(sessionId) ?: return@locked false
        val done = dao.setsOf(sessionId)
        if (WorkoutRules.undoableSet(exerciseId, done) != setNumber) return@locked false
        database.withTransaction {
            val removed = dao.deleteSet(sessionId, exerciseId, setNumber) > 0
            // O descanso em curso é sempre o da última marcação; sendo deste exercício, veio desta série.
            if (removed && session.restExerciseId == exerciseId) dao.clearRest(sessionId)
            removed
        }
    }

    /**
     * Corrige as repetições e o peso da série [setNumber] do exercício [exerciseId], já feita, num treino
     * EM ANDAMENTO (v1.13.0, ADR-0005 14.8 R2; P85): grava os [values] normalizados e mais nada - não mexe
     * na hora da série, no descanso nem em outra série. Recusa (false): treino concluído ou inexistente,
     * série que não existe.
     */
    suspend fun correctSet(sessionId: Long, exerciseId: Long, setNumber: Int, values: SetValues): Boolean = locked {
        openSession(sessionId) ?: return@locked false
        val v = values.normalized()
        database.withTransaction { dao.updateSetValues(sessionId, exerciseId, setNumber, v.reps, v.load) > 0 }
    }

    /**
     * Grava o ajuste da série [setNumber] do exercício [exerciseId], ainda por fazer, no treino em andamento
     * [sessionId] (v1.13.0, ADR-0005 14.35, decisão 2): os [values] normalizados, substituindo o anterior. Pela
     * MESMA trava que marca e corrige: série já feita (marcada antes de este ajuste chegar) ou treino que não está
     * em andamento não grava. Devolve se gravou.
     */
    suspend fun saveDraft(sessionId: Long, exerciseId: Long, setNumber: Int, values: SetValues): Boolean = locked {
        openSession(sessionId) ?: return@locked false
        if (dao.setsOf(sessionId).any { it.exerciseId == exerciseId && it.setNumber == setNumber }) return@locked false
        val v = values.normalized()
        database.withTransaction {
            dao.upsertDraft(WorkoutSetDraft(sessionId = sessionId, exerciseId = exerciseId, setNumber = setNumber, reps = v.reps, load = v.load))
        }
        true
    }

    /** Os ajustes gravados das séries por fazer da sessão [sessionId], por (exercício, série); pela mesma trava. */
    suspend fun drafts(sessionId: Long): Map<Pair<Long, Int>, SetValues> = locked {
        dao.draftsOf(sessionId).associate { (it.exerciseId to it.setNumber) to SetValues(it.reps, it.load) }
    }

    /** "Pular": encerra o descanso em curso. Sem descanso em curso, nada. Devolve se agiu. */
    suspend fun skipRest(sessionId: Long): Boolean = locked {
        val session = openSession(sessionId) ?: return@locked false
        if (!RestTimer.isRunning(session.restEndsAt, clock.nowMillis())) return@locked false
        database.withTransaction { dao.clearRest(sessionId) }
        true
    }

    /** "+30 s": o fim do descanso em curso anda 30 s. Sem descanso em curso, nada. Devolve se agiu. */
    suspend fun extendRest(sessionId: Long): Boolean = locked {
        val session = openSession(sessionId) ?: return@locked false
        val endsAt = session.restEndsAt
        if (endsAt == null || !RestTimer.isRunning(endsAt, clock.nowMillis())) return@locked false
        database.withTransaction { dao.setRestEnd(sessionId, RestTimer.extended(endsAt)) }
        true
    }

    /**
     * A ficha de [finish], o que o [undoFinish] desfaz (A2 da revisão da W2, ADR-0004 5.2.1): a sessão,
     * o [finishedAt] gravado nela e, se ESTE concluir concluiu a rotina, o dia ([completedEpochDay]) e
     * o id da linha de conclusão gravada ([completionId]); nulos se a rotina não foi tocada. A rotina não
     * vai na ficha: o desfazer usa a da sessão lida do banco.
     */
    data class Finish(
        val sessionId: Long,
        val finishedAt: Long,
        val completedEpochDay: Long?,
        val completionId: Long?,
    ) {
        /** O dia em que este concluir concluiu a rotina, ou null. */
        val completedDay: LocalDate? get() = completedEpochDay?.let(LocalDate::ofEpochDay)
    }

    /**
     * Conclui o treino: grava o fim da sessão e limpa o descanso em curso. Se a rotina existe, não está
     * pausada nem excluída, ocorre HOJE (o dia do concluir, não o do iniciar) e ainda não está concluída,
     * é concluída junto pelo mesmo caminho da Hoje ([RoutineRepository.complete]). Sem nenhuma série
     * feita é recusado (só descartar): null. Sessão inexistente ou já encerrada: null.
     */
    suspend fun finish(sessionId: Long): Finish? = locked {
        val session = openSession(sessionId) ?: return@locked null
        if (dao.setsOf(sessionId).isEmpty()) return@locked null
        val now = clock.nowMillis()
        val zone = clock.zone()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        database.withTransaction { dao.finish(sessionId, now) }
        val completed = shouldCompleteToday(session.routineId, today) &&
            routines.complete(session.routineId, today, today = today)
        // A linha que ESTE concluir gravou: o desfazer só a tira se ainda for ela (A2 da W2).
        val completion = if (completed) database.routineCompletionDao().on(session.routineId, today.toEpochDay()) else null
        Finish(sessionId, finishedAt = now, completedEpochDay = completion?.epochDay, completionId = completion?.id)
    }

    /**
     * Desfaz o [finish] (A2 da revisão da W2, ADR-0004 5.2.1). Só vale para ESTE encerramento: a sessão
     * tem de estar encerrada no mesmo [Finish.finishedAt] da ficha (reaberta e encerrada de novo, a
     * ficha velha não vale) e nenhum treino pode estar em andamento (um por vez). Reabre a sessão e,
     * se a ficha tem conclusão da rotina, só a tira se a linha do dia, para a rotina DA SESSÃO, ainda for
     * a mesma (mesmo id): desfeita e refeita na Hoje, ou concluída por outro caminho, a conclusão fica e
     * só o treino reabre. Devolve se desfez.
     */
    suspend fun undoFinish(finish: Finish): Boolean = locked {
        val session = dao.sessionById(finish.sessionId) ?: return@locked false
        if (session.finishedAt == null || session.finishedAt != finish.finishedAt) return@locked false
        if (dao.inProgress() != null) return@locked false
        database.withTransaction { dao.reopen(session.id) }
        val day = finish.completedEpochDay
        if (finish.completionId != null && day != null) {
            val current = database.routineCompletionDao().on(session.routineId, day)
            if (current != null && current.id == finish.completionId) routines.uncomplete(session.routineId, LocalDate.ofEpochDay(day))
        }
        true
    }

    /**
     * Descarta o treino em andamento: apaga a sessão, as séries e os ajustes dela numa transação (o descanso vai
     * junto). Não conclui nada. Sessão já encerrada não é descartada por aqui. Devolve se descartou.
     */
    suspend fun discard(sessionId: Long): Boolean = locked {
        openSession(sessionId) ?: return@locked false
        dao.discard(sessionId)
        true
    }

    // --- Internos -------------------------------------------------------------------------------------

    /** A sessão [sessionId] se ela existe e está em andamento. */
    private suspend fun openSession(sessionId: Long): WorkoutSession? =
        dao.sessionById(sessionId)?.takeIf { it.finishedAt == null }

    /** Os exercícios ATUAIS da rotina da sessão (a sessão lê o treino como está agora). */
    private suspend fun exercisesOf(session: WorkoutSession): List<ExerciseItem> =
        database.exerciseItemDao().byRoutine(session.routineId)

    /**
     * A rotina existe, está ativa (sem pausa nem exclusão), ocorre em [today] pelo [RoutineSchedule]
     * (com as exceções pontuais dela) e ainda não foi concluída nesse dia.
     */
    private suspend fun shouldCompleteToday(routineId: Long, today: LocalDate): Boolean {
        val routine = database.routineDao().byId(routineId) ?: return false
        if (routine.archivedAt != null || routine.pausedAt != null) return false
        if (!RoutineSchedule.occursOn(routine, today, clock.zone(), routines.overridesFor(routineId))) return false
        return routineId !in database.routineCompletionDao().doneOn(today.toEpochDay())
    }

    /** Sob a trava do treino e sem cancelamento no meio: a operação vale inteira ou não começa. */
    private suspend fun <T> locked(block: suspend () -> T): T = mutex.withLock { withContext(NonCancellable) { block() } }
}
