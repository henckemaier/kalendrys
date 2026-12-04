package com.kalendrys.app.ui.workout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.foundation.focusable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kalendrys.app.R
import com.kalendrys.app.domain.AppLocale
import com.kalendrys.app.domain.SetValues
import com.kalendrys.app.domain.WeightText
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** O estado de uma série na tabela (ADR-0005 14.2). */
enum class SetStatus { DONE, CURRENT, PENDING }

/**
 * Uma linha: número, repetições e peso MOSTRADOS (feita = o gravado; por fazer = o de partida ou o já
 * ajustado), estado, e se o Feito é tocável (a da vez marca; a última feita desmarca).
 */
data class SetRowState(val number: Int, val reps: Int, val load: String?, val status: SetStatus, val canToggle: Boolean)

/**
 * A tabela de séries do modo treino por páginas (v1.13.0, ADR-0005 14.2, 14.4, 14.5, 14.12 e 14.13). Sem
 * estado de negócio: mostra [rows] e devolve os toques; quem chama decide o que gravar. O único estado
 * interno é o do diálogo de editar o peso (aberto e o texto digitado), que o componente abre e fecha.
 *
 * - Cada linha: número; menos/mais das repetições (1 a [SetValues.MAX_REPS]); o peso com menos/mais quando o
 *   texto é numérico ([WeightText]) e cabe no limite, senão o texto (ou "Sem peso") e o botão Editar; o Feito.
 *   O número do peso não é tocável (14.13).
 * - Menos e mais: um toque = um passo; segurar repete o passo (depois de [REPEAT_START_MS], a cada
 *   [REPEAT_EVERY_MS]). No limite o botão fica desligado de verdade: não responde, aparece apagado e o leitor
 *   o diz desligado.
 * - Linha da vez em destaque (borda primária); feita com fundo de container; por fazer com o Feito desligado.
 * - Layout, decidido pela tabela inteira medindo o texto de verdade (14.4, 14.12 e 14.13):
 *   1. tudo numa linha com a unidade do peso AO LADO do número ("20 kg"), se cabe (a partir de ~380dp);
 *   2. senão, numa linha com a unidade EMBAIXO do número, em letra menor (360dp com fonte 1.0);
 *   3. senão, numa linha com a unidade embaixo e o NÚMERO avançando até [NUMBER_ADVANCE] sobre a parte vazia da
 *      área de toque de cada vizinho (o menos e o mais do peso), sem encostar no ícone deles: o peso com decimal
 *      ("22,5 kg") em 360dp (14.35). As áreas de toque não mudam nem se sobrepõem; o número continua sem ação;
 *   4. senão, repetições e peso em duas linhas (repetições em cima), com o Feito ao lado, SEM o cabeçalho de
 *      colunas: cada valor leva a sua legenda embaixo ("repetições"; a unidade, ou "peso").
 *   As três formas que já existiam (1, 2 e 4) têm as mesmas medidas de antes.
 * - Leitor de tela: cada linha é um grupo; menos/mais dizem o que fazem ("Diminuir repetições da série 3");
 *   os valores dizem o que são e de qual série ("Repetições da série 2: 10", "Peso da série 2: 22 kg"); o valor
 *   atual é o estado dos botões menos/mais ("11 repetições", "22 kg"), lido depois de cada toque. Sem região
 *   viva (anunciava a página nova ao trocar de página). O Feito é caixa de seleção com a descrição da série e
 *   o estado "feita"/"não feita". Cabeçalho, número da série e legendas são só visuais.
 * - Tags: Feito `${testTagPrefix}_N`; linha `_N_row`; repetições `_N_reps`, `_N_reps_minus`, `_N_reps_plus`;
 *   peso `_N_load`, `_N_load_minus`, `_N_load_plus`, `_N_load_edit` (e `_N_load_number`/`_N_load_unit`); no
 *   diálogo `_N_load_field` e `_N_load_save`.
 * - [currentRowModifier] vai só na linha da vez (CURRENT), além dos modificadores dela (a tela passa o pedido
 *   de rolar até a série da vez).
 * - "Editar pesos" (ADR-0005 14.34): um botão logo abaixo das séries, alinhado ao fim, com o lápis e 48dp, em
 *   toda página e nas três formas da tabela (fica fora da linha, que não tem lugar para mais um alvo). Abre um
 *   diálogo com UM campo por série ("Série N"), cada um com o peso que a linha mostra (o gravado, se feita; o
 *   ajuste da tela, se por fazer); texto livre, uma linha; em branco = sem peso. Salvar chama [onLoadEdit] só
 *   para os campos que mudaram (feita: correção do gravado; por fazer: ajuste da tela); a rotina não muda
 *   (P87). O digitado sobrevive a girar. Tags: o botão `${testTagPrefix}_edit_loads`; no diálogo
 *   `_N_loads_field`, `${testTagPrefix}_loads_save` e `${testTagPrefix}_loads_cancel`.
 */
