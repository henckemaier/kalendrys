package com.kalendrys.app.ui.workout

import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material.icons.outlined.Info
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kalendrys.app.R
import com.kalendrys.app.domain.RestTimer
import com.kalendrys.app.ui.components.AppScaffold
import com.kalendrys.app.ui.components.ConfirmDialog
import com.kalendrys.app.ui.components.EmptyState
import com.kalendrys.app.ui.components.ExerciseGuideDialog
import com.kalendrys.app.ui.components.GuideStepCard
import com.kalendrys.app.ui.components.GuideTexts
import com.kalendrys.app.ui.components.LocalAppClock
import com.kalendrys.app.ui.components.bottomBarInsets
import com.kalendrys.app.ui.components.isCompactHeight
import com.kalendrys.app.ui.components.windowHeightDp
import com.kalendrys.app.ui.theme.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Modo treino por páginas (v1.13.0, ADR-0005 14.2, 14.4 e 14.5; P79 a P87), sobre a mesma rota e o mesmo
 * ViewModel da v1.12.0 (as regras do aviso do descanso, ADR-0004 4.3 e 5.2.3, não mudam).
 *
 * - Topo: sair (deixa o treino em andamento), nome do treino, "Exercício n de N" e "Concluir" (com o
 *   Desfazer de sempre); o descartar fica no menu. Abaixo, a barra de progresso por exercício (decorativa).
 * - Uma página por exercício: nome, meta, o cartão "Como fazer" (o desenho do guia entra na T3) e a tabela
 *   de séries ([WorkoutSetTable]): menos e mais de repetições e de peso, "Feito"; só a próxima marca, só a
 *   última feita desmarca, feita pode ser corrigida (P85).
 * - Embaixo, PRESO à tela e fora da página que desliza: o aviso "X concluído", o descanso e "Anterior" e
 *   "Próximo". Em janela baixa (paisagem) tudo numa faixa; em tela estreita com fonte grande o descanso vira
 *   faixa (14.4).
 * - Avanço (P82): ao concluir um exercício a tela vai sozinha para o próximo com série a fazer, salvo com o
 *   leitor de tela ligado (aí só anuncia). Com as animações do sistema desligadas, a troca é seca.
 *
 * Descanso: o fim é o instante gravado na sessão; a tela mostra o que falta até ele, relendo o relógio do
 * app, e SEMPRE pergunta ao [RestTimer.isRunning] se ele corre (O2 da revisão da W2). Leitor de tela
 * (ADR-0004 4.5): anuncia o início (com a duração lida do relógio na hora, BUG1 da W5) e o fim; o tempo
 * restante só é lido com o foco no temporizador. A tela fica ligada enquanto o treino está aberto (P58).
 */
