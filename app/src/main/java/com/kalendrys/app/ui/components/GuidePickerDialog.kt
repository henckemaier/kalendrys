package com.kalendrys.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.kalendrys.app.R
import com.kalendrys.app.domain.guide.GuideCatalog
import com.kalendrys.app.domain.guide.GuideEntry
import com.kalendrys.app.domain.guide.GuideMatch
import com.kalendrys.app.ui.theme.Spacing

/**
 * A lista do guia ilustrado (v1.13.0, ADR-0005 14.15, B4): diálogo de tela cheia por cima do diálogo do
 * exercício, sem rota nova. Voltar, o título "Guia ilustrado", a busca e as opções: "Automático (pelo nome)"
 * (chave nula), "Sem ilustração" ([GuideMatch.NO_ILLUSTRATION]) e as entradas do catálogo em ordem alfabética.
 * A busca usa a normalização do casamento ([GuideMatch.normalize]) e procura o trecho no nome das entradas;
 * sem resultado, "Nenhum exercício encontrado". Tocar numa opção chama [onPick] com a chave; o voltar (o do
 * sistema e o do topo) chama [onDismiss] e fecha só a lista.
 *
 * Leitor de tela: cada opção é de escolha única (o leitor diz "selecionado"), com 48dp no mínimo e o nome
 * inteiro em quantas linhas precisar; o título é cabeçalho; a busca tem rótulo. [current] é a chave atual.
 */
@Composable
fun GuidePickerDialog(
    current: String?,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit,
    entries: List<GuideEntry> = GuideCatalog.entries,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FollowThemeSystemBars()
        var query by rememberSaveable { mutableStateOf("") }
        val sorted = remember(entries) { entries.sortedBy { GuideMatch.normalize(it.name) } }
        val needle = GuideMatch.normalize(query)
        val found = if (needle.isEmpty()) sorted else sorted.filter { needle in GuideMatch.normalize(it.name) }
        // O-b (14.26): o título do painel para o leitor.
        val title = stringResource(R.string.guide_pick_label)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxSize()
                .semantics { paneTitle = title }
                .testTag("guide_picker"),
        ) {
            Column(modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = Spacing.xs),
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("guide_picker_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                    Text(
                        text = stringResource(R.string.guide_pick_label),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = Spacing.xs)
                            .semantics { heading() },
                    )
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.guide_picker_search)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.l)
                        .testTag("guide_picker_search"),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.s)
                        .selectableGroup()
                        .testTag("guide_picker_list"),
                ) {
                    item(key = "auto") {
                        PickerOption(stringResource(R.string.guide_picker_automatic), current == null, "guide_option_auto") { onPick(null) }
                    }
                    item(key = "none") {
                        PickerOption(stringResource(R.string.guide_state_none), current == GuideMatch.NO_ILLUSTRATION, "guide_option_none") {
                            onPick(GuideMatch.NO_ILLUSTRATION)
                        }
                    }
                    if (found.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                text = stringResource(R.string.guide_picker_empty),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(horizontal = Spacing.l, vertical = Spacing.m)
                                    .testTag("guide_picker_empty"),
                            )
                        }
                    }
                    items(found, key = { it.key }) { entry ->
                        PickerOption(entry.name, current == entry.key, "guide_option_${entry.key}") { onPick(entry.key) }
                    }
                }
            }
        }
    }
}

/** Uma opção de escolha única: o botão de opção e o nome inteiro, a linha toda como alvo, 48dp no mínimo. */
@Composable
private fun PickerOption(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = Spacing.l, vertical = Spacing.s)
            .testTag(tag),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

/**
 * Numa janela de diálogo de tela cheia (desenhada atrás das barras do sistema), os ícones da barra de estado e
 * da de navegação seguem o TEMA: escuros no claro, claros no escuro (A1 da 14.22).
 */
@Composable
internal fun FollowThemeSystemBars() {
    val lightBackground = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = lightBackground
            isAppearanceLightNavigationBars = lightBackground
        }
    }
}