@Composable
fun WorkoutSetTable(
    exerciseName: String,
    totalSets: Int,
    rows: List<SetRowState>,
    onRepsStep: (number: Int, delta: Int) -> Unit,
    onLoadStep: (number: Int, delta: Int) -> Unit,
    onLoadEdit: (number: Int, text: String) -> Unit,
    onToggle: (number: Int) -> Unit,
    testTagPrefix: String,
    currentRowModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var editingAll by rememberSaveable { mutableStateOf(false) }
    val styles = TableStyles.current()
    val headers = listOf(
        R.string.workout_table_set, R.string.workout_table_reps, R.string.workout_table_load, R.string.workout_table_done,
    ).map { stringResource(it).uppercase(AppLocale.LOCALE) }
    val noLoad = stringResource(R.string.workout_table_no_load)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current

    BoxWithConstraints(modifier) {
        val layout = with(density) {
            fun width(text: String, style: TextStyle): Dp =
                if (text.isEmpty()) 0.dp else measurer.measure(text, style, softWrap = false, maxLines = 1).size.width.toDp() + 1.dp
            val shown = rows.map { LoadShown.of(it.load) }
            val number = maxOf(NUMBER_MIN, rows.maxOfOrNull { width(it.number.toString(), styles.number) } ?: 0.dp, width(headers[0], styles.header))
            val reps = maxOf(STEP_TOUCH * 2 + (rows.maxOfOrNull { width(it.reps.toString(), styles.value) } ?: 0.dp), width(headers[1], styles.header))
            val done = maxOf(STEP_TOUCH, width(headers[3], styles.header))
            // [advance]: o número pode passar [NUMBER_ADVANCE] de cada lado, sobre o vazio das áreas de toque vizinhas.
            fun load(unitBeside: Boolean, advance: Boolean = false): Dp = maxOf(
                shown.maxOfOrNull { s ->
                    when {
                        !s.stepper -> width(s.text.ifEmpty { noLoad }, styles.noLoad) + STEP_TOUCH
                        unitBeside -> STEP_TOUCH * 2 + width(s.number, styles.value) + (if (s.unit.isEmpty()) 0.dp else UNIT_GAP + width(s.unit, styles.legend))
                        advance -> STEP_TOUCH * 2 + maxOf(width(s.number, styles.value) - NUMBER_ADVANCE * 2, width(s.unit, styles.legend), 0.dp)
                        else -> STEP_TOUCH * 2 + maxOf(width(s.number, styles.value), width(s.unit, styles.legend))
                    }
                } ?: 0.dp,
                width(headers[2], styles.header),
            )
            fun columnsIfFit(unitBeside: Boolean, advance: Boolean = false): TableLayout? {
                val load = load(unitBeside, advance)
                val needed = ROW_BORDER * 2 + number + reps + load + done
                if (constraints.hasBoundedWidth && needed > maxWidth) return null
                val extra = if (constraints.hasBoundedWidth) (maxWidth - needed) / 2 else 0.dp
                return TableLayout(Columns(number, reps + extra, load + extra, done), unitBeside, numberAdvance = advance)
            }
            columnsIfFit(unitBeside = true) ?: columnsIfFit(unitBeside = false) ?: columnsIfFit(unitBeside = false, advance = true)
                ?: TableLayout(columns = null, unitBeside = false)
        }
        Column(verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
            // Em duas linhas o cabeçalho deixaria de corresponder às colunas: sai, e cada valor leva a sua legenda.
            layout.columns?.let { Header(headers, it, styles.header) }
            rows.forEach { row ->
                SetRow(
                    row = row,
                    exerciseName = exerciseName,
                    totalSets = totalSets,
                    layout = layout,
                    styles = styles,
                    tag = "${testTagPrefix}_${row.number}",
                    modifier = if (row.status == SetStatus.CURRENT) currentRowModifier else Modifier,
                    onRepsStep = { onRepsStep(row.number, it) },
                    onLoadStep = { onLoadStep(row.number, it) },
                    onLoadEditRequest = { editing = row.number },
                    onToggle = { onToggle(row.number) },
                )
            }
            EditLoadsButton(exerciseName, "${testTagPrefix}_edit_loads") { editingAll = true }
        }
    }

    if (editingAll) {
        LoadsEditDialog(
            exerciseName = exerciseName,
            rows = rows,
            tagPrefix = testTagPrefix,
            onSave = { texts ->
                editingAll = false
                // Só o que mudou: salvar sem mexer em nada não grava nada.
                rows.forEach { row ->
                    val text = texts[row.number]?.trim() ?: return@forEach
                    if (text != row.load?.trim().orEmpty()) onLoadEdit(row.number, text)
                }
            },
            onDismiss = { editingAll = false },
        )
    }

    editing?.let { number ->
        LoadEditDialog(
            number = number,
            initial = rows.firstOrNull { it.number == number }?.load.orEmpty(),
            tag = "${testTagPrefix}_$number",
            onSave = { text ->
                editing = null
                onLoadEdit(number, text.trim())
            },
            onDismiss = { editing = null },
        )
    }
}