@Composable
fun WorkoutSessionScreen(
    onBack: () -> Unit,
    viewModel: WorkoutSessionViewModel = viewModel(factory = WorkoutSessionViewModel.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val closed by viewModel.closed.collectAsStateWithLifecycle()

    LaunchedEffect(closed) { if (closed) onBack() }
    // Só com o treino aberto (O1 da revisão da W3): a mensagem de treino encerrado não segura a tela.
    if (state.isOpen) KeepScreenOn()
    RestAlertsWhileHidden(viewModel)

    when {
        !state.isLoaded || closed -> Unit
        !state.isOpen || state.exercises.isEmpty() -> AppScaffold(
            topBar = { SessionTopBar(state, position = null, onExit = onBack, onFinish = viewModel::finish, onDiscard = null) },
        ) { padding ->
            EmptyState(
                icon = Icons.Outlined.EventBusy,
                title = stringResource(if (state.isOpen) R.string.workout_no_exercises_title else R.string.workout_closed),
                message = "",
                contentPadding = padding,
            )
        }
        // Composta só com os exercícios carregados: a página de abertura sai deles (14.3).
        else -> OpenSession(state, viewModel, onBack)
    }
}

@Composable
private fun OpenSession(state: WorkoutSessionViewModel.UiState, viewModel: WorkoutSessionViewModel, onExit: () -> Unit) {
    val pagerState = rememberPagerState(initialPage = state.startPage) { state.exercises.size }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var guideFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var completed by rememberSaveable { mutableStateOf<String?>(null) }
    // D1 (14.26): o passo do cartão de cada exercício, guardado FORA da página, acima do pager: a página que sai
    // da composição (longe da vista) não leva o passo junto, e ele sobrevive a girar.
    var guideSteps by rememberSaveable(stateSaver = GuideStepsSaver) { mutableStateOf(emptyMap<Long, Int>()) }
    // F1 (14.26): o texto do anúncio do descanso, o mesmo da barra de baixo, para o guia completo falar por ele.
    var restAnnouncement by remember { mutableStateOf("") }

    val animationsOff = remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    fun goTo(page: Int) {
        scope.launch { if (animationsOff) pagerState.scrollToPage(page) else pagerState.animateScrollToPage(page) }
    }

    // P82: exercício concluído. Com o leitor de tela ligado não avança (o aviso é anunciado e o foco fica).
    LaunchedEffect(viewModel) {
        viewModel.events.collect { done ->
            completed = done.name
            val screenReader = context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
            if (!screenReader) done.nextPage?.let(::goTo)
        }
    }
    LaunchedEffect(completed) {
        if (completed != null) {
            delay(COMPLETED_MS)
            completed = null
        }
    }
    val compactHeight = isCompactHeight(windowHeightDp())
    // R7b (reteste da T2): depois de QUALQUER troca de página (para a frente ou para trás), com o leitor de
    // tela ligado, o foco vai para o cabeçalho da página. Na abertura, não.
    val openedOn = rememberSaveable { pagerState.settledPage }
    var pageChanged by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(pagerState.settledPage) { if (pagerState.settledPage != openedOn) pageChanged = true }

    AppScaffold(
        topBar = {
            SessionTopBar(
                state = state,
                position = pagerState.currentPage,
                onExit = onExit,
                onFinish = viewModel::finish,
                onDiscard = { confirmDiscard = true },
            )
        },
        bottomBar = {
            SessionBottomBar(
                state = state,
                viewModel = viewModel,
                pagerState = pagerState,
                completed = completed,
                oneBand = compactHeight,
                onAnnouncement = { restAnnouncement = it },
                onPrevious = { goTo(pagerState.currentPage - 1) },
                onNext = { goTo(pagerState.currentPage + 1) },
            )
        },
    ) { padding ->
        HorizontalPager(
            state = pagerState,
            key = { state.exercises[it].item.id },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) { page ->
            val exercise = state.exercises[page]
            ExercisePage(
                exercise = exercise,
                position = page,
                total = state.exercises.size,
                landscape = compactHeight,
                landscapeFigureHeight = (windowHeightDp() * LANDSCAPE_FIGURE_FRACTION).dp,
                isShown = pagerState.settledPage == page,
                focusHeaderOnShow = pageChanged,
                step = guideSteps[exercise.item.id] ?: 0,
                onStepChange = { guideSteps = guideSteps + (exercise.item.id to it) },
                onOpenGuide = { guideFor = exercise.item.id },
                onRepsStep = { n, d -> viewModel.stepReps(exercise.item.id, n, d) },
                onLoadStep = { n, d -> viewModel.stepLoad(exercise.item.id, n, d) },
                onLoadEdit = { n, text -> viewModel.editLoad(exercise.item.id, n, text) },
                onToggle = { n -> viewModel.toggleSet(exercise.item.id, n) },
            )
        }
    }

    state.exercises.firstOrNull { it.item.id == guideFor }?.let { exercise ->
        val item = exercise.item
        val entry = exercise.guide
        val texts = entry?.let { GuideTexts.of(it.key) }
        if (entry != null && texts != null) {
            // T3 (14.16): o guia completo, com o tempo do descanso enquanto ele corre.
            ExerciseGuideDialog(
                name = item.name,
                entry = entry,
                texts = texts,
                notes = item.guide,
                sideBySide = compactHeight,
                onDismiss = { guideFor = null },
                restClock = { GuideRestClock(state) },
                restAnnouncement = restAnnouncement,
            )
        } else {
            GuideDialog(name = item.name, guide = item.guide, onDismiss = { guideFor = null })
        }
    }
    val session = state.session
    if (confirmDiscard && session != null) {
        ConfirmDialog(
            title = stringResource(R.string.workout_discard_title),
            text = stringResource(R.string.workout_discard_message, session.routineName),
            confirmLabel = stringResource(R.string.workout_discard),
            onConfirm = {
                confirmDiscard = false
                viewModel.discard()
            },
            onDismiss = { confirmDiscard = false },
        )
    }
}

/**
 * O topo (14.2 e 14.13): sair, o nome do treino, "Exercício n de N", "Concluir" e o menu com "Descartar treino".
 * Cabendo, numa linha com o nome e a posição no meio; não cabendo "Exercício n de N" inteiro numa linha (320dp
 * com fonte 2.0), em DUAS: em cima sair, "Concluir" e o menu; embaixo, na largura toda, o nome (uma linha, com
 * reticências) e a posição inteira (R1c). "Concluir" vira botão cheio quando não falta série (R2).
 */
@Composable
private fun SessionTopBar(
    state: WorkoutSessionViewModel.UiState,
    position: Int?,
    onExit: () -> Unit,
    onFinish: () -> Unit,
    onDiscard: (() -> Unit)?,
) {
    var menu by remember { mutableStateOf(false) }
    val positionText = position?.let { stringResource(R.string.workout_position, it + 1, state.exercises.size) }
    val finishText = stringResource(R.string.workout_finish_short)
    val measurer = rememberTextMeasurer()
    val positionStyle = MaterialTheme.typography.titleSmall
    val finishStyle = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    Surface(color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            // O meio de uma linha só: a largura menos sair e menu (48 cada), as margens e o "Concluir".
            val finishWidth = with(density) { measurer.measure(finishText, finishStyle).size.width.toDp() } + FINISH_PADDING * 2
            val middle = maxWidth - 48.dp * 2 - Spacing.xs * 2 - finishWidth
            val positionWidth = positionText?.let { with(density) { measurer.measure(it, positionStyle).size.width.toDp() } } ?: 0.dp
            val twoLines = positionText != null && positionWidth > middle
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = Spacing.xs),
                ) {
                    IconButton(onClick = onExit, modifier = Modifier.testTag("workout_exit")) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.workout_exit))
                    }
                    if (twoLines) {
                        Box(modifier = Modifier.weight(1f))
                    } else {
                        TopTitle(state, position, positionText, Alignment.CenterHorizontally, Modifier.weight(1f))
                    }
                    if (state.isOpen) FinishButton(state, finishText, onFinish)
                    if (onDiscard != null) {
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.workout_more))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.workout_discard)) },
                                    onClick = {
                                        menu = false
                                        onDiscard()
                                    },
                                )
                            }
                        }
                    }
                }
                if (twoLines) {
                    TopTitle(
                        state, position, positionText, Alignment.Start,
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.l)
                            .padding(bottom = Spacing.xs),
                    )
                }
                if (position != null) ProgressSegments(state, position)
            }
        }
    }
}

