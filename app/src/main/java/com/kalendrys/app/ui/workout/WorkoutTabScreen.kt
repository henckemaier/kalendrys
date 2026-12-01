package com.kalendrys.app.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kalendrys.app.R
import com.kalendrys.app.domain.RoutineColor
import com.kalendrys.app.domain.RoutineIcon
import com.kalendrys.app.ui.components.AppScaffold
import com.kalendrys.app.ui.components.AppTopBar
import com.kalendrys.app.ui.components.ConfirmDialog
import com.kalendrys.app.ui.components.EmptyState
import com.kalendrys.app.ui.components.GroupedCard
import com.kalendrys.app.ui.components.ListRow
import com.kalendrys.app.ui.components.SectionHeader
import com.kalendrys.app.ui.components.TopBarAction
import com.kalendrys.app.ui.components.plus
import com.kalendrys.app.ui.routines.imageVector
import com.kalendrys.app.ui.routines.routineTone
import com.kalendrys.app.ui.theme.Spacing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Aba Treino (v1.12.0, ADR-0004 3): o treino em andamento no topo (continuar ou descartar), os treinos
 * de hoje e os outros, e o acesso aos exercícios salvos (P54). Tocar num treino abre a tela dele, com
 * os exercícios e "Iniciar treino" (P53).
 */
@Composable
fun WorkoutTabScreen(
    onOpenRoutine: (Long) -> Unit,
    onOpenSession: (Long) -> Unit,
    onOpenSaved: () -> Unit,
    onOpenSettings: () -> Unit,
    onNewRoutine: () -> Unit,
    viewModel: WorkoutTabViewModel = viewModel(factory = WorkoutTabViewModel.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var confirmDiscardId by rememberSaveable { mutableStateOf<Long?>(null) }
    val savedLabel = stringResource(R.string.workout_saved_action)
    val settingsLabel = stringResource(R.string.settings_title)

    AppScaffold(
        topBar = {
            AppTopBar(
                title = stringResource(R.string.workout_tab_title),
                actions = listOf(
                    TopBarAction(savedLabel, Icons.Outlined.BookmarkBorder, onClick = onOpenSaved),
                    TopBarAction(settingsLabel, Icons.Outlined.Settings, onClick = onOpenSettings),
                ),
            )
        },
    ) { padding ->
        when {
            !state.isLoaded -> Unit
            !state.hasAny -> EmptyState(
                icon = Icons.Outlined.FitnessCenter,
                title = stringResource(R.string.workout_empty_title),
                message = stringResource(R.string.workout_empty_message),
                actionLabel = stringResource(R.string.workout_empty_action),
                onAction = onNewRoutine,
                secondaryActionLabel = savedLabel,
                onSecondaryAction = onOpenSaved,
                contentPadding = padding,
            )
            else -> LazyColumn(contentPadding = padding.plus(horizontal = Spacing.s, top = Spacing.xs, bottom = Spacing.l)) {
                state.inProgress?.let { inProgress ->
                    item(key = "header_in_progress") { SectionHeader(title = stringResource(R.string.workout_section_in_progress)) }
                    item(key = "in_progress") {
                        InProgressCard(
                            inProgress = inProgress,
                            onContinue = { onOpenSession(inProgress.session.id) },
                            onDiscard = { confirmDiscardId = inProgress.session.id },
                        )
                    }
                }
                section("today", R.string.workout_section_today, state.today, state.todayDate, state.zone, onOpenRoutine)
                section("other", R.string.workout_section_other, state.others, state.todayDate, state.zone, onOpenRoutine)
            }
        }
    }

    val discarding = state.inProgress?.session?.takeIf { it.id == confirmDiscardId }
    if (discarding != null) {
        ConfirmDialog(
            title = stringResource(R.string.workout_discard_title),
            text = stringResource(R.string.workout_discard_message, discarding.routineName),
            confirmLabel = stringResource(R.string.workout_discard),
            onConfirm = {
                viewModel.discard(discarding.id)
                confirmDiscardId = null
            },
            onDismiss = { confirmDiscardId = null },
        )
    }
}

private fun LazyListScope.section(
    key: String,
    titleRes: Int,
    rows: List<WorkoutTabViewModel.Training>,
    today: LocalDate?,
    zone: ZoneId,
    onOpen: (Long) -> Unit,
) {
    if (rows.isEmpty()) return
    item(key = "header_$key") { SectionHeader(title = stringResource(titleRes), count = rows.size) }
    itemsIndexed(rows, key = { _, row -> "${key}_${row.routine.id}" }) { index, row ->
        GroupedCard(index = index, count = rows.size) {
            TrainingRow(row = row, today = today, zone = zone, onOpen = onOpen)
        }
    }
}

/** Um treino: ícone na cor da rotina, nome, quantos exercícios e o último treino. Um nó, o toque abre. */
@Composable
internal fun TrainingRow(row: WorkoutTabViewModel.Training, today: LocalDate?, zone: ZoneId, onOpen: (Long) -> Unit) {
    val routine = row.routine
    val tone = routineTone(RoutineColor.fromKey(routine.color))
    val count = pluralStringResource(R.plurals.workout_exercise_count, row.exerciseCount, row.exerciseCount)
    val last = lastDoneLabel(row.lastFinishedAt, today, zone)
    val supporting = listOfNotNull(count, last, if (row.isPaused) stringResource(R.string.workout_paused) else null)
        .joinToString(" · ")
    ListRow(
        title = routine.title,
        supporting = supporting,
        modifier = Modifier.testTag("workout_row_${routine.id}"),
        leading = {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(tone.fill),
            ) {
                Icon(RoutineIcon.fromKey(routine.icon).imageVector, contentDescription = null, tint = tone.onFill)
            }
        },
        onClick = { onOpen(routine.id) },
        onClickLabel = stringResource(R.string.workout_open, routine.title),
    )
}

@Composable
private fun lastDoneLabel(finishedAt: Long?, today: LocalDate?, zone: ZoneId): String {
    if (finishedAt == null) return stringResource(R.string.workout_never_done)
    val date = Instant.ofEpochMilli(finishedAt).atZone(zone).toLocalDate()
    return if (date == today) {
        stringResource(R.string.workout_last_done_today)
    } else {
        stringResource(R.string.workout_last_done, date.format(SHORT_DATE))
    }
}

private val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM")

/** O treino em andamento: nome, séries feitas, "Continuar" e "Descartar treino" (risco da 6: nunca órfão). */
@Composable
private fun InProgressCard(inProgress: WorkoutTabViewModel.InProgress, onContinue: () -> Unit, onDiscard: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("workout_in_progress"),
    ) {
        Column(modifier = Modifier.padding(Spacing.l)) {
            Text(
                text = inProgress.session.routineName,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = pluralStringResource(R.plurals.workout_in_progress_sets, inProgress.totalSets, inProgress.doneSets, inProgress.totalSets),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.s),
            ) {
                Button(onClick = onContinue, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.workout_continue))
                }
                TextButton(onClick = onDiscard, modifier = Modifier.heightIn(min = 48.dp).padding(start = Spacing.s)) {
                    Text(stringResource(R.string.workout_discard))
                }
            }
        }
    }
}
