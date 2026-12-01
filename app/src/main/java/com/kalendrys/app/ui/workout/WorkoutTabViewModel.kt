package com.kalendrys.app.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kalendrys.app.KalendrysApp
import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.Routine
import com.kalendrys.app.data.local.entity.RoutineOverride
import com.kalendrys.app.data.local.entity.WorkoutSession
import com.kalendrys.app.data.local.entity.WorkoutSet
import com.kalendrys.app.data.repository.AppClock
import com.kalendrys.app.data.repository.ExerciseRepository
import com.kalendrys.app.data.repository.RoutineRepository
import com.kalendrys.app.data.repository.WorkoutRepository
import com.kalendrys.app.domain.AppLocale
import com.kalendrys.app.domain.RoutineKind
import com.kalendrys.app.domain.RoutineSchedule
import com.kalendrys.app.domain.WorkoutRules
import com.kalendrys.app.reminder.WorkoutRestAlerts
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * A aba Treino (v1.12.0, ADR-0004 3, P53 e P62): os treinos (rotinas do tipo Exercício, não excluídas),
 * os de hoje primeiro, cada um com a quantidade de exercícios e o último treino feito; o treino em
 * andamento no topo, com continuar ou descartar. A tela não guarda cópia de nada: mostra o banco.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutTabViewModel(
    routines: RoutineRepository,
    exercises: ExerciseRepository,
    private val workouts: WorkoutRepository,
    private val clock: AppClock,
    private val restAlerts: WorkoutRestAlerts,
) : ViewModel() {

    /** Um treino da lista. [lastFinishedAt]: fim do último treino feito, ou null se nunca. */
    data class Training(
        val routine: Routine,
        val exerciseCount: Int,
        val lastFinishedAt: Long?,
    ) {
        val isPaused: Boolean get() = routine.pausedAt != null
    }

    /** O treino em andamento: a sessão e quantas séries foram feitas das que o treino tem agora. */
    data class InProgress(val session: WorkoutSession, val doneSets: Int, val totalSets: Int)

    data class UiState(
        val isLoaded: Boolean = false,
        val inProgress: InProgress? = null,
        /** Ocorrem hoje e não estão pausados. */
        val today: List<Training> = emptyList(),
        val others: List<Training> = emptyList(),
        val todayDate: LocalDate? = null,
        /** O fuso do relógio do app; antes de carregar, só um valor neutro (nada é mostrado). */
        val zone: ZoneId = ZoneOffset.UTC,
    ) {
        val hasAny: Boolean get() = inProgress != null || today.isNotEmpty() || others.isNotEmpty()
    }

    private val inProgressWithSets: Flow<Pair<WorkoutSession?, List<WorkoutSet>>> = workouts.inProgress.flatMapLatest { session ->
        if (session == null) {
            flowOf(null to emptyList())
        } else {
            workouts.observeSets(session.id).map { sets -> session to sets }
        }
    }

    private data class Sources(
        val routines: List<Routine>,
        val overrides: Map<Long, List<RoutineOverride>>,
        val exercises: List<ExerciseItem>,
        val last: Map<Long, WorkoutSession>,
    )

    val uiState: StateFlow<UiState> = combine(
        combine(routines.routines, routines.overrides, exercises.allItems, workouts.lastFinishedByRoutine) { r, o, e, l ->
            Sources(r, o, e, l)
        },
        inProgressWithSets,
        clock.dates(),
    ) { sources, (session, sets), today ->
        build(sources, session, sets, today, clock.zone())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    private fun build(
        sources: Sources,
        session: WorkoutSession?,
        sets: List<WorkoutSet>,
        today: LocalDate,
        zone: ZoneId,
    ): UiState {
        val byRoutine = sources.exercises.groupBy { it.routineId }
        val trainings = sources.routines
            .filter { it.archivedAt == null && RoutineKind.fromKey(it.kind) == RoutineKind.EXERCISE }
            .sortedWith(ORDER)
            .map { Training(it, byRoutine[it.id].orEmpty().size, sources.last[it.id]?.finishedAt) }
        val (todays, others) = trainings.partition { t ->
            !t.isPaused && RoutineSchedule.occursOn(t.routine, today, zone, sources.overrides[t.routine.id].orEmpty())
        }
        val inProgress = session?.let { s ->
            val planned = byRoutine[s.routineId].orEmpty()
            // Feitas: só as que contam no treino de agora (a regra ignora exercício apagado).
            val done = planned.sumOf { it.sets - WorkoutRules.remaining(it, sets) }
            InProgress(s, doneSets = done, totalSets = planned.sumOf { it.sets })
        }
        return UiState(
            isLoaded = true,
            inProgress = inProgress,
            today = todays,
            others = others,
            todayDate = today,
            zone = zone,
        )
    }

    /** Descarta o treino em andamento (a tela confirma antes). */
    fun discard(sessionId: Long) {
        viewModelScope.launch {
            // O aviso agendado é deste treino (um por vez): sai com ele (O2 da revisão da W4).
            if (workouts.discard(sessionId)) restAlerts.cancel()
        }
    }

    companion object {
        private val ORDER: Comparator<Routine> =
            compareBy<Routine>({ it.startMinute }, { it.title.lowercase(AppLocale.LOCALE) }, { it.id })

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as KalendrysApp
                WorkoutTabViewModel(app.routineRepository, app.exerciseRepository, app.workoutRepository, app.clock, app.restAlerts)
            }
        }
    }
}