/** O nome do treino (uma linha, com reticências) e "Exercício n de N" inteiro, que o leitor lê com o nome do exercício. */
@Composable
private fun TopTitle(
    state: WorkoutSessionViewModel.UiState,
    position: Int?,
    positionText: String?,
    alignment: Alignment.Horizontal,
    modifier: Modifier,
) {
    Column(
        horizontalAlignment = alignment,
        modifier = modifier.semantics(mergeDescendants = true) { heading() },
    ) {
        Text(
            text = state.session?.routineName ?: stringResource(R.string.workout_tab_title),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("workout_routine_name"),
        )
        if (position != null && positionText != null) {
            // 14.4: ao mudar de página o leitor anuncia "Exercício 2 de 8" e o nome (região viva).
            val announcement = stringResource(
                R.string.workout_page_announcement, position + 1, state.exercises.size,
                state.exercises.getOrNull(position)?.item?.name.orEmpty(),
            )
            Text(
                text = positionText,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier
                    .semantics {
                        contentDescription = announcement
                        liveRegion = LiveRegionMode.Polite
                    }
                    .testTag("workout_position"),
            )
        }
    }
}

/** "Concluir": de texto enquanto falta série; cheio quando não falta nenhuma (14.13, R2). */
@Composable
private fun FinishButton(state: WorkoutSessionViewModel.UiState, text: String, onFinish: () -> Unit) {
    val modifier = Modifier
        .heightIn(min = 48.dp)
        .testTag("workout_finish")
    val padding = androidx.compose.foundation.layout.PaddingValues(horizontal = FINISH_PADDING)
    if (state.allDone) {
        Button(onClick = onFinish, enabled = state.canFinish, contentPadding = padding, modifier = modifier) {
            Text(text, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    } else {
        TextButton(onClick = onFinish, enabled = state.canFinish, contentPadding = padding, modifier = modifier) {
            Text(text, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** A barra de progresso por exercício (14.4: decorativa): feito na cor primária, o atual mais claro. */
@Composable
private fun ProgressSegments(state: WorkoutSessionViewModel.UiState, position: Int) {
    val colors = MaterialTheme.colorScheme
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.l, end = Spacing.l, top = Spacing.xs, bottom = Spacing.xs)
            .testTag("workout_progress")
            .clearAndSetSemantics {},
    ) {
        state.exercises.forEachIndexed { i, exercise ->
            val color = when {
                exercise.isComplete -> colors.primary
                i == position -> lerp(colors.primary, colors.surface, 0.55f)
                else -> colors.outlineVariant
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color),
            )
        }
    }
}

/**
 * Uma página: nome, meta e, em retrato, o cartão "Como fazer" e a tabela de séries um embaixo do outro; em
 * paisagem, lado a lado (14.4). A página rola na vertical; mostrada, ela traz a série da vez para a vista
 * (aceite da 14.4: a série da vez e o "Feito" à vista durante o descanso).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExercisePage(
    exercise: WorkoutSessionViewModel.ExerciseState,
    position: Int,
    total: Int,
    landscape: Boolean,
    landscapeFigureHeight: Dp,
    isShown: Boolean,
    focusHeaderOnShow: Boolean,
    step: Int,
    onStepChange: (Int) -> Unit,
    onOpenGuide: () -> Unit,
    onRepsStep: (Int, Int) -> Unit,
    onLoadStep: (Int, Int) -> Unit,
    onLoadEdit: (Int, String) -> Unit,
    onToggle: (Int) -> Unit,
) {
    val item = exercise.item
    val currentRow = remember { BringIntoViewRequester() }
    LaunchedEffect(isShown, exercise.next) {
        if (isShown && exercise.next != null) {
            // A série da vez acabou de mudar de linha: espera o quadro em que ela já está medida e posta.
            withFrameNanos {}
            withFrameNanos {}
            currentRow.bringIntoView()
        }
    }
    // T3 (14.16): com entrada do catálogo, o cartão com desenho; o passo ([step]) é estado só de tela, guardado
    // acima do pager por exercício (D1, 14.26), e começa no 1. Sem entrada, o cartão da T2.
    val entry = exercise.guide
    val guideTexts = remember(entry) { entry?.let { GuideTexts.of(it.key) } }
    val card = @Composable { modifier: Modifier ->
        if (entry != null && guideTexts != null) {
            GuideStepCard(
                entry = entry,
                texts = guideTexts,
                step = step,
                onNextStep = { onStepChange((step + 1) % entry.steps.size) },
                onOpenGuide = onOpenGuide,
                // A altura sai do quadro do exercício (14.28); em paisagem, também limitada pela janela (14.16).
                heightCap = if (landscape) landscapeFigureHeight else Dp.Infinity,
                modifier = modifier,
            )
        } else {
            HowToCard(item.guide, onOpenGuide, modifier)
        }
    }
    val table = @Composable { modifier: Modifier ->
        WorkoutSetTable(
            exerciseName = item.name,
            totalSets = item.sets,
            rows = exercise.rows.map {
                SetRowState(
                    number = it.number,
                    reps = it.values.reps,
                    load = it.values.load,
                    status = when {
                        it.done -> SetStatus.DONE
                        it.current -> SetStatus.CURRENT
                        else -> SetStatus.PENDING
                    },
                    canToggle = it.canToggle,
                )
            },
            onRepsStep = onRepsStep,
            onLoadStep = onLoadStep,
            onLoadEdit = onLoadEdit,
            onToggle = onToggle,
            testTagPrefix = "workout_set_${item.id}",
            currentRowModifier = Modifier.bringIntoViewRequester(currentRow),
            modifier = modifier,
        )
    }
    // R7 (14.13) e R7b: o cabeçalho da página se lê "Exercício n de N, nome"; mostrada a página depois de uma
    // troca, com o leitor de tela ligado, o foco vai para ele (nos dois sentidos).
    val pageDescription = stringResource(R.string.workout_page_announcement, position + 1, total, item.name)
    val header = remember { FocusRequester() }
    val context = LocalContext.current
    LaunchedEffect(isShown, focusHeaderOnShow) {
        val screenReader = context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
        if (isShown && focusHeaderOnShow && screenReader) {
            withFrameNanos {}
            header.requestFocus()
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .semantics { isTraversalGroup = true }
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.l, vertical = Spacing.m)
            .testTag("workout_page_${item.id}"),
    ) {
        Text(
            text = item.name,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .semantics {
                    heading()
                    contentDescription = pageDescription
                }
                .focusRequester(header)
                .focusable()
                .testTag("workout_block_${item.id}"),
        )
        Text(
            text = pluralStringResource(R.plurals.workout_page_goal, item.sets, item.sets, item.reps),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.xs),
        )
        if (landscape) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.l), modifier = Modifier.padding(top = Spacing.m)) {
                card(Modifier.weight(1f))
                table(Modifier.weight(1.4f))
            }
        } else {
            card(Modifier.padding(top = Spacing.m))
            table(Modifier.padding(top = Spacing.m))
        }
    }
}

/**
 * O cartão do guia (14.2 e 14.13, R5/V4). Na T2, sem o desenho (entra na T3, com os pontos de passo): o começo
 * do "Como fazer" do exercício, sem título repetido, e o botão "Como fazer" com o ícone de informação, que abre
 * o guia completo; sem guia, o convite para escrever um.
 */
@Composable
private fun HowToCard(guide: String, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surfaceContainerLowest,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("workout_how_to_card"),
    ) {
        Column(modifier = Modifier.padding(Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Text(
                text = guide.ifBlank { stringResource(R.string.workout_how_to_empty) },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = HOW_TO_PREVIEW_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            OutlinedButton(
                onClick = onOpen,
                modifier = Modifier
                    .align(Alignment.End)
                    .heightIn(min = 48.dp)
                    .testTag("workout_how_to_open"),
            ) {
                Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.workout_how_to), modifier = Modifier.padding(start = Spacing.s))
            }
        }
    }
}

/**
 * Embaixo, preso, fora do pager (14.2): o aviso "X concluído", o anúncio do descanso para o leitor, o
 * descanso e "Anterior" e "Próximo". [oneBand] (janela baixa): descanso e navegação numa faixa só.
 * [restAsStrip] (janela baixa ou tela estreita com fonte grande): o descanso encolhe para uma faixa (14.4).
 */
@Composable
private fun SessionBottomBar(
    state: WorkoutSessionViewModel.UiState,
    viewModel: WorkoutSessionViewModel,
    pagerState: PagerState,
    completed: String?,
    oneBand: Boolean,
    onAnnouncement: (String) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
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
        restStartedAt = state.restStartedAt,
    )
    val latestOnAnnouncement by rememberUpdatedState(onAnnouncement)
    LaunchedEffect(announcement) { latestOnAnnouncement(announcement) }
    val remaining = restEndsAt?.let { RestTimer.remainingMillis(it, now) } ?: 0L
    val total = maxOf((state.restExerciseSeconds ?: 0) * 1000L, remaining)
    val fraction = if (total > 0) remaining.toFloat() / total else 0f

    // V5 (14.13): a faixa de baixo tem o fundo da página.
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.testTag("workout_bottom_bar")) {
        Column(
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(bottomBarInsets)
                .padding(horizontal = Spacing.l, vertical = Spacing.s),
        ) {
            if (completed != null) CompletedPill(completed, Modifier.align(Alignment.CenterHorizontally))
            // Só para o leitor de tela (14.13, R1e/V3): sempre presente (vazio sem aviso), anunciado quando o texto
            // muda, mas fora da vista: uma área de 1dp, recortada, com o texto transparente.
            Box(modifier = Modifier.size(1.dp).clipToBounds()) {
                Text(
                    text = announcement,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Transparent,
                    modifier = Modifier
                        .testTag("workout_rest_announcement")
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            val hasPrevious = pagerState.currentPage > 0
            val hasNext = pagerState.currentPage < state.exercises.size - 1
            val rest = @Composable { modifier: Modifier ->
                if (running && restEndsAt != null) {
                    // Janela baixa: faixa. Senão o cartão, que garante a largura do tempo (R1a).
                    if (oneBand) {
                        RestStrip(state.restExerciseName, remaining, viewModel::extendRest, viewModel::skipRest, modifier)
                    } else {
                        RestCard(state.restExerciseName, remaining, fraction, viewModel::extendRest, viewModel::skipRest, modifier)
                    }
                }
            }
            if (oneBand) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f)) { rest(Modifier.fillMaxWidth()) }
                    PreviousButton(hasPrevious, iconOnly = false, onPrevious, Modifier)
                    NextButton(hasNext, iconOnly = false, onNext, Modifier)
                }
            } else {
                rest(Modifier.fillMaxWidth())
                NavigationRow(hasPrevious, hasNext, onPrevious, onNext)
            }
        }
    }
}

