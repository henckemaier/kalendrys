package com.kalendrys.app.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kalendrys.app.R
import com.kalendrys.app.domain.RestTimer
import com.kalendrys.app.ui.components.AppScaffold
import com.kalendrys.app.ui.components.AppTopBar
import com.kalendrys.app.ui.components.ConfirmDialog
import com.kalendrys.app.ui.components.EmptyState
import com.kalendrys.app.ui.components.LocalAppClock
import com.kalendrys.app.ui.components.TopBarAction
import com.kalendrys.app.ui.components.bottomBarInsets
import com.kalendrys.app.ui.components.plus
import com.kalendrys.app.ui.routineeditor.exerciseSubtitle
import com.kalendrys.app.ui.theme.Spacing
import kotlinx.coroutines.delay

/**
 * Modo treino (v1.12.0, ADR-0004 3, 4.2 e 4.5): uma caixa por série, só marcar (P56); o descanso do
 * exercício com o tempo restante, "+30 s" e "Pular" (P57); o guia num toque no exercício (P61);
 * "Concluir treino" com o Desfazer de sempre (P59). A tela fica ligada enquanto está aberta (P58).
 *
 * Descanso: o fim é o instante gravado na sessão; a tela mostra o que falta até ele, relendo o relógio
 * do app, e SEMPRE pergunta ao [RestTimer.isRunning] se ele corre (O2 da revisão da W2): um fim que já
 * passou e continua gravado não é descanso. Leitor de tela (4.5): anuncia o início (com a duração) e o
 * fim; o tempo restante não é anunciado a cada segundo, só lido com o foco no temporizador.
 */
@Composable
fun WorkoutSessionScreen(
    onBack: () -> Unit,
    viewModel: WorkoutSessionViewModel = viewModel(factory = WorkoutSessionViewModel.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val closed by viewModel.closed.collectAsStateWithLifecycle()
    var guideFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(closed) { if (closed) onBack() }
    // Só com o treino aberto (O1 da revisão da W3): a mensagem de treino encerrado não segura a tela.
    if (state.isOpen) KeepScreenOn()
    RestAlertsWhileHidden(viewModel)

    val session = state.session
    val clock = LocalAppClock.current
    val restEndsAt = session?.restEndsAt
    // O agora relido enquanto o descanso corre; parado, não acorda a tela à toa.
    val now by produceState(clock.nowMillis(), restEndsAt) {
        value = clock.nowMillis()
        while (restEndsAt != null && value < restEndsAt) {
            delay(TICK_MS)
            value = clock.nowMillis()
        }
    }
    val running = RestTimer.isRunning(restEndsAt, now)
    val announcement = rememberRestAnnouncement(
        // O descanso é o do exercício e da série que o abriu: "+30 s" e mexer em OUTRO exercício não
        // mudam a chave (não é um descanso novo).
        restKey = session?.restExerciseId?.let { id -> "$id-${state.exercises.firstOrNull { it.item.id == id }?.done?.size}" },
        running = running,
        remainingMillis = restEndsAt?.let { RestTimer.remainingMillis(it, now) } ?: 0L,
    )

    val discardLabel = stringResource(R.string.workout_discard)
    AppScaffold(
        topBar = {
            AppTopBar(
                title = session?.routineName ?: stringResource(R.string.workout_tab_title),
                onBack = onBack,
                menu = if (state.isOpen) listOf(TopBarAction(discardLabel) { confirmDiscard = true }) else emptyList(),
            )
        },
        bottomBar = {
            if (state.isOpen) {
                Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(bottomBarInsets)
                            .padding(horizontal = Spacing.l, vertical = Spacing.s),
                    ) {
                        // Sempre presente (vazio sem aviso): o leitor anuncia quando o texto muda.
                        Text(
                            text = announcement,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .testTag("workout_rest_announcement")
                                .semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        if (running && restEndsAt != null) {
                            RestPanel(
                                exerciseName = state.restExerciseName,
                                remainingMillis = RestTimer.remainingMillis(restEndsAt, now),
                                onExtend = viewModel::extendRest,
                                onSkip = viewModel::skipRest,
                            )
                        }
                        Button(
                            onClick = viewModel::finish,
                            enabled = state.canFinish,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = Spacing.s)
                                .testTag("workout_finish"),
                        ) { Text(stringResource(R.string.workout_finish)) }
                    }
                }
            }
        },
    ) { padding ->
        when {
            !state.isLoaded || closed -> Unit
            !state.isOpen -> EmptyState(
                icon = Icons.Outlined.EventBusy,
                title = stringResource(R.string.workout_closed),
                message = "",
                contentPadding = padding,
            )
            else -> LazyColumn(contentPadding = padding.plus(horizontal = Spacing.l, top = Spacing.s, bottom = Spacing.l)) {
                itemsIndexed(state.exercises, key = { _, it -> it.item.id }) { _, exercise ->
                    ExerciseBlock(
                        exercise = exercise,
                        onOpenGuide = { guideFor = exercise.item.id },
                        onToggle = { number -> viewModel.toggleSet(exercise.item.id, number) },
                    )
                }
            }
        }
    }

    state.exercises.firstOrNull { it.item.id == guideFor }?.item?.let { item ->
        GuideDialog(name = item.name, guide = item.guide, onDismiss = { guideFor = null })
    }
    if (confirmDiscard && session != null) {
        ConfirmDialog(
            title = stringResource(R.string.workout_discard_title),
            text = stringResource(R.string.workout_discard_message, session.routineName),
            confirmLabel = discardLabel,
            onConfirm = {
                confirmDiscard = false
                viewModel.discard()
            },
            onDismiss = { confirmDiscard = false },
        )
    }
}

