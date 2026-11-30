package com.kalendrys.app.ui.workout

import android.content.res.Resources
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalResources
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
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
import com.kalendrys.app.ui.components.isCompactHeight
import com.kalendrys.app.ui.components.plus
import com.kalendrys.app.ui.components.windowHeightDp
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
 *
 * Matriz da Coruja na W5 (ADR-0004 5.2.4): a duração anunciada é lida do relógio na hora de anunciar,
 * nunca do "agora" que a tela guarda para desenhar (parado sem descanso, ele está velho); a 320dp com
 * fonte 2.0 os botões do descanso descem para a linha de baixo; em janela baixa o descanso e Concluir
 * ficam numa faixa só. Em todos, ao menos um exercício inteiro fica à vista e marcável no descanso.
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
        restEndsAt = restEndsAt,
    )
    // Janela baixa (paisagem de telefone, 5.2.4): painel do descanso e Concluir numa faixa só.
    val compactHeight = isCompactHeight(windowHeightDp())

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
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 3.dp,
                    modifier = Modifier.testTag("workout_bottom_bar"),
                ) {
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
                        val finishButton = @Composable { modifier: Modifier ->
                            Button(
                                onClick = viewModel::finish,
                                enabled = state.canFinish,
                                modifier = modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("workout_finish"),
                            ) { Text(stringResource(R.string.workout_finish)) }
                        }
                        if (running && restEndsAt != null && compactHeight) {
                            CompactRestStrip(
                                exerciseName = state.restExerciseName,
                                remainingMillis = RestTimer.remainingMillis(restEndsAt, now),
                                onExtend = viewModel::extendRest,
                                onSkip = viewModel::skipRest,
                                finishButton = finishButton,
                            )
                        } else {
                            if (running && restEndsAt != null) {
                                RestPanel(
                                    exerciseName = state.restExerciseName,
                                    remainingMillis = RestTimer.remainingMillis(restEndsAt, now),
                                    onExtend = viewModel::extendRest,
                                    onSkip = viewModel::skipRest,
                                )
                            }
                            finishButton(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = Spacing.s),
                            )
                        }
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
private fun rememberRestAnnouncement(restKey: String?, running: Boolean, restEndsAt: Long?): String {
    var text by rememberSaveable { mutableStateOf("") }
    // O descanso cujo início já foi anunciado e cujo fim ainda não. Sai quando ele acaba (fim anunciado)
    // ou é cancelado (sem descanso gravado): marcar, desmarcar e marcar de novo a mesma série dá a mesma
    // chave e tem de anunciar de novo (A1 da revisão da W3).
    var announcedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val resources = LocalResources.current
    val clock = LocalAppClock.current
    val endsAt by rememberUpdatedState(restEndsAt)
    val ended = stringResource(R.string.workout_rest_ended)
    LaunchedEffect(restKey, running) {
        when {
            restKey == null -> {
                announcedKey = null
                text = ""
            }
            running && restKey != announcedKey -> {
                // BUG1 da matriz da Coruja (5.2.4): o que falta é lido do relógio AGORA, pelo fim gravado.
                // O "agora" da tela fica parado sem descanso e, velho, somaria o tempo parado à duração.
                val end = endsAt
                val now = clock.nowMillis()
                if (end == null || !RestTimer.isRunning(end, now)) return@LaunchedEffect
                announcedKey = restKey
                val seconds = (RestTimer.remainingMillis(end, now) + 999) / 1000
                text = resources.getString(R.string.workout_rest_started, restDurationText(resources, seconds))
            }
            !running && restKey == announcedKey -> {
                announcedKey = null
                text = ended
            }
        }
    }
    return text
}

