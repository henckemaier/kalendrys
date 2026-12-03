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
import com.kalendrys.app.data.local.entity.WorkoutSet
import com.kalendrys.app.data.repository.ExerciseRepository
import com.kalendrys.app.data.repository.WorkoutRepository
import com.kalendrys.app.domain.SetValues
import com.kalendrys.app.domain.WeightText
import com.kalendrys.app.domain.WorkoutRules
import com.kalendrys.app.domain.WorkoutSetValues
import com.kalendrys.app.domain.guide.GuideEntry
import com.kalendrys.app.domain.guide.GuideMatch
import com.kalendrys.app.reminder.GatedRestAlerts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * O modo treino de uma sessão (v1.12.0, ADR-0004 3 e 4.2): a tela não guarda cópia da sessão, mostra
 * o banco (sessão, séries e os exercícios ATUAIS da rotina). Cada toque vai ao [WorkoutRepository],
 * que decide pela regra; o descanso é o instante de fim gravado, e quem decide se ele está em curso é
 * sempre o [com.kalendrys.app.domain.RestTimer] (O2 da revisão da W2), nunca o fim gravado sozinho.
 *
 * v1.13.0 (ADR-0005 14.2, T2): uma página por exercício. Cada série mostra repetições e peso: a feita, os
 * gravados (corrigíveis, P85); a por fazer, os de partida ([WorkoutSetValues.starting], P87) ou o que a
 * pessoa já ajustou e ainda não gravou (estado só de tela, guardado no [SavedStateHandle] para sobreviver à
 * recriação). Marcar grava os números mostrados. Ao marcar a última série de um exercício sai um
 * [ExerciseDone] com a página do próximo exercício com série a fazer (P82); quem decide se avança é a tela.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutSessionViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val workouts: WorkoutRepository,
    exercises: ExerciseRepository,
    private val undoOffers: UndoOffers,
    /** O aviso do fim do descanso com a tela fora (W4, ADR-0004 4.3), dono da marca de visibilidade. */
    private val restAlerts: GatedRestAlerts,
    /**
     * O escopo do app: a decisão de agendar ao sair da frente não pode morrer com a tela (sair dela é
     * justamente quando ela é tomada; A1 da revisão da W4).
     */
    private val appScope: CoroutineScope,
) : ViewModel() {

    private val sessionId: Long = checkNotNull(savedStateHandle[WORKOUT_SESSION_ID_ARG])

    /**
     * Uma série na página: os valores MOSTRADOS (feita = gravados; por fazer = ajustados ou de partida), se
     * está feita, se é a da vez e se o "Feito" age nela (a da vez marca; a última feita desmarca).
     */
    data class SetRow(val number: Int, val values: SetValues, val done: Boolean, val current: Boolean, val canToggle: Boolean)

    /**
     * Um exercício no modo treino: as séries feitas (números), a próxima, a que pode ser desmarcada, as linhas e
     * o [guide] ilustrado do catálogo, resolvido aqui pela regra da 14.15 ([GuideMatch]); a tela não consulta o
     * catálogo (14.16). Null: sem ilustração (o cartão da T2).
     */
    data class ExerciseState(
        val item: ExerciseItem,
        val done: Set<Int>,
        val next: Int?,
        val undoable: Int?,
        val rows: List<SetRow> = emptyList(),
        val guide: GuideEntry? = null,
    ) {
        val doneCount: Int get() = done.count { it in 1..item.sets }
        val isComplete: Boolean get() = next == null
    }

    /** O exercício [name] acabou agora; [nextPage] é o próximo com série a fazer (P82), ou null se não há. */
    data class ExerciseDone(val name: String, val nextPage: Int?)

    data class UiState(
        val isLoaded: Boolean = false,
        /** Null com [isLoaded]: a sessão não existe (descartada). */
        val session: WorkoutSession? = null,
        val exercises: List<ExerciseState> = emptyList(),
        val doneSets: Int = 0,
        /**
         * Quando foi marcada a série que abriu o descanso gravado (a última feita do exercício do descanso):
         * a duração anunciada é o fim gravado menos isto (14.13, R4), um dado gravado, não o relógio.
         */
        val restStartedAt: Long? = null,
    ) {
        val isOpen: Boolean get() = session != null && session.finishedAt == null
        val canFinish: Boolean get() = isOpen && doneSets > 0

        /** Nenhuma série falta em nenhum exercício: "Concluir" ganha destaque (14.13, R2). */
        val allDone: Boolean get() = exercises.isNotEmpty() && exercises.all { it.isComplete }

        /** A página ao abrir: a do primeiro exercício com série a fazer (14.3), ou a primeira. */
        val startPage: Int get() = exercises.indexOfFirst { !it.isComplete }.coerceAtLeast(0)

        /** Nome do exercício do descanso gravado (ainda é a tela que pergunta ao RestTimer se corre). */
        val restExerciseName: String?
            get() = session?.restExerciseId?.let { id -> exercises.firstOrNull { it.item.id == id }?.item?.name }

        /** O descanso cadastrado do exercício do descanso gravado, em segundos (a barra do tempo). */
        val restExerciseSeconds: Int?
            get() = session?.restExerciseId?.let { id -> exercises.firstOrNull { it.item.id == id }?.item?.restSeconds }
    }

    /** A tela fecha (voltar à aba) depois de concluir ou descartar. */
    private val _closed = MutableStateFlow(false)
    val closed: StateFlow<Boolean> = _closed

    private val session = workouts.observeSession(sessionId)

    /** O que a pessoa ajustou nas séries por fazer e ainda não gravou, por (exercício, série). */
    private val drafts = MutableStateFlow(decodeDrafts(savedStateHandle.get<ArrayList<String>>(DRAFTS_KEY)))

    private val _events = Channel<ExerciseDone>(Channel.BUFFERED)

    /** Exercício concluído agora (P82): a tela avisa e, sem leitor de tela, vai para [ExerciseDone.nextPage]. */
    val events: Flow<ExerciseDone> = _events.receiveAsFlow()

    val uiState: StateFlow<UiState> = session.flatMapLatest { s ->
        if (s == null) {
            flowOf(UiState(isLoaded = true, session = null))
        } else {
            // As séries do último treino concluído da rotina: lidas uma vez, de onde parte o peso (P87).
            val lastSets = flow { emit(workouts.lastFinishedSets(s.routineId)) }
            combine(exercises.observeItems(s.routineId), workouts.observeSets(s.id), lastSets, drafts) { items, sets, last, draft ->
                UiState(
                    isLoaded = true,
                    session = s,
                    exercises = items.map { item -> exerciseState(item, sets, last, draft) },
                    doneSets = sets.size,
                    // N2 do QA (ADR-0005 14.21): a série que abriu o descanso é a de MAIOR NÚMERO do exercício do
                    // descanso, e não a de maior hora (o relógio do aparelho pode andar para trás entre duas séries).
                    restStartedAt = s.restExerciseId?.let { id -> sets.filter { it.exerciseId == id }.maxByOrNull { it.setNumber }?.doneAt },
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    private fun exerciseState(
        item: ExerciseItem,
        sets: List<WorkoutSet>,
        last: List<WorkoutSet>,
        draft: Map<Pair<Long, Int>, SetValues>,
    ): ExerciseState {
        val next = WorkoutRules.nextSet(item, sets)
        val undoable = WorkoutRules.undoableSet(item.id, sets)
        val recorded = sets.filter { it.exerciseId == item.id }.associateBy { it.setNumber }
        val rows = (1..item.sets.coerceAtLeast(0)).map { n ->
            val set = recorded[n]
            if (set != null) {
                SetRow(n, SetValues(set.reps, set.load), done = true, current = false, canToggle = n == undoable)
            } else {
                val values = draft[item.id to n] ?: WorkoutSetValues.starting(item, n, last)
                SetRow(n, values, done = false, current = n == next, canToggle = n == next)
            }
        }
        // Até a B4 trazer a coluna catalogKey, a chave é nula: o guia sai só pelo nome (14.16).
        val guide = GuideMatch.resolve(item.name, catalogKey = null)
        return ExerciseState(item = item, done = recorded.keys, next = next, undoable = undoable, rows = rows, guide = guide)
    }

    /**
     * Toque no "Feito" da série [setNumber] do exercício [exerciseId]: a próxima marca, com os números que a
     * página mostra (14.8 R1); a última feita desmarca. As outras não fazem nada (a tela nem as libera).
     * Toque duplo: o repositório grava uma vez só. Marcada a última série do exercício, sai um [ExerciseDone].
     */
    fun toggleSet(exerciseId: Long, setNumber: Int) {
        val state = uiState.value
        val index = state.exercises.indexOfFirst { it.item.id == exerciseId }
        val exercise = state.exercises.getOrNull(index) ?: return
        viewModelScope.launch {
            when (setNumber) {
                exercise.next -> {
                    // A1 da revisão da T2: o ajuste mais recente é o do rascunho (síncrono); a linha do uiState pode
                    // estar um toque atrás (+1 no peso e Feito logo em seguida gravaria o peso antigo).
                    val key = exerciseId to setNumber
                    val values = drafts.value[key] ?: exercise.rows.firstOrNull { it.number == setNumber }?.values
                    if (!workouts.markSet(sessionId, exerciseId, setNumber, values)) return@launch
                    // N1 do QA: daqui em diante um ajuste desta série é correção do gravado, mesmo antes de a tela
                    // mostrá-la feita ([change]). E o ajuste tocado ENQUANTO ela era gravada (foi para o rascunho)
                    // não se perde: se o rascunho difere do gravado, vira correção antes de o rascunho sair.
                    justMarked += key
                    corrections.withLock {
                        val pending = drafts.value[key]?.normalized()
                        if (pending != null && pending != values?.normalized()) {
                            workouts.correctSet(sessionId, exerciseId, setNumber, pending)
                        }
                        updateDrafts { it - key }
                    }
                    val after = workouts.setsOf(sessionId)
                    if (WorkoutRules.nextSet(exercise.item, after) == null) {
                        val items = state.exercises.map { it.item }
                        _events.send(ExerciseDone(exercise.item.name, WorkoutRules.nextExerciseWithSetToDo(items, after, index)))
                    }
                }
                exercise.undoable -> {
                    justMarked -= exerciseId to setNumber
                    workouts.unmarkSet(sessionId, exerciseId, setNumber)
                }
            }
        }
    }

    /** Menos ou mais uma repetição na série [setNumber] (P80): por fazer, ajusta o número; feita, corrige (P85). */
    fun stepReps(exerciseId: Long, setNumber: Int, delta: Int) = change(exerciseId, setNumber) {
        it.copy(reps = (it.reps + delta).coerceIn(1, SetValues.MAX_REPS))
    }

    /** Menos ou mais 1 no peso numérico da série (P81); peso que não é número não muda por aqui. */
    fun stepLoad(exerciseId: Long, setNumber: Int, delta: Int) = change(exerciseId, setNumber) { values ->
        WeightText.step(values.load, delta)?.let { values.copy(load = it) } ?: values
    }

    /** O peso escrito no "Editar" (texto livre; em branco = sem peso). */
    fun editLoad(exerciseId: Long, setNumber: Int, text: String) = change(exerciseId, setNumber) { it.copy(load = text) }

    private fun change(exerciseId: Long, setNumber: Int, transform: (SetValues) -> SetValues) {
        val row = uiState.value.exercises.firstOrNull { it.item.id == exerciseId }?.rows?.firstOrNull { it.number == setNumber } ?: return
        // N1: marcada agora e a tela ainda não sabe: já é série feita.
        if (row.done || (exerciseId to setNumber) in justMarked) {
            // Série feita: uma correção por vez, sempre sobre o que está GRAVADO (toques seguidos não se perdem
            // esperando a tela atualizar).
            viewModelScope.launch {
                corrections.withLock {
                    val set = workouts.setsOf(sessionId).firstOrNull { it.exerciseId == exerciseId && it.setNumber == setNumber }
                        ?: return@withLock
                    val current = SetValues(set.reps, set.load)
                    val changed = transform(current).normalized()
                    if (changed != current) workouts.correctSet(sessionId, exerciseId, setNumber, changed)
                }
            }
        } else {
            // Por fazer: sobre o rascunho atual (síncrono), não sobre a tela, que pode estar um toque atrás.
            val current = drafts.value[exerciseId to setNumber] ?: row.values
            val changed = transform(current).normalized()
            if (changed != current) updateDrafts { it + ((exerciseId to setNumber) to changed) }
        }
    }

    /** As correções de série feita, uma por vez. */
    private val corrections = Mutex()

    /**
     * As séries que este ViewModel marcou (e não desmarcou), lidas e escritas só na thread principal: um ajuste
     * nelas é correção do gravado, mesmo antes de o estado da tela trazer a marcação (N1 do QA).
     */
    private val justMarked = mutableSetOf<Pair<Long, Int>>()

    private fun updateDrafts(transform: (Map<Pair<Long, Int>, SetValues>) -> Map<Pair<Long, Int>, SetValues>) {
        val next = transform(drafts.value)
        drafts.value = next
        savedStateHandle[DRAFTS_KEY] = encodeDrafts(next)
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

    /**
     * A tela saiu da frente (app fora da tela, outra tela por cima, ou o modo treino fechado). A marca de
     * visibilidade não é desta instância (N1 do Lince na W4): é do dono do aviso ([GatedRestAlerts]), uma
     * para o app. Ele lê o fim do descanso pelo repositório, sob a trava do treino (A1 da W4), no escopo do
     * app, e só agenda se a tela continua fora quando a leitura volta. Treino encerrado ou tela fechando
     * por concluir/descartar: nada.
     */
    fun onScreenHidden() {
        if (_closed.value) return
        restAlerts.screenHidden(sessionId, appScope, stillWanted = { !_closed.value }) { workouts.runningRestEnd(sessionId) }
    }

    /** A tela voltou à frente: o descanso é dela de novo; cancela o aviso e invalida a leitura em voo. */
    fun onScreenShown() = restAlerts.screenShown()

    /** Descartar o treino (a tela confirma antes): apaga sessão e séries, não conclui nada; a tela fecha. */
    fun discard() {
        viewModelScope.launch {
            workouts.discard(sessionId)
            _closed.value = true
        }
    }

    companion object {
        private const val DRAFTS_KEY = "workout_set_drafts"

        /** O rascunho guardado como texto: "exercício|série|repetições|peso" (o peso por último, pode ter "|"). */
        internal fun encodeDrafts(drafts: Map<Pair<Long, Int>, SetValues>): ArrayList<String> =
            drafts.mapTo(ArrayList()) { (key, v) -> "${key.first}|${key.second}|${v.reps}|${v.load.orEmpty()}" }

        internal fun decodeDrafts(saved: List<String>?): Map<Pair<Long, Int>, SetValues> =
            saved.orEmpty().mapNotNull { line ->
                val parts = line.split('|', limit = 4)
                val exercise = parts.getOrNull(0)?.toLongOrNull()
                val number = parts.getOrNull(1)?.toIntOrNull()
                val reps = parts.getOrNull(2)?.toIntOrNull()
                if (exercise == null || number == null || reps == null) {
                    null
                } else {
                    (exercise to number) to SetValues(reps, parts.getOrNull(3)).normalized()
                }
            }.toMap()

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
