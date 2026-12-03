package com.kalendrys.app.ui.workout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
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
import com.kalendrys.app.ui.theme.Spacing

/** O estado de uma série na tabela (ADR-0005 14.2). */
enum class SetStatus { DONE, CURRENT, PENDING }

/**
 * Uma linha: número, repetições e peso MOSTRADOS (feita = o gravado; por fazer = o de partida ou o já
 * ajustado), estado, e se o Feito é tocável (a da vez marca; a última feita desmarca).
 */
data class SetRowState(val number: Int, val reps: Int, val load: String?, val status: SetStatus, val canToggle: Boolean)

/**
 * A tabela de séries do modo treino por páginas (v1.13.0, ADR-0005 14.2, 14.4 e 14.5). Sem estado de
 * negócio: mostra [rows] e devolve os toques; quem chama decide o que gravar. O único estado interno é o do
 * diálogo de editar o peso (aberto e o texto digitado), que o componente abre e fecha.
 *
 * - Cada linha: número; menos/mais das repetições (1 a [SetValues.MAX_REPS]); o peso com menos/mais quando o
 *   texto é numérico ([WeightText]) e cabe no limite, com a unidade embaixo do número em letra menor (só
 *   apresentação; lido inteiro), senão o texto (ou "Sem peso") e Editar; o Feito.
 *   Tocar no peso numérico também abre o editar.
 * - Linha da vez em destaque (borda primária); feita com fundo de container; por fazer com o Feito desligado.
 * - Layout (14.4): se número, repetições, peso e Feito não cabem lado a lado na largura, repetições e peso
 *   quebram em duas linhas (repetições em cima), com o Feito ao lado, centralizado na altura. A decisão é da
 *   tabela inteira (todas as linhas e o cabeçalho iguais), medindo o texto de verdade.
 * - Leitor de tela: cada linha é um grupo; menos/mais dizem o que fazem ("Diminuir repetições da série 3");
 *   os valores são regiões vivas (lidos depois de cada toque); o Feito é caixa de seleção com a descrição da
 *   série e o estado "feita"/"não feita". O cabeçalho é só visual.
 * - Tags: Feito `${testTagPrefix}_N`; linha `_N_row`; repetições `_N_reps`, `_N_reps_minus`, `_N_reps_plus`;
 *   peso `_N_load`, `_N_load_minus`, `_N_load_plus`, `_N_load_edit` (e `_N_load_number`/`_N_load_unit`); no
 *   diálogo `_N_load_field` e `_N_load_save`.
 * - [currentRowModifier] vai só na linha da vez (CURRENT), além dos modificadores dela (a tela passa o pedido
 *   de rolar até a série da vez).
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
    val styles = TableStyles.current()
    val headers = listOf(
        R.string.workout_table_set, R.string.workout_table_reps, R.string.workout_table_load, R.string.workout_table_done,
    ).map { stringResource(it).uppercase(AppLocale.LOCALE) }
    val noLoad = stringResource(R.string.workout_table_no_load)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current

    BoxWithConstraints(modifier) {
        val columns = with(density) {
            fun width(text: String, style: TextStyle): Dp =
                measurer.measure(text, style, softWrap = false, maxLines = 1).size.width.toDp() + 1.dp
            val number = maxOf(NUMBER_MIN, rows.maxOfOrNull { width(it.number.toString(), styles.number) } ?: 0.dp, width(headers[0], styles.header))
            val reps = maxOf(STEP_TOUCH * 2 + (rows.maxOfOrNull { width(it.reps.toString(), styles.value) } ?: 0.dp), width(headers[1], styles.header))
            val load = maxOf(
                rows.maxOfOrNull { row ->
                    val shown = LoadShown.of(row.load)
                    if (shown.stepper) {
                        STEP_TOUCH * 2 + maxOf(width(shown.number, styles.value), if (shown.unit.isEmpty()) 0.dp else width(shown.unit, styles.unit))
                    } else width(shown.text.ifEmpty { noLoad }, styles.noLoad) + STEP_TOUCH
                } ?: 0.dp,
                width(headers[2], styles.header),
            )
            val done = maxOf(STEP_TOUCH, width(headers[3], styles.header))
            val needed = (ROW_PADDING + ROW_BORDER) * 2 + number + reps + load + done + COLUMN_GAP * 3
            if (!constraints.hasBoundedWidth || needed <= maxWidth) {
                val extra = if (constraints.hasBoundedWidth) (maxWidth - needed) / 2 else 0.dp
                Columns(number, reps + extra, load + extra, done)
            } else {
                null
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
            Header(headers, columns, styles.header)
            rows.forEach { row ->
                SetRow(
                    row = row,
                    exerciseName = exerciseName,
                    totalSets = totalSets,
                    columns = columns,
                    styles = styles,
                    tag = "${testTagPrefix}_${row.number}",
                    modifier = if (row.status == SetStatus.CURRENT) currentRowModifier else Modifier,
                    onRepsStep = { onRepsStep(row.number, it) },
                    onLoadStep = { onLoadStep(row.number, it) },
                    onLoadEditRequest = { editing = row.number },
                    onToggle = { onToggle(row.number) },
                )
            }
        }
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

/** Larguras das colunas quando tudo cabe numa linha; `null` = repetições e peso em duas linhas. */
private class Columns(val number: Dp, val reps: Dp, val load: Dp, val done: Dp)