/** Larguras das colunas quando tudo cabe numa linha. */
private class Columns(val number: Dp, val reps: Dp, val load: Dp, val done: Dp)

/**
 * [columns] `null` = repetições e peso em duas linhas; [unitBeside] = a unidade do peso ao lado do número;
 * [numberAdvance] = o número do peso pode avançar sobre o vazio das áreas de toque do menos e do mais (14.35).
 */
private class TableLayout(val columns: Columns?, val unitBeside: Boolean, val numberAdvance: Boolean = false)

private class TableStyles(val header: TextStyle, val number: TextStyle, val value: TextStyle, val legend: TextStyle, val noLoad: TextStyle) {
    companion object {
        @Composable
        fun current(): TableStyles {
            val typography = MaterialTheme.typography
            return TableStyles(
                header = typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp),
                number = typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                value = typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                legend = typography.labelMedium,
                noLoad = typography.bodyMedium,
            )
        }
    }
}

/** O que a coluna do peso mostra: menos/mais só quando o texto é numérico e um dos passos muda algo. */
private class LoadShown(
    val text: String,
    val stepper: Boolean,
    val canDecrease: Boolean,
    val canIncrease: Boolean,
    val number: String = text,
    val unit: String = "",
) {
    companion object {
        fun of(load: String?): LoadShown {
            val text = load?.trim().orEmpty()
            val (number, unit) = WeightText.split(text)
                ?: return LoadShown(text, stepper = false, canDecrease = false, canIncrease = false)
            val down = WeightText.step(text, -1) != text
            val up = WeightText.step(text, +1) != text
            // Acima de 999 nenhum passo muda: fica com o editar.
            return LoadShown(text, stepper = down || up, canDecrease = down, canIncrease = up, number = number, unit = unit)
        }
    }
}

@Composable
private fun Header(labels: List<String>, columns: Columns, style: TextStyle) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.padding(horizontal = ROW_BORDER).fillMaxWidth()) {
        listOf(columns.number, columns.reps, columns.load, columns.done).forEachIndexed { i, width ->
            Text(
                labels[i],
                style = style,
                color = color,
                textAlign = TextAlign.Center,
                // Só visual: cada valor já diz ao leitor o que é.
                modifier = Modifier.semantics { hideFromAccessibility() }.width(width),
            )
        }
    }
}

