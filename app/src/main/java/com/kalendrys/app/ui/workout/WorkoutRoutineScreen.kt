package com.kalendrys.app.ui.workout

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kalendrys.app.R
import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.ui.components.AppScaffold
import com.kalendrys.app.ui.components.AppTopBar
import com.kalendrys.app.ui.components.EmptyState
import com.kalendrys.app.ui.components.GroupedCard
import com.kalendrys.app.ui.components.ListRow
import com.kalendrys.app.ui.components.TopBarAction
import com.kalendrys.app.ui.components.bottomBarInsets
import com.kalendrys.app.ui.components.ExerciseGuideDialog
import com.kalendrys.app.ui.components.GuideTexts
import com.kalendrys.app.ui.components.isCompactHeight
import com.kalendrys.app.ui.components.plus
import com.kalendrys.app.ui.components.windowHeightDp
import com.kalendrys.app.ui.routineeditor.exerciseSubtitle
import com.kalendrys.app.ui.theme.Spacing

/**
 * O treino de uma rotina (v1.12.0, ADR-0004 3, P53): os exercícios, cada um com o guia num toque, e
 * "Iniciar treino". Sem exercício, leva ao editor da rotina para montar a lista.
 */
@Composable
fun WorkoutRoutineScreen(
    onBack: () -> Unit,
    onOpenSession: (Long) -> Unit,
    onEditRoutine: (Long) -> Unit,
    viewModel: WorkoutRoutineViewModel = viewModel(factory = WorkoutRoutineViewModel.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val openSession by viewModel.openSession.collectAsStateWithLifecycle()
    var guideFor by rememberSaveable { mutableStateOf<Long?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val endFailedMessage = stringResource(R.string.workout_other_end_failed)
    LaunchedEffect(state.endFailed) {
        if (!state.endFailed) return@LaunchedEffect
        viewModel.onEndFailureShown()
        snackbar.showSnackbar(endFailedMessage)
    }

    LaunchedEffect(openSession) {
        val id = openSession ?: return@LaunchedEffect
        viewModel.onSessionOpened()
        onOpenSession(id)
    }

    val routine = state.routine
    val editLabel = stringResource(R.string.workout_edit_routine)
    AppScaffold(
        snackbarHostState = snackbar,
        topBar = {
            AppTopBar(
                title = routine?.title ?: stringResource(R.string.workout_tab_title),
                onBack = onBack,
                menu = if (routine != null && state.isAvailable) {
                    listOf(TopBarAction(editLabel) { onEditRoutine(routine.id) })
                } else {
                    emptyList()
                },
            )
        },
        bottomBar = {
            if (state.isAvailable && state.exercises.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
                    Button(
                        onClick = viewModel::start,
                        enabled = state.canStart,
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(bottomBarInsets)
                            .padding(horizontal = Spacing.l, vertical = Spacing.s)
                            .testTag("workout_start"),
                    ) { Text(stringResource(R.string.workout_start)) }
                }
            }
        },
    ) { padding ->
        when {
            !state.isLoaded -> Unit
            !state.isAvailable -> EmptyState(
                icon = Icons.Outlined.SearchOff,
                title = stringResource(R.string.workout_unavailable),
                message = "",
                contentPadding = padding,
            )
            state.exercises.isEmpty() -> EmptyState(
                icon = Icons.Outlined.FitnessCenter,
                title = stringResource(R.string.workout_no_exercises_title),
                message = stringResource(R.string.workout_no_exercises_message),
                actionLabel = editLabel,
                onAction = { routine?.let { onEditRoutine(it.id) } },
                contentPadding = padding,
            )
            else -> LazyColumn(contentPadding = padding.plus(horizontal = Spacing.s, top = Spacing.s, bottom = Spacing.l)) {
                itemsIndexed(state.exercises, key = { _, it -> it.id }) { index, item ->
                    GroupedCard(index = index, count = state.exercises.size) {
                        PlannedExerciseRow(item = item, onOpenGuide = { guideFor = item.id })
                    }
                }
            }
        }
    }

    state.exercises.firstOrNull { it.id == guideFor }?.let { item ->
        // T3 (14.16): com entrada do catálogo, o mesmo guia completo do modo treino; sem, o diálogo pequeno.
        val entry = state.guides[item.id]
        val texts = entry?.let { GuideTexts.of(it.key) }
        if (entry != null && texts != null) {
            ExerciseGuideDialog(
                name = item.name,
                entry = entry,
                texts = texts,
                notes = item.guide,
                sideBySide = isCompactHeight(windowHeightDp()),
                onDismiss = { guideFor = null },
            )
        } else {
            GuideDialog(name = item.name, guide = item.guide, onDismiss = { guideFor = null })
        }
    }

    state.conflict?.let { conflict ->
        AlertDialog(
            onDismissRequest = viewModel::dismissConflict,
            title = { Text(stringResource(R.string.workout_other_in_progress_title)) },
            text = {
                // Concluir o atual marca a rotina dele de hoje (O3 da revisão da W3); descartar apaga as séries.
                Text(
                    stringResource(
                        if (conflict.hasSets) R.string.workout_other_in_progress_finish_message else R.string.workout_other_in_progress_message,
                        conflict.session.routineName,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::continueOther) {
                    Text(stringResource(R.string.workout_other_continue, conflict.session.routineName))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::endOtherAndStart) {
                    Text(
                        stringResource(
                            if (conflict.hasSets) R.string.workout_other_finish_and_start else R.string.workout_other_discard_and_start,
                        ),
                    )
                }
            },
        )
    }
}

/** Um exercício do treino: nome e "3×10 · 20kg · 1m30s"; o toque abre o guia (ADR-0004 3). */
@Composable
private fun PlannedExerciseRow(item: ExerciseItem, onOpenGuide: () -> Unit) {
    ListRow(
        title = item.name,
        supporting = exerciseSubtitle(item.sets, item.reps, item.load, item.restSeconds),
        modifier = Modifier.testTag("workout_exercise_${item.id}"),
        onClick = onOpenGuide,
        onClickLabel = stringResource(R.string.workout_guide_open, item.name),
    )
}
