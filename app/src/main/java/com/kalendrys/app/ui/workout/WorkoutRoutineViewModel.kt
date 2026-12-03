package com.kalendrys.app.ui.workout

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kalendrys.app.KalendrysApp
import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.Routine
import com.kalendrys.app.data.local.entity.WorkoutSession
import com.kalendrys.app.data.repository.ExerciseRepository
import com.kalendrys.app.data.repository.RoutineRepository
import com.kalendrys.app.data.repository.WorkoutRepository
import com.kalendrys.app.domain.RoutineKind
import com.kalendrys.app.domain.guide.GuideEntry
import com.kalendrys.app.domain.guide.GuideMatch
import com.kalendrys.app.reminder.WorkoutRestAlerts
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * O treino de uma rotina (v1.12.0, ADR-0004 3, P53): os exercícios dela e "Iniciar treino", em qualquer
 * dia e hora (P55). Um treino por vez (P63): com outro em andamento, a tela pergunta se continua nele
 * ou encerra o atual para iniciar este. Encerrar o atual CONCLUI se ele tem série feita (pelo mesmo
 * concluir do modo treino, sem Desfazer: o novo já começou) e DESCARTA se não tem.
 */
class WorkoutRoutineViewModel(
    savedStateHandle: SavedStateHandle,
    routines: RoutineRepository,
    exercises: ExerciseRepository,
    private val workouts: WorkoutRepository,
    private val restAlerts: WorkoutRestAlerts,
) : ViewModel() {

    private val routineId: Long = checkNotNull(savedStateHandle[WORKOUT_ROUTINE_ID_ARG])

    data class UiState(
        val isLoaded: Boolean = false,
        val routine: Routine? = null,
        val exercises: List<ExerciseItem> = emptyList(),
        /** Outro treino em andamento, quando "Iniciar" o encontrou (pergunta da P63). */
        val conflict: Conflict? = null,
        val starting: Boolean = false,
        /** Encerrar o atual e iniciar este não deu certo: a tela avisa (O2 da revisão da W3). */
        val endFailed: Boolean = false,
    ) {
        /** Rotina que existe, não está excluída e é do tipo Exercício: dá para treinar (A1 da W2). */
        val isAvailable: Boolean
            get() = routine != null && routine.archivedAt == null && RoutineKind.fromKey(routine.kind) == RoutineKind.EXERCISE
        val canStart: Boolean get() = isAvailable && exercises.isNotEmpty() && !starting

        /**
         * O guia ilustrado de cada exercício, pela regra da 14.15 (T3, 14.16: o guia completo abre também aqui).
         * Até a B4 trazer a coluna catalogKey, só pelo nome.
         */
        val guides: Map<Long, GuideEntry> by lazy {
            exercises.mapNotNull { item -> GuideMatch.resolve(item.name, catalogKey = null)?.let { item.id to it } }.toMap()
        }
    }

    /** O treino em andamento de outra rotina e se ele já tem série feita (concluir ou descartar). */
    data class Conflict(val session: WorkoutSession, val hasSets: Boolean)

    private val transient = MutableStateFlow(UiState())

    /** Sessão a abrir no modo treino (consumida pela tela com [onSessionOpened]). */
    private val _openSession = MutableStateFlow<Long?>(null)
    val openSession: StateFlow<Long?> = _openSession

    val uiState: StateFlow<UiState> = combine(
        routines.observeRoutine(routineId),
        exercises.observeItems(routineId),
        transient,
    ) { routine, items, t ->
        t.copy(isLoaded = true, routine = routine, exercises = items)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    /** "Iniciar treino". Com outro em andamento, mostra a pergunta; o mesmo treino em andamento só abre. */
    fun start() {
        if (transient.value.starting) return
        transient.update { it.copy(starting = true) }
        viewModelScope.launch {
            val result = workouts.start(routineId)
            when {
                result == null -> Unit
                result.created || result.session.routineId == routineId -> _openSession.value = result.session.id
                else -> {
                    val hasSets = workouts.setsOf(result.session.id).isNotEmpty()
                    transient.update { it.copy(conflict = Conflict(result.session, hasSets)) }
                }
            }
            transient.update { it.copy(starting = false) }
        }
    }

    /** Na pergunta: continuar o treino em andamento. */
    fun continueOther() {
        val conflict = transient.value.conflict ?: return
        transient.update { it.copy(conflict = null) }
        _openSession.value = conflict.session.id
    }

    /**
     * Na pergunta: encerrar o atual e iniciar este. As séries do atual são RELIDAS na hora (O2 da revisão
     * da W3): a pergunta pode estar velha (uma série marcada depois, pelo modo treino). Com série, conclui;
     * sem, descarta. Se depois disso o treino em andamento ainda não é este, avisa ([UiState.endFailed]).
     */
    fun endOtherAndStart() {
        val conflict = transient.value.conflict ?: return
        transient.update { it.copy(conflict = null, starting = true) }
        viewModelScope.launch {
            val otherId = conflict.session.id
            val ended = if (workouts.setsOf(otherId).isNotEmpty()) workouts.finish(otherId) != null else workouts.discard(otherId)
            // O aviso agendado era do treino que saiu (um por vez): sai com ele (O2 da revisão da W4).
            if (ended) restAlerts.cancel()
            val result = workouts.start(routineId)
            if (result != null && result.session.routineId == routineId) {
                _openSession.value = result.session.id
            } else {
                transient.update { it.copy(endFailed = true) }
            }
            transient.update { it.copy(starting = false) }
        }
    }

    /** A tela mostrou o aviso de [UiState.endFailed]. */
    fun onEndFailureShown() = transient.update { it.copy(endFailed = false) }

    fun dismissConflict() = transient.update { it.copy(conflict = null) }

    fun onSessionOpened() {
        _openSession.value = null
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as KalendrysApp
                WorkoutRoutineViewModel(
                    createSavedStateHandle(), app.routineRepository, app.exerciseRepository, app.workoutRepository, app.restAlerts,
                )
            }
        }
    }
}