@Composable
private fun SetRow(
    row: SetRowState,
    exerciseName: String,
    totalSets: Int,
    layout: TableLayout,
    styles: TableStyles,
    tag: String,
    modifier: Modifier,
    onRepsStep: (Int) -> Unit,
    onLoadStep: (Int) -> Unit,
    onLoadEditRequest: () -> Unit,
    onToggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val (background, border) = when (row.status) {
        SetStatus.CURRENT -> colors.surface to colors.primary
        SetStatus.DONE -> colors.surfaceContainer to Color.Transparent
        SetStatus.PENDING -> colors.surface to colors.outlineVariant
    }
    val columns = layout.columns
    Surface(
        shape = RoundedCornerShape(ROW_RADIUS),
        color = background,
        contentColor = if (row.status == SetStatus.DONE) colors.onSurfaceVariant else colors.onSurface,
        border = BorderStroke(ROW_BORDER, border),
        modifier = modifier.fillMaxWidth().heightIn(min = ROW_MIN_HEIGHT).testTag("${tag}_row"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = row.number.toString(),
                style = styles.number,
                textAlign = TextAlign.Center,
                // O número vai na descrição do Feito.
                modifier = Modifier.semantics { hideFromAccessibility() }
                    .then(columns?.let { Modifier.width(it.number) } ?: Modifier.widthIn(min = NUMBER_MIN)),
            )
            if (columns != null) {
                RepsCell(row, styles, tag, legend = false, onRepsStep, Modifier.width(columns.reps))
                LoadCell(
                    row, styles, tag, unitBeside = layout.unitBeside, legend = false, onLoadStep, onLoadEditRequest, Modifier.width(columns.load),
                    advance = layout.numberAdvance,
                )
            } else {
                // Respiro em cima e embaixo: a legenda de baixo não encosta na borda da linha.
                Column(Modifier.weight(1f).padding(vertical = STACKED_PADDING)) {
                    RepsCell(row, styles, tag, legend = true, onRepsStep, Modifier.fillMaxWidth())
                    LoadCell(row, styles, tag, unitBeside = false, legend = true, onLoadStep, onLoadEditRequest, Modifier.fillMaxWidth())
                }
            }
            DoneButton(row, exerciseName, totalSets, tag, onToggle, Modifier.width(columns?.done ?: STEP_TOUCH))
        }
    }
}

/** A legenda embaixo de um valor, em duas linhas (14.13): só visual, centrada na largura toda da célula. */
@Composable
private fun Legend(text: String, style: TextStyle, tag: String? = null) {
    Text(
        text = text,
        style = style,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().semantics { hideFromAccessibility() }.then(tag?.let { Modifier.testTag(it) } ?: Modifier),
    )
}

@Composable
private fun RepsCell(row: SetRowState, styles: TableStyles, tag: String, legend: Boolean, onStep: (Int) -> Unit, modifier: Modifier) {
    val description = stringResource(R.string.workout_table_reps_spoken, row.number, row.reps)
    val value = pluralStringResource(R.plurals.workout_table_reps_state, row.reps, row.reps)
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepButton(
                icon = Icons.Filled.Remove,
                label = stringResource(R.string.workout_table_reps_decrease, row.number),
                value = value,
                enabled = row.reps > 1,
                tag = "${tag}_reps_minus",
                onStep = { onStep(-1) },
            )
            Text(
                text = row.reps.toString(),
                style = styles.value,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .semantics {
                        contentDescription = description
                    }
                    .testTag("${tag}_reps"),
            )
            StepButton(
                icon = Icons.Filled.Add,
                label = stringResource(R.string.workout_table_reps_increase, row.number),
                value = value,
                enabled = row.reps < SetValues.MAX_REPS,
                tag = "${tag}_reps_plus",
                onStep = { onStep(+1) },
            )
        }
        if (legend) Legend(pluralStringResource(R.plurals.workout_table_reps_legend, row.reps), styles.legend)
    }
}