/** "X concluído" (P82): pílula escura sobre o descanso, lida pelo leitor quando aparece. */
@Composable
private fun CompletedPill(name: String, modifier: Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("workout_completed"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
        ) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.inversePrimary)
            Text(stringResource(R.string.workout_exercise_completed, name), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * "Anterior" e "Próximo" lado a lado. Se algum rótulo não cabe inteiro numa linha na sua metade (320dp com
 * fonte 2.0), os dois viram só a seta, com 48dp e o nome para o leitor de tela (14.13, R1b).
 */
@Composable
private fun NavigationRow(hasPrevious: Boolean, hasNext: Boolean, onPrevious: () -> Unit, onNext: () -> Unit) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    val labels = listOf(stringResource(R.string.workout_previous), stringResource(R.string.workout_next))
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val half = (maxWidth - Spacing.s) / 2
        // Conteúdo do botão: margens (24 + 24), seta (24) e o espaço entre seta e texto (8).
        val room = half - NAV_CHROME
        val iconOnly = labels.any { with(density) { measurer.measure(it, style).size.width.toDp() } > room }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            PreviousButton(hasPrevious, iconOnly, onPrevious, Modifier.weight(1f))
            NextButton(hasNext, iconOnly, onNext, Modifier.weight(1f))
        }
    }
}

