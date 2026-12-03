package com.kalendrys.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kalendrys.app.R
import com.kalendrys.app.domain.guide.GuideEntry
import com.kalendrys.app.ui.theme.Spacing

/**
 * O guia completo de um exercício com entrada no catálogo (v1.13.0, ADR-0005 14.16, T3): diálogo de tela
 * cheia, sem rota nova. No topo, fechar, o nome do exercício ([name], o que o usuário deu) e, se a tela
 * passar [restClock], o tempo do descanso que corre (só o tempo: o guia cobre a tela, e o descanso continua
 * visível). Embaixo, rolando na vertical, o [GuideContent] (passos com figura, dicas, erros comuns), "Minhas
 * anotações" com [notes] quando há e o aviso fixo por último. [sideBySide]: paisagem, figura à esquerda.
 *
 * O voltar do sistema fecha. Exercício sem entrada não usa este: abre o diálogo pequeno da v1.12.0.
 *
 * A1 da 14.22: a janela do diálogo é outra janela, desenhada atrás das barras do sistema; os ícones da barra de
 * estado e da de navegação seguem o TEMA (escuros no claro, claros no escuro), e não o padrão da janela, que os
 * deixava brancos sobre o fundo claro.
 */
@Composable
fun ExerciseGuideDialog(
    name: String,
    entry: GuideEntry,
    texts: GuideTexts,
    notes: String,
    sideBySide: Boolean,
    onDismiss: () -> Unit,
    restClock: (@Composable () -> Unit)? = null,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val lightBackground = MaterialTheme.colorScheme.surface.luminance() > 0.5f
        val view = LocalView.current
        SideEffect {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = lightBackground
                isAppearanceLightNavigationBars = lightBackground
            }
        }
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxSize()
                .testTag("exercise_guide_dialog"),
        ) {
            Column(modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = Spacing.xs),
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("exercise_guide_close")) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close))
                    }
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = Spacing.s)
                            .semantics { heading() },
                    )
                    restClock?.invoke()
                }
                GuideContent(
                    entry = entry,
                    texts = texts,
                    notes = notes,
                    sideBySide = sideBySide,
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = Spacing.l, vertical = Spacing.m),
                )
            }
        }
    }
}