@Composable
private fun LoadCell(
    row: SetRowState,
    styles: TableStyles,
    tag: String,
    unitBeside: Boolean,
    legend: Boolean,
    onStep: (Int) -> Unit,
    onEditRequest: () -> Unit,
    modifier: Modifier,
    advance: Boolean = false,
) {
    val shown = LoadShown.of(row.load)
    val spokenValue = shown.text.ifEmpty { stringResource(R.string.workout_table_no_load_spoken) }
    val description = stringResource(R.string.workout_table_load_spoken, row.number, spokenValue)
    val loadLegend = stringResource(R.string.workout_table_load_legend)
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (shown.stepper) {
                StepButton(
                    icon = Icons.Filled.Remove,
                    label = stringResource(R.string.workout_table_load_decrease, row.number),
                    value = shown.text,
                    enabled = shown.canDecrease,
                    tag = "${tag}_load_minus",
                    onStep = { onStep(-1) },
                )
                // Não é tocável (14.13: o toque na borda diminuía o peso). Lido inteiro, com a série.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .semantics {
                            contentDescription = description
                            }
                        .testTag("${tag}_load"),
                ) {
                    val number = @Composable {
                        // Na forma 3 (14.35) o número se mede inteiro, numa linha, e passa centrado da célula, sobre o vazio
                        // das áreas de toque do menos e do mais (a coluna já reservou o resto); não tem ação, então não
                        // tira toque de ninguém.
                        val overflow = if (advance) Modifier.wrapContentWidth(unbounded = true) else Modifier
                        Text(
                            shown.number,
                            style = styles.value,
                            textAlign = TextAlign.Center,
                            maxLines = if (advance) 1 else Int.MAX_VALUE,
                            softWrap = !advance,
                            modifier = overflow.testTag("${tag}_load_number"),
                        )
                    }
                    val unit = @Composable {
                        Text(shown.unit, style = styles.legend, textAlign = TextAlign.Center, modifier = Modifier.testTag("${tag}_load_unit"))
                    }
                    val hidden = Modifier.semantics { hideFromAccessibility() }
                    when {
                        // Em duas linhas a unidade vai na legenda, embaixo da célula.
                        legend -> Box(hidden) { number() }
                        unitBeside && shown.unit.isNotEmpty() -> Row(hidden, verticalAlignment = Alignment.Bottom) {
                            number()
                            Box(Modifier.padding(start = UNIT_GAP, bottom = 2.dp)) { unit() }
                        }
                        else -> Column(hidden, horizontalAlignment = Alignment.CenterHorizontally) {
                            number()
                            if (shown.unit.isNotEmpty()) unit()
                        }
                    }
                }
                StepButton(
                    icon = Icons.Filled.Add,
                    label = stringResource(R.string.workout_table_load_increase, row.number),
                    value = shown.text,
                    enabled = shown.canIncrease,
                    tag = "${tag}_load_plus",
                    onStep = { onStep(+1) },
                )
            } else {
                Text(
                    text = shown.text.ifEmpty { stringResource(R.string.workout_table_no_load) },
                    style = styles.noLoad,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .semantics {
                            contentDescription = description
                            }
                        .testTag("${tag}_load"),
                )
                EditButton(label = stringResource(R.string.workout_table_load_edit, row.number), tag = "${tag}_load_edit", onClick = onEditRequest)
            }
        }
        if (legend) {
            val text = if (shown.stepper && shown.unit.isNotEmpty()) shown.unit else loadLegend
            Legend(text, styles.legend, tag = if (shown.stepper && shown.unit.isNotEmpty()) "${tag}_load_unit" else null)
        }
    }
}

/**
 * Menos ou mais: desenhado com 40x44dp, toque de 48dp. Um toque = um passo (ao soltar, para não dar passo
 * ao rolar a página); segurar repete o passo depois de [REPEAT_START_MS], a cada [REPEAT_EVERY_MS], até
 * soltar ou o botão desligar no limite. Desligado não responde, aparece apagado e o leitor diz desligado. Para
 * o leitor, o toque duplo dá um passo.
 */
