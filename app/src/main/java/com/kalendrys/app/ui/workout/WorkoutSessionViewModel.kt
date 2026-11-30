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
import com.kalendrys.app.UndoOffers
import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.WorkoutSession
import com.kalendrys.app.data.repository.ExerciseRepository
import com.kalendrys.app.data.repository.WorkoutRepository
import com.kalendrys.app.domain.WorkoutRules
import com.kalendrys.app.reminder.WorkoutRestAlerts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * O modo treino de uma sessão (v1.12.0, ADR-0004 3 e 4.2): a tela não guarda cópia da sessão, mostra
 * o banco (sessão, séries e os exercícios ATUAIS da rotina). Cada toque vai ao [WorkoutRepository],
 * que decide pela regra; o descanso é o instante de fim gravado, e quem decide se ele está em curso é
 * sempre o [com.kalendrys.app.domain.RestTimer] (O2 da revisão da W2), nunca o fim gravado sozinho.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutSessionViewModel(
    savedStateHandle: SavedStateHandle,
    private val workouts: WorkoutRepository,
    exercises: ExerciseRepository,
    private val undoOffers: UndoOffers,
    /** O aviso do fim do descanso com a tela fora (W4, ADR-0004 4.3). */
    private val restAlerts: WorkoutRestAlerts,
    /**
     * O escopo do app: a decisão de agendar ao sair da frente não pode morrer com a tela (sair dela é
     * justamente quando ela é tomada; A1 da revisão da W4).
     */
    private val appScope: CoroutineScope,
) : ViewModel() {

    private val sessionId: Long = checkNotNull(savedStateHandle[WORKOUT_SESSION_ID_ARG])

    /** Um exercício no modo treino: as séries feitas (números), a próxima e a que pode ser desmarcada. */
    data class ExerciseState(
        val item: ExerciseItem,
        val done: Set<Int>,
        val next: Int?,
        val undoable: Int?,
    ) {
        val doneCount: Int get() = done.count { it in 1..item.sets }
    }

    data class UiState(
        val isLoaded: Boolean = false,
        /** Null com [isLoaded]: a sessão não existe (descartada). */
        val session: WorkoutSession? = null,
        val exercises: List<ExerciseState> = emptyList(),
        val doneSets: Int = 0,
    ) {
        val isOpen: Boolean get() = session != null && session.finishedAt == null
        val canFinish: Boolean get() = isOpen && doneSets > 0

        /** Nome do exercício do descanso gravado (ainda é a tela que pergunta ao RestTimer se corre). */
        val restExerciseName: String?
            get() = session?.restExerciseId?.let { id -> exercises.firstOrNull { it.item.id == id }?.item?.name }
    }

    /** A tela fecha (voltar à aba) depois de concluir ou descartar. */
    private val _closed = MutableStateFlow(false)
    val closed: StateFlow<Boolean> = _closed

    private val session = workouts.observeSession(sessionId)

    val uiState: StateFlow<UiState> = session.flatMapLatest { s ->
        if (s == null) {
            flowOf(UiState(isLoaded = true, session = null))
        } else {
            combine(exercises.observeItems(s.routineId), workouts.observeSets(s.id)) { items, sets ->
                UiState(
                    isLoaded = true,
                    session = s,
                    exercises = items.map { item ->
                        ExerciseState(
                            item = item,
                            done = WorkoutRules.doneNumbers(item.id, sets),
                            next = WorkoutRules.nextSet(item, sets),
                            undoable = WorkoutRules.undoableSet(item.id, sets),
                        )
                    },
                    doneSets = sets.size,
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    /**
     * Toque na série [setNumber] do exercício [exerciseId]: a próxima marca; a última feita desmarca.
     * As outras não fazem nada (a tela nem as libera). Toque duplo: o repositório grava uma vez só.
     */
    fun toggleSet(exerciseId: Long, setNumber: Int) {
        val exercise = uiState.value.exercises.firstOrNull { it.item.id == exerciseId } ?: return
        viewModelScope.launch {
            when (setNumber) {
                exercise.next -> workouts.markSet(sessionId, exerciseId, setNumber)
                exercise.undoable -> workouts.unmarkSet(sessionId, exerciseId, setNumber)
            }
        }
    }

    fun extendRest() {
        viewModelScope.launch { workouts.extendRest(sessionId) }
    }

    fun skipRest() {
        viewModelScope.launch { workouts.skipRest(sessionId) }
    }

    /** "Concluir treino": pelo app, com o Desfazer de sempre (a mensagem aparece na aba); a tela fecha. */
    fun finish() {
        if (!uiState.value.canFinish) return
        undoOffers.finishWorkout(sessionId)
        _closed.value = true
    }

    /** Trava das decisões de agendar e cancelar o aviso: nenhuma passa à frente da outra. */
    private val alertLock = Any()

    /** A tela está fora da frente; [visibility] muda a cada saída e volta (a leitura velha não vale). */
    private var hidden = false
    private var visibility = 0

    /**
     * A tela saiu da frente (app fora da tela, outra tela por cima, ou o modo treino fechado). A1 da
     * revisão da W4: NÃO decide pelo estado da tela, que pode estar velho (marcar e apagar a tela logo
     * depois). No escopo do app, lê o fim do descanso pelo repositório, sob a trava do treino (espera a
     * marcação em andamento), e só agenda se a tela CONTINUA fora quando a leitura volta. Descanso vencido
     * ou ausente, treino encerrado ou tela fechando por concluir/descartar: nada.
     */
    fun onScreenHidden() {
        if (_closed.value) return
        val ticket = synchronized(alertLock) {
            hidden = true
            ++visibility
        }
        appScope.launch {
            val endsAt = workouts.runningRestEnd(sessionId) ?: return@launch
            synchronized(alertLock) {
                if (hidden && visibility == ticket && !_closed.value) restAlerts.schedule(sessionId, endsAt)
            }
        }
    }

    /** A tela voltou à frente: o descanso é dela de novo; cancela o aviso agendado ou já mostrado. */
    fun onScreenShown() = synchronized(alertLock) {
        hidden = false
        ++visibility
        restAlerts.cancel()
    }

    /** Descartar o treino (a tela confirma antes): apaga sessão e séries, não conclui nada; a tela fecha. */
    fun discard() {
        viewModelScope.launch {
            workouts.discard(sessionId)
            _closed.value = true
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as KalendrysApp
                WorkoutSessionViewModel(
                    createSavedStateHandle(), app.workoutRepository, app.exerciseRepository, app.undoOffers, app.restAlerts, app.editScope,
                )
            }
        }
    }
}