/**
 * O descanso em curso: exercício, tempo restante (lido só com o foco), "+30 s" e "Pular" (48dp).
 * BUG2 da matriz da Coruja (5.2.4): os botões ficam ao lado do texto só se sobra para o texto ao menos a
 * largura do relógio e a do botão mais largo; senão descem para a linha de baixo (e, se nem lado a lado
 * cabem ali, um embaixo do outro). O texto nunca fica mais estreito que um botão. O nome vai numa linha.
 */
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
        val gap = Spacing.s
        Layout(
            contents = listOf(
                {
                    if (exerciseName != null) {
                        Text(
                            text = stringResource(R.string.workout_rest_title, exerciseName),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("workout_rest_title"),
                        )
                    }
                },
                {
                    Text(
                        text = clockLabel(remainingMillis),
                        style = MaterialTheme.typography.displaySmall,
                        maxLines = 1,
                        modifier = Modifier
                            .testTag("workout_rest_clock")
                            .clearAndSetSemantics { contentDescription = remainingDescription },
                    )
                },
                { ExtendRestButton(onExtend) },
                { SkipRestButton(onSkip) },
            ),
            modifier = Modifier
                .padding(horizontal = Spacing.l, vertical = Spacing.s)
                .testTag("workout_rest_body"),
        ) { (nameMeasurables, clockMeasurables, extendMeasurables, skipMeasurables), constraints ->
            val width = constraints.maxWidth
            val gapPx = gap.roundToPx()
            val loose = Constraints(maxWidth = width)
            val extend = extendMeasurables.first().measure(loose)
            val skip = skipMeasurables.first().measure(loose)
            val buttonsWidth = extend.width + gapPx + skip.width
            val buttonsHeight = maxOf(extend.height, skip.height)
            val clockWidth = clockMeasurables.first().maxIntrinsicWidth(Constraints.Infinity)
            val textWidth = width - buttonsWidth - gapPx
            val sideBySide = textWidth >= maxOf(clockWidth, extend.width, skip.width)
            // Na linha de baixo, os dois lado a lado se cabem; senão, um embaixo do outro.
            val buttonsInRow = buttonsWidth <= width

            val textConstraints = Constraints(maxWidth = if (sideBySide) textWidth else width)
            val name = nameMeasurables.firstOrNull()?.measure(textConstraints)
            val clock = clockMeasurables.first().measure(textConstraints)
            val textHeight = (name?.height ?: 0) + clock.height
            val belowHeight = if (buttonsInRow) buttonsHeight else extend.height + gapPx + skip.height
            val height = if (sideBySide) maxOf(textHeight, buttonsHeight) else textHeight + gapPx + belowHeight
            layout(width, height) {
                val textTop = if (sideBySide) (height - textHeight) / 2 else 0
                name?.placeRelative(0, textTop)
                clock.placeRelative(0, textTop + (name?.height ?: 0))
                when {
                    sideBySide -> {
                        val top = (height - buttonsHeight) / 2
                        skip.placeRelative(width - skip.width, top + (buttonsHeight - skip.height) / 2)
                        extend.placeRelative(width - buttonsWidth, top + (buttonsHeight - extend.height) / 2)
                    }
                    buttonsInRow -> {
                        val top = textHeight + gapPx
                        skip.placeRelative(width - skip.width, top + (buttonsHeight - skip.height) / 2)
                        extend.placeRelative(width - buttonsWidth, top + (buttonsHeight - extend.height) / 2)
                    }
                    else -> {
                        val top = textHeight + gapPx
                        extend.placeRelative(width - extend.width, top)
                        skip.placeRelative(width - skip.width, top + extend.height + gapPx)
                    }
                }
            }
        }
    }
}

/**
 * BUG3 da matriz da Coruja (5.2.4): em janela baixa (paisagem de telefone), o descanso e Concluir numa
 * faixa só, com o tempo em letra menor e sem a linha do nome do exercício (que segue na leitura do
 * tempo pelo leitor de tela), os três botões na mesma linha.
 */
@Composable
private fun CompactRestStrip(
    exerciseName: String?,
    remainingMillis: Long,
    onExtend: () -> Unit,
    onSkip: () -> Unit,
    finishButton: @Composable (Modifier) -> Unit,
) {
    val remaining = stringResource(R.string.workout_rest_remaining, restDurationLabel((remainingMillis + 999) / 1000))
    val clockDescription = exerciseName?.let { "${stringResource(R.string.workout_rest_title, it)}, $remaining" } ?: remaining
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Spacing.xs),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .weight(1f)
                .testTag("workout_rest"),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = Spacing.m, vertical = Spacing.xs),
            ) {
                Text(
                    text = clockLabel(remainingMillis),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("workout_rest_clock")
                        .clearAndSetSemantics { contentDescription = clockDescription },
                )
                RestButtons(onExtend = onExtend, onSkip = onSkip)
            }
        }
        finishButton(Modifier)
    }
}

/** "+30 s" e "Pular" lado a lado (a faixa da janela baixa). */
@Composable
private fun RestButtons(onExtend: () -> Unit, onSkip: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
        ExtendRestButton(onExtend)
        SkipRestButton(onSkip)
    }
}

/** "+30 s", 48dp; o contorno na cor de conteúdo do painel (lê no tema escuro, 5.2.4). */
@Composable
private fun ExtendRestButton(onExtend: () -> Unit) {
    val description = stringResource(R.string.workout_rest_extend_description)
    val panelContent = LocalContentColor.current
    OutlinedButton(
        onClick = onExtend,
        border = BorderStroke(1.dp, panelContent),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = panelContent),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .semantics { contentDescription = description },
    ) { Text(stringResource(R.string.workout_rest_extend), maxLines = 1) }
}

/** "Pular", 48dp. */
@Composable
private fun SkipRestButton(onSkip: () -> Unit) {
    val description = stringResource(R.string.workout_rest_skip_description)
    FilledTonalButton(
        onClick = onSkip,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .semantics { contentDescription = description },
    ) { Text(stringResource(R.string.workout_rest_skip), maxLines = 1) }
}

/** A mesma conta de [restDurationLabel], fora da composição (o anúncio monta o texto na hora). */
private fun restDurationText(resources: Resources, totalSeconds: Long): String {
    val seconds = totalSeconds.coerceAtLeast(0L)
    val minutes = (seconds / 60).toInt()
    val rest = (seconds % 60).toInt()
    return when {
        minutes == 0 -> resources.getString(R.string.workout_seconds, rest)
        rest == 0 -> resources.getString(R.string.workout_minutes, minutes)
        else -> resources.getString(R.string.workout_minutes_seconds, minutes, rest)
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