private class TableStyles(val header: TextStyle, val number: TextStyle, val value: TextStyle, val unit: TextStyle, val noLoad: TextStyle) {
    companion object {
        @Composable
        fun current(): TableStyles {
            val typography = MaterialTheme.typography
            return TableStyles(
                header = typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp),
                number = typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                value = typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                unit = typography.labelMedium,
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
private fun Header(labels: List<String>, columns: Columns?, style: TextStyle) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val padding = Modifier.padding(horizontal = ROW_PADDING + ROW_BORDER)
    // Só visual: cada linha já diz ao leitor o que é cada valor.
    val hidden = Modifier.semantics { hideFromAccessibility() }
    if (columns != null) {
        Row(padding.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP)) {
            listOf(columns.number, columns.reps, columns.load, columns.done).forEachIndexed { i, width ->
                Text(labels[i], style = style, color = color, textAlign = TextAlign.Center, modifier = hidden.width(width))
            }
        }
    } else {
        // Em duas linhas as colunas do meio não se alinham ao cabeçalho: os rótulos correm e quebram entre si.
        FlowRow(
            padding.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.m),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            labels.forEach { Text(it, style = style, color = color, modifier = hidden) }
        }
    }
}

@Composable
private fun SetRow(
    row: SetRowState,
    exerciseName: String,
    totalSets: Int,
    columns: Columns?,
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
    Surface(
        shape = RoundedCornerShape(ROW_RADIUS),
        color = background,
        contentColor = if (row.status == SetStatus.DONE) colors.onSurfaceVariant else colors.onSurface,
        border = BorderStroke(ROW_BORDER, border),
        modifier = modifier.fillMaxWidth().heightIn(min = ROW_MIN_HEIGHT).testTag("${tag}_row"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP),
            modifier = Modifier.padding(horizontal = ROW_PADDING),
        ) {
            Text(
                text = row.number.toString(),
                style = styles.number,
                textAlign = TextAlign.Center,
                // O número vai na descrição do Feito.
                modifier = Modifier.semantics { hideFromAccessibility() }
                    .then(columns?.let { Modifier.width(it.number) } ?: Modifier.widthIn(min = NUMBER_MIN)),
            )
            val reps = @Composable { m: Modifier -> RepsStepper(row, styles, tag, onRepsStep, m) }
            val load = @Composable { m: Modifier -> LoadCell(row, styles, tag, onLoadStep, onLoadEditRequest, m) }
            if (columns != null) {
                reps(Modifier.width(columns.reps))
                load(Modifier.width(columns.load))
            } else {
                Column(Modifier.weight(1f)) {
                    reps(Modifier.fillMaxWidth())
                    load(Modifier.fillMaxWidth())
                }
            }
            DoneButton(row, exerciseName, totalSets, tag, onToggle, Modifier.width(columns?.done ?: STEP_TOUCH))
        }
    }
}