/**
 * O aviso do fim do descanso com a tela fora (W4, ADR-0004 4.3): ao sair da frente (app em segundo plano,
 * outra tela por cima, girar, fechar) o modo treino agenda o alarme do fim, se o descanso corre; ao voltar,
 * cancela (o aviso já mostrado sai junto). O temporizador da tela é o aviso enquanto ela está à frente.
 */
@Composable
private fun RestAlertsWhileHidden(viewModel: WorkoutSessionViewModel) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onScreenShown()
                Lifecycle.Event.ON_STOP -> viewModel.onScreenHidden()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onScreenHidden()
        }
    }
}

/** A tela fica ligada enquanto o modo treino está composto (P58); sair dela desliga. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/**
 * O texto que o leitor anuncia (4.5): "Descanso de 1 min 30 s começou" quando um descanso NOVO começa
 * ([restKey] muda com ele correndo) e "Descanso terminou" quando ele acaba sozinho. Pular não anuncia
 * fim (foi a pessoa). Entre os dois, o texto fica parado: nada é anunciado a cada segundo.
 */
@Composable
private fun rememberRestAnnouncement(restKey: String?, running: Boolean, remainingMillis: Long): String {
    var text by rememberSaveable { mutableStateOf("") }
    // O descanso cujo início já foi anunciado e cujo fim ainda não. Sai quando ele acaba (fim anunciado)
    // ou é cancelado (sem descanso gravado): marcar, desmarcar e marcar de novo a mesma série dá a mesma
    // chave e tem de anunciar de novo (A1 da revisão da W3).
    var announcedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val started = stringResource(R.string.workout_rest_started, restDurationLabel((remainingMillis + 999) / 1000))
    val ended = stringResource(R.string.workout_rest_ended)
    LaunchedEffect(restKey, running) {
        when {
            restKey == null -> {
                announcedKey = null
                text = ""
            }
            running && restKey != announcedKey -> {
                announcedKey = restKey
                text = started
            }
            !running && restKey == announcedKey -> {
                announcedKey = null
                text = ended
            }
        }
    }
    return text
}

