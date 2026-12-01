package com.kalendrys.app.ui.workout

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kalendrys.app.KalendrysApp
import com.kalendrys.app.R
import com.kalendrys.app.data.local.entity.SavedExercise
import com.kalendrys.app.data.repository.SavedExerciseRepository
import com.kalendrys.app.domain.ExerciseFields
import com.kalendrys.app.ui.components.AppScaffold
import com.kalendrys.app.ui.components.AppTopBar
import com.kalendrys.app.ui.components.ConfirmDialog
import com.kalendrys.app.ui.components.EmptyState
import com.kalendrys.app.ui.components.GroupedCard
import com.kalendrys.app.ui.components.ListRow
import com.kalendrys.app.ui.components.plus
import com.kalendrys.app.ui.routineeditor.ExerciseItemDialog
import com.kalendrys.app.ui.routineeditor.exerciseSubtitle
import com.kalendrys.app.ui.theme.Spacing
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Os exercícios salvos, pela aba Treino (v1.12.0, ADR-0004 P54): ver, editar (o guia inclusive) e
 * excluir. As rotinas que já copiaram um salvo não mudam (o salvo não tem vínculo vivo, 16.10.5).
 */
class SavedExercisesViewModel(private val repository: SavedExerciseRepository) : ViewModel() {

    data class UiState(val isLoaded: Boolean = false, val saved: List<SavedExercise> = emptyList())

    val uiState: StateFlow<UiState> = repository.saved
        .map { UiState(isLoaded = true, saved = it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    fun update(saved: SavedExercise, fields: ExerciseFields) {
        viewModelScope.launch { repository.update(saved.id, fields) }
    }

    fun delete(saved: SavedExercise) {
        viewModelScope.launch { repository.delete(saved.id) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as KalendrysApp
                SavedExercisesViewModel(app.savedExerciseRepository)
            }
        }
    }
}

@Composable
fun SavedExercisesScreen(
    onBack: () -> Unit,
    viewModel: SavedExercisesViewModel = viewModel(factory = SavedExercisesViewModel.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }

    AppScaffold(
        topBar = { AppTopBar(title = stringResource(R.string.workout_saved_title), onBack = onBack) },
    ) { padding ->
        when {
            !state.isLoaded -> Unit
            state.saved.isEmpty() -> EmptyState(
                icon = Icons.Outlined.BookmarkBorder,
                title = stringResource(R.string.workout_saved_empty_title),
                message = stringResource(R.string.workout_saved_empty_message),
                contentPadding = padding,
            )
            else -> LazyColumn(contentPadding = padding.plus(horizontal = Spacing.s, top = Spacing.s, bottom = Spacing.l)) {
                itemsIndexed(state.saved, key = { _, it -> it.id }) { index, saved ->
                    GroupedCard(index = index, count = state.saved.size) {
                        SavedRow(saved = saved, onEdit = { editingId = saved.id }, onDelete = { deletingId = saved.id })
                    }
                }
            }
        }
    }

    state.saved.firstOrNull { it.id == editingId }?.let { saved ->
        ExerciseItemDialog(
            initial = ExerciseFields.of(saved),
            stateKey = "workout-saved-${saved.id}",
            titleRes = R.string.saved_exercise_edit_title,
            offerSaveForReuse = false,
            onConfirm = { fields, _ ->
                viewModel.update(saved, fields)
                editingId = null
            },
            onDismiss = { editingId = null },
        )
    }
    state.saved.firstOrNull { it.id == deletingId }?.let { saved ->
        ConfirmDialog(
            title = stringResource(R.string.saved_exercise_delete_title),
            text = stringResource(R.string.saved_exercise_delete_message, saved.name),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = {
                viewModel.delete(saved)
                deletingId = null
            },
            onDismiss = { deletingId = null },
        )
    }
}

/** Um salvo: nome, campos e "Com guia"; tocar edita, a lixeira exclui (com confirmação). */
@Composable
private fun SavedRow(saved: SavedExercise, onEdit: () -> Unit, onDelete: () -> Unit) {
    val subtitle = listOfNotNull(
        exerciseSubtitle(saved.sets, saved.reps, saved.load, saved.restSeconds),
        if (saved.guide.isNotBlank()) stringResource(R.string.workout_saved_has_guide) else null,
    ).joinToString(" · ")
    ListRow(
        title = saved.name,
        supporting = subtitle,
        modifier = Modifier.testTag("workout_saved_${saved.id}"),
        trailing = {
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.saved_exercise_delete, saved.name))
            }
        },
        onClick = onEdit,
        onClickLabel = stringResource(R.string.saved_exercise_edit, saved.name),
    )
}