@Composable
private fun RepsStepper(row: SetRowState, styles: TableStyles, tag: String, onStep: (Int) -> Unit, modifier: Modifier) {
    val description = pluralStringResource(R.plurals.workout_table_reps_value, row.reps, row.reps)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        StepButton(
            icon = Icons.Filled.Remove,
            label = stringResource(R.string.workout_table_reps_decrease, row.number),
            enabled = row.reps > 1,
            tag = "${tag}_reps_minus",
            onClick = { onStep(-1) },
        )
        Text(
            text = row.reps.toString(),
            style = styles.value,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .weight(1f)
                .semantics {
                    contentDescription = description
                    liveRegion = LiveRegionMode.Polite
                }
                .testTag("${tag}_reps"),
        )
        StepButton(
            icon = Icons.Filled.Add,
            label = stringResource(R.string.workout_table_reps_increase, row.number),
            enabled = row.reps < SetValues.MAX_REPS,
            tag = "${tag}_reps_plus",
            onClick = { onStep(+1) },
        )
    }
}

@Composable
private fun LoadCell(
    row: SetRowState,
    styles: TableStyles,
    tag: String,
    onStep: (Int) -> Unit,
    onEditRequest: () -> Unit,
    modifier: Modifier,
) {
    val shown = LoadShown.of(row.load)
    val editLabel = stringResource(R.string.workout_table_load_edit, row.number)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (shown.stepper) {
            StepButton(
                icon = Icons.Filled.Remove,
                label = stringResource(R.string.workout_table_load_decrease, row.number),
                enabled = shown.canDecrease,
                tag = "${tag}_load_minus",
                onClick = { onStep(-1) },
            )
            // Tocar no peso abre o editar; o valor é lido depois de cada toque.
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = STEP_TOUCH)
                    .clip(RoundedCornerShape(STEP_RADIUS))
                    .clickable(onClickLabel = editLabel, role = Role.Button, onClick = onEditRequest)
                    .semantics {
                        // Lido inteiro ("20 kg"), embora a unidade fique embaixo.
                        contentDescription = shown.text
                        liveRegion = LiveRegionMode.Polite
                    }
                    .testTag("${tag}_load"),
            ) {
                // A unidade embaixo do número, menor (A2 do Esquadro, 14.12): a linha cabe em 360dp.
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.semantics { hideFromAccessibility() }) {
                    Text(shown.number, style = styles.value, textAlign = TextAlign.Center, modifier = Modifier.testTag("${tag}_load_number"))
                    if (shown.unit.isNotEmpty()) {
                        Text(shown.unit, style = styles.unit, textAlign = TextAlign.Center, modifier = Modifier.testTag("${tag}_load_unit"))
                    }
                }
            }
            StepButton(
                icon = Icons.Filled.Add,
                label = stringResource(R.string.workout_table_load_increase, row.number),
                enabled = shown.canIncrease,
                tag = "${tag}_load_plus",
                onClick = { onStep(+1) },
            )
        } else {
            Text(
                text = shown.text.ifEmpty { stringResource(R.string.workout_table_no_load) },
                style = styles.noLoad,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .testTag("${tag}_load"),
            )
            StepButton(icon = Icons.Outlined.Edit, label = editLabel, enabled = true, tag = "${tag}_load_edit", onClick = onEditRequest)
        }
    }
}

/** Botão de menos/mais/editar: desenhado com 40x44dp, toque de 48dp. */
@Composable
private fun StepButton(icon: ImageVector, label: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(STEP_TOUCH)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(tag),
    ) {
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

@Composable
private fun LoadEditDialog(number: Int, initial: String, tag: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable(number) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.workout_table_load_dialog_title, number)) },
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

private val STEP_TOUCH = 48.dp
private val STEP_RADIUS = 12.dp
private val DONE_SIZE = 44.dp
private val ROW_MIN_HEIGHT = 52.dp
private val NUMBER_MIN = 28.dp
private val ROW_RADIUS = 14.dp
private val ROW_BORDER = 2.dp
// Sem respiro entre colunas nem na borda: os botões de 48dp de toque já têm margem em volta do desenho
// (40x44 e 44), e cada dp conta para a linha caber inteira.
private val ROW_PADDING = 0.dp
private val ROW_GAP = 6.dp
private val COLUMN_GAP = 0.dp
private const val DISABLED_ALPHA = 0.38f