@Composable
private fun PreviousButton(enabled: Boolean, iconOnly: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val label = stringResource(R.string.workout_previous)
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(24.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics { if (iconOnly) contentDescription = label }
            .testTag("workout_previous"),
    ) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null)
        if (!iconOnly) Text(label, maxLines = 1)
    }
}

@Composable
private fun NextButton(enabled: Boolean, iconOnly: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val label = stringResource(R.string.workout_next)
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(24.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics { if (iconOnly) contentDescription = label }
            .testTag("workout_next"),
    ) {
        if (!iconOnly) Text(label, maxLines = 1)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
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
private fun rememberRestAnnouncement(restKey: String?, running: Boolean, restEndsAt: Long?, restStartedAt: Long?): String {
    var text by rememberSaveable { mutableStateOf("") }
    // O descanso cujo início já foi anunciado e cujo fim ainda não. Sai quando ele acaba (fim anunciado)
    // ou é cancelado (sem descanso gravado): marcar, desmarcar e marcar de novo a mesma série dá a mesma
    // chave e tem de anunciar de novo (A1 da revisão da W3).
    var announcedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val resources = LocalResources.current
    val clock = LocalAppClock.current
    val endsAt by rememberUpdatedState(restEndsAt)
    val startedAt by rememberUpdatedState(restStartedAt)
    val ended = stringResource(R.string.workout_rest_ended)
    LaunchedEffect(restKey, running) {
        when {
            restKey == null -> {
                announcedKey = null
                text = ""
            }
            running && restKey != announcedKey -> {
                // BUG1 da matriz da Coruja (5.2.4): o que falta é lido do relógio AGORA, pelo fim gravado.
                val end = endsAt
                val now = clock.nowMillis()
                if (end == null || !RestTimer.isRunning(end, now)) return@LaunchedEffect
                announcedKey = restKey
                // R4 (14.13): a duração pelos dados - o fim gravado menos a hora da série que abriu o descanso. Sem
                // ela (não devia faltar), o que falta no relógio lido agora.
                val start = startedAt
                val millis = if (start != null && start <= end) end - start else RestTimer.remainingMillis(end, now)
                val seconds = (millis + 999) / 1000
                text = resources.getString(R.string.workout_rest_started, resources.restDurationLabel(seconds))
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
 * O tempo do descanso no topo do guia completo (14.16): o guia cobre a tela, então, enquanto um descanso
 * corre, ele mostra o que falta (só o tempo, sem botões), com a mesma leitura do relógio da tela. Parado, nada.
 */
@Composable
private fun GuideRestClock(state: WorkoutSessionViewModel.UiState) {
    val clock = LocalAppClock.current
    val restEndsAt = state.session?.restEndsAt
    val now by produceState(clock.nowMillis(), restEndsAt) {
        value = clock.nowMillis()
        while (restEndsAt != null && value < restEndsAt) {
            delay(TICK_MS)
            value = clock.nowMillis()
        }
    }
    if (restEndsAt == null || !RestTimer.isRunning(restEndsAt, now)) return
    val remainingMillis = RestTimer.remainingMillis(restEndsAt, now)
    val remaining = stringResource(R.string.workout_rest_remaining, restDurationLabel((remainingMillis + 999) / 1000))
    val description = state.restExerciseName?.let { "${stringResource(R.string.workout_rest_title, it)}, $remaining" } ?: remaining
    Surface(
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.padding(end = Spacing.s),
    ) {
        Text(
            text = clockLabel(remainingMillis),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier
                .padding(horizontal = Spacing.m, vertical = Spacing.xs)
                .testTag("exercise_guide_rest")
                .semantics { contentDescription = description },
        )
    }
}

/**
 * O cartão do descanso (14.2, protótipo): "Descanso · exercício", o tempo grande, "+30 s" e "Pular" (48dp) e a
 * barra do tempo. Cores do tema invertidas (escuro no tema claro, claro no escuro). Os botões ficam ao lado
 * do texto só se sobra para o texto a largura do relógio e a do botão mais largo; senão descem (BUG2 da W5).
 */
@Composable
private fun RestCard(
    exerciseName: String?,
    remainingMillis: Long,
    fraction: Float,
    onExtend: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier,
) {
    val remaining = stringResource(R.string.workout_rest_remaining, restDurationLabel((remainingMillis + 999) / 1000))
    val remainingDescription = exerciseName?.let { "${stringResource(R.string.workout_rest_title, it)}, $remaining" } ?: remaining
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.inverseSurface,
        contentColor = colors.inverseOnSurface,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.testTag("workout_rest"),
    ) {
        Column(modifier = Modifier.padding(start = Spacing.l, end = Spacing.m, top = Spacing.m, bottom = Spacing.m)) {
            val gap = Spacing.s
            Layout(
                contents = listOf(
                    {
                        Text(
                            text = stringResource(R.string.workout_rest_label).uppercase(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.inversePrimary,
                            maxLines = 1,
                            modifier = Modifier.testTag("workout_rest_title"),
                        )
                    },
                    {
                        Text(
                            text = clockLabel(remainingMillis),
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            // A descrição substitui o texto na leitura (nome e o que falta); o texto segue medível.
                            modifier = Modifier
                                .testTag("workout_rest_clock")
                                .semantics { contentDescription = remainingDescription },
                        )
                    },
                    { ExtendRestButton(onExtend) },
                    { SkipRestButton(onSkip) },
                ),
                modifier = Modifier.testTag("workout_rest_body"),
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
                val buttonsInRow = buttonsWidth <= width
                val textConstraints = Constraints(maxWidth = if (sideBySide) textWidth else width)
                val name = nameMeasurables.first().measure(textConstraints)
                val clock = clockMeasurables.first().measure(textConstraints)
                val textHeight = name.height + clock.height
                val belowHeight = if (buttonsInRow) buttonsHeight else extend.height + gapPx + skip.height
                val height = if (sideBySide) maxOf(textHeight, buttonsHeight) else textHeight + gapPx + belowHeight
                layout(width, height) {
                    val textTop = if (sideBySide) (height - textHeight) / 2 else 0
                    name.placeRelative(0, textTop)
                    clock.placeRelative(0, textTop + name.height)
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
            RestBar(fraction, colors.inversePrimary, Modifier.padding(top = Spacing.s))
        }
    }
}

/**
 * O descanso em faixa (14.4: janela baixa ou tela estreita com fonte grande): o tempo em letra menor, sem a
 * linha do nome (que segue na leitura do tempo pelo leitor de tela), "+30 s" e "Pular" na mesma linha.
 */
@Composable
private fun RestStrip(
    exerciseName: String?,
    remainingMillis: Long,
    onExtend: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier,
) {
    val remaining = stringResource(R.string.workout_rest_remaining, restDurationLabel((remainingMillis + 999) / 1000))
    val clockDescription = exerciseName?.let { "${stringResource(R.string.workout_rest_title, it)}, $remaining" } ?: remaining
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.inverseSurface,
        contentColor = colors.inverseOnSurface,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.testTag("workout_rest"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            modifier = Modifier.padding(horizontal = Spacing.m, vertical = Spacing.xs),
        ) {
            Text(
                text = clockLabel(remainingMillis),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier
                    .weight(1f)
                    .testTag("workout_rest_clock")
                    .clearAndSetSemantics { contentDescription = clockDescription },
            )
            ExtendRestButton(onExtend)
            SkipRestButton(onSkip)
        }
    }
}

/** A barra do tempo do descanso (decorativa: o tempo é lido no relógio). */
@Composable
private fun RestBar(fraction: Float, content: Color, modifier: Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(content.copy(alpha = 0.25f))
            .clearAndSetSemantics {},
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .background(content),
        )
    }
}

/** "+30 s", 48dp; o contorno na cor de conteúdo do cartão (lê nos dois temas, 5.2.4). */
@Composable
private fun ExtendRestButton(onExtend: () -> Unit) {
    val description = stringResource(R.string.workout_rest_extend_description)
    val content = LocalContentColor.current
    OutlinedButton(
        onClick = onExtend,
        border = BorderStroke(1.dp, content),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = content),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .semantics { contentDescription = description },
    ) { Text(stringResource(R.string.workout_rest_extend), maxLines = 1) }
}

/** "Pular", 48dp, claro sobre o cartão escuro (a cor de conteúdo do cartão como fundo). */
@Composable
private fun SkipRestButton(onSkip: () -> Unit) {
    val description = stringResource(R.string.workout_rest_skip_description)
    val content = LocalContentColor.current
    FilledTonalButton(
        onClick = onSkip,
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = content, contentColor = MaterialTheme.colorScheme.inverseSurface),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .semantics { contentDescription = description },
    ) { Text(stringResource(R.string.workout_rest_skip), maxLines = 1) }
}

/** Guarda o passo de cada exercício (id → passo) como lista plana, que o estado salvo da tela aceita (D1). */
private val GuideStepsSaver = Saver<Map<Long, Int>, ArrayList<Long>>(
    save = { steps -> ArrayList(steps.flatMap { (id, step) -> listOf(id, step.toLong()) }) },
    restore = { flat -> flat.chunked(2).associate { (id, step) -> id to step.toInt() } },
)

/** Releitura do relógio enquanto o descanso corre. */
private const val TICK_MS = 250L

/** Quanto o aviso "X concluído" fica na tela. */
private const val COMPLETED_MS = 2_600L

/** Em paisagem, a figura do cartão fica limitada a esta fração da altura da janela (14.16). */
private const val LANDSCAPE_FIGURE_FRACTION = 0.4f

/** Linhas do "Como fazer" no cartão (o guia inteiro abre no botão). */
private const val HOW_TO_PREVIEW_LINES = 3

/** Margem lateral do conteúdo de "Concluir". */
private val FINISH_PADDING = 12.dp

/** O que um botão de navegação ocupa além do rótulo: margens (24 + 24), seta (24) e o espaço (8). */
private val NAV_CHROME = 80.dp