/** O descanso em curso: exercício, tempo restante (lido só com o foco), "+30 s" e "Pular" (48dp). */
@Composable
private fun RestPanel(exerciseName: String?, remainingMillis: Long, onExtend: () -> Unit, onSkip: () -> Unit) {
    val remainingDescription = stringResource(R.string.workout_rest_remaining, restDurationLabel((remainingMillis + 999) / 1000))
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Spacing.xs)
            .testTag("workout_rest"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (exerciseName != null) {
                    Text(
                        text = stringResource(R.string.workout_rest_title, exerciseName),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                    )
                }
                Text(
                    text = clockLabel(remainingMillis),
                    style = MaterialTheme.typography.displaySmall,
                    modifier = Modifier
                        .testTag("workout_rest_clock")
                        .clearAndSetSemantics { contentDescription = remainingDescription },
                )
            }
            val extendDescription = stringResource(R.string.workout_rest_extend_description)
            val skipDescription = stringResource(R.string.workout_rest_skip_description)
            OutlinedButton(
                onClick = onExtend,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = extendDescription },
            ) { Text(stringResource(R.string.workout_rest_extend)) }
            FilledTonalButton(
                onClick = onSkip,
                modifier = Modifier
                    .padding(start = Spacing.s)
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = skipDescription },
            ) { Text(stringResource(R.string.workout_rest_skip)) }
        }
    }
}

/** Um exercício: cabeçalho (toque abre o guia) e uma caixa por série. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExerciseBlock(
    exercise: WorkoutSessionViewModel.ExerciseState,
    onOpenGuide: () -> Unit,
    onToggle: (Int) -> Unit,
) {
    val item = exercise.item
    val progress = if (exercise.next == null) {
        stringResource(R.string.workout_exercise_done)
    } else {
        pluralStringResource(R.plurals.workout_exercise_progress, item.sets, exercise.doneCount, item.sets)
    }
    Column(modifier = Modifier.padding(vertical = Spacing.s)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(MaterialTheme.shapes.small)
                .clickable(onClickLabel = stringResource(R.string.workout_guide_open, item.name), onClick = onOpenGuide)
                .padding(vertical = Spacing.xs)
                .testTag("workout_block_${item.id}"),
        ) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = "${exerciseSubtitle(item.sets, item.reps, item.load, item.restSeconds)} · $progress",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
            modifier = Modifier.padding(top = Spacing.xs),
        ) {
            for (number in 1..item.sets) {
                val description = if (item.load != null) {
                    pluralStringResource(R.plurals.workout_set_description_load, item.reps, item.name, number, item.sets, item.reps, item.load)
                } else {
                    pluralStringResource(R.plurals.workout_set_description, item.reps, item.name, number, item.sets, item.reps)
                }
                SetBox(
                    number = number,
                    done = number in exercise.done,
                    // Só a próxima marca e só a última feita desmarca (as séries vão em ordem).
                    enabled = number == exercise.next || number == exercise.undoable,
                    description = description,
                    tag = "workout_set_${item.id}_$number",
                    onToggle = { onToggle(number) },
                )
            }
        }
    }
}

/**
 * Uma série: caixa de 48dp, um nó para o leitor (4.5) com exercício, número, repetições e o estado
 * (feita ou não feita), papel de caixa de seleção.
 */
@Composable
private fun SetBox(number: Int, done: Boolean, enabled: Boolean, description: String, tag: String, onToggle: () -> Unit) {
    val doneLabel = stringResource(R.string.workout_set_done)
    val notDoneLabel = stringResource(R.string.workout_set_not_done)
    val colors = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (done) colors.primary else colors.surfaceContainerHigh)
            .border(width = 1.dp, color = if (enabled && !done) colors.primary else colors.outlineVariant, shape = CircleShape)
            .toggleable(value = done, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics {
                contentDescription = description
                stateDescription = if (done) doneLabel else notDoneLabel
            }
            .testTag(tag),
    ) {
        if (done) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = colors.onPrimary)
        } else {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) colors.onSurface else colors.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
}

/** Releitura do relógio enquanto o descanso corre. */
private const val TICK_MS = 250L