@Composable
private fun StepButton(icon: ImageVector, label: String, value: String, enabled: Boolean, tag: String, onStep: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val step by rememberUpdatedState(onStep)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(STEP_TOUCH)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                coroutineScope {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val press = PressInteraction.Press(down.position)
                        interaction.tryEmit(press)
                        var repeated = false
                        val repeat = launch {
                            delay(REPEAT_START_MS)
                            while (isActive) {
                                repeated = true
                                step()
                                delay(REPEAT_EVERY_MS)
                            }
                        }
                        val up = waitForUpOrCancellation()
                        repeat.cancel()
                        if (up != null) {
                            up.consume()
                            interaction.tryEmit(PressInteraction.Release(press))
                            if (!repeated) step()
                        } else {
                            interaction.tryEmit(PressInteraction.Cancel(press))
                        }
                    }
                }
            }
            // Teclado (14.13, pedido do Esquadro no reteste): o botão recebe foco de teclado (Tab) e Enter ou
            // Espaço dá UM passo, ao soltar a tecla. O foco aparece pelo ripple do ícone (mesma fonte de
            // interação). Desligado no limite, não recebe foco nem responde. O toque e o segurar não mudam.
            .onKeyEvent { event ->
                val activates = event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar
                if (enabled && activates && event.type == KeyEventType.KeyUp) {
                    step()
                    true
                } else {
                    false
                }
            }
            .focusable(enabled = enabled, interactionSource = interaction)
            .semantics {
                contentDescription = label
                // O valor atual como estado do botão: o leitor o lê quando muda no botão focado (depois de cada
                // toque), sem região viva, que anunciava os valores da página nova ao trocar de página.
                stateDescription = value
                role = Role.Button
                if (enabled) {
                    onClick {
                        step()
                        true
                    }
                } else {
                    disabled()
                }
            }
            .testTag(tag),
    ) {
        StepIcon(icon, enabled, interaction)
    }
}

/** Editar o peso não numérico: um toque abre o diálogo. */
@Composable
private fun EditButton(label: String, tag: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(STEP_TOUCH)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(tag),
    ) {
        StepIcon(Icons.Outlined.Edit, enabled = true, interaction)
    }
}

@Composable
private fun StepIcon(icon: ImageVector, enabled: Boolean, interaction: MutableInteractionSource) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = 40.dp, height = 44.dp)
            .clip(RoundedCornerShape(STEP_RADIUS))
            .indication(interaction, ripple()),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp).alpha(if (enabled) 1f else DISABLED_ALPHA),
            tint = LocalContentColor.current,
        )
    }
}

/**
 * O Feito: círculo desenhado com 44dp, toque de 48dp, papel de caixa de seleção. Feita = primária cheia com
 * o visto; da vez = borda primária; por fazer = borda apagada e desligado.
 */
@Composable
private fun DoneButton(row: SetRowState, exerciseName: String, totalSets: Int, tag: String, onToggle: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val done = row.status == SetStatus.DONE
    val enabled = row.canToggle && row.status != SetStatus.PENDING
    val load = row.load?.trim().orEmpty()
    val description = if (load.isEmpty()) {
        pluralStringResource(R.plurals.workout_set_description, row.reps, exerciseName, row.number, totalSets, row.reps)
    } else {
        pluralStringResource(R.plurals.workout_set_description_load, row.reps, exerciseName, row.number, totalSets, row.reps, load)
    }
    val state = stringResource(if (done) R.string.workout_set_done else R.string.workout_set_not_done)
    val interaction = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = STEP_TOUCH)
            .toggleable(
                value = done,
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onToggle() },
            )
            .semantics {
                contentDescription = description
                stateDescription = state
            }
            .testTag(tag),
    ) {
        val circle = Modifier
            .size(DONE_SIZE)
            .clip(CircleShape)
            .indication(interaction, ripple())
        when (row.status) {
            SetStatus.DONE -> Box(circle.background(colors.primary), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(22.dp))
            }
            SetStatus.CURRENT -> Box(circle.background(colors.surface).border(ROW_BORDER, colors.primary, CircleShape))
            SetStatus.PENDING -> Box(circle.background(colors.surface).border(ROW_BORDER, colors.outlineVariant, CircleShape))
        }
    }
}

/** "Editar pesos", abaixo das séries, alinhado ao fim: lápis, texto e 48dp; o leitor diz de qual exercício. */
@Composable
private fun EditLoadsButton(exerciseName: String, tag: String, onClick: () -> Unit) {
    val description = stringResource(R.string.workout_table_edit_loads_description, exerciseName)
    Box(contentAlignment = Alignment.CenterEnd, modifier = Modifier.fillMaxWidth()) {
        TextButton(
            onClick = onClick,
            modifier = Modifier
                .heightIn(min = STEP_TOUCH)
                .semantics { contentDescription = description }
                .testTag(tag),
        ) {
            Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.workout_table_edit_loads), modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/**
 * O diálogo de "Editar pesos" (14.34): um campo por série, com o peso que a linha mostra, rolando quando não
 * cabe. [onSave] recebe o texto de cada série (número → texto); quem chama aplica só o que mudou.
 */
@Composable
private fun LoadsEditDialog(
    exerciseName: String,
    rows: List<SetRowState>,
    tagPrefix: String,
    onSave: (Map<Int, String>) -> Unit,
    onDismiss: () -> Unit,
) {
    // O digitado sobrevive a girar: uma lista de textos na ordem das séries.
    var texts by rememberSaveable(stateSaver = TextsSaver) { mutableStateOf(rows.map { it.load?.trim().orEmpty() }) }
    val title = stringResource(R.string.workout_table_loads_dialog_title, exerciseName)
    AlertDialog(
        onDismissRequest = onDismiss,
        // L1 (14.37): o leitor anuncia o diálogo pelo título.
        modifier = Modifier.semantics { paneTitle = title },
        title = { Text(title) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                rows.forEachIndexed { i, row ->
                    OutlinedTextField(
                        value = texts.getOrElse(i) { "" },
                        onValueChange = { value -> texts = texts.mapIndexed { j, old -> if (j == i) value else old } },
                        singleLine = true,
                        label = { Text(stringResource(R.string.workout_table_set_number, row.number)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("${tagPrefix}_${row.number}_loads_field"),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(rows.mapIndexed { i, row -> row.number to texts.getOrElse(i) { "" } }.toMap()) },
                modifier = Modifier.testTag("${tagPrefix}_loads_save"),
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("${tagPrefix}_loads_cancel")) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun LoadEditDialog(number: Int, initial: String, tag: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable(number) { mutableStateOf(initial) }
    val title = stringResource(R.string.workout_table_load_dialog_title, number)
    AlertDialog(
        onDismissRequest = onDismiss,
        // L1 (14.37): o leitor anuncia o diálogo pelo título.
        modifier = Modifier.semantics { paneTitle = title },
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text(stringResource(R.string.workout_table_load)) },
                modifier = Modifier.fillMaxWidth().testTag("${tag}_load_field"),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }, modifier = Modifier.testTag("${tag}_load_save")) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** Os textos do "Editar pesos" (uma lista imutável, um por série), guardados para sobreviver a girar. */
private val TextsSaver = listSaver<List<String>, String>(save = { it }, restore = { it.toList() })

/** Segurar o menos ou o mais: começa a repetir depois disto. */
private const val REPEAT_START_MS = 400L

/** E repete a cada isto, enquanto segura. */
private const val REPEAT_EVERY_MS = 100L

private val STEP_TOUCH = 48.dp
private val STEP_RADIUS = 12.dp
private val DONE_SIZE = 44.dp
private val ROW_MIN_HEIGHT = 52.dp
private val NUMBER_MIN = 28.dp
private val ROW_RADIUS = 14.dp
private val ROW_BORDER = 2.dp
private val ROW_GAP = 6.dp
private val UNIT_GAP = 4.dp

/**
 * Forma 3 da tabela (14.35): quanto o número do peso pode avançar sobre a área de toque de cada vizinho. O ícone do
 * menos e do mais tem 18dp no meio dos 48dp de toque: sobram 15dp vazios de cada lado dele, e 8dp de avanço deixam 7dp.
 */
private val NUMBER_ADVANCE = 8.dp
private val STACKED_PADDING = 6.dp
private const val DISABLED_ALPHA = 0.38f
