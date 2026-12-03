package com.kalendrys.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.kalendrys.app.R
import com.kalendrys.app.domain.guide.GuideEntry
import com.kalendrys.app.domain.guide.GuideViewport
import com.kalendrys.app.ui.theme.Spacing
import androidx.compose.ui.unit.dp

/**
 * O conteúdo do guia de um exercício, na forma final (ADR-0005 6): os passos empilhados (título "Passo 1 de
 * 3", a figura na largura toda e a frase embaixo), as dicas, os erros comuns e o aviso fixo (P69). Nada lado a
 * lado: cabe em 320dp com fonte 2.0. Não rola sozinho: quem o mostra põe a rolagem.
 *
 * Leitor de tela: cada passo é UM nó, lido "Passo 1 de 3" e a frase (o título e a frase juntos; a figura é
 * decorativa e fica fora); "Dicas" e "Erros comuns" são títulos, seguidos dos itens. "Minhas anotações" e a escolha do catálogo são da G3.
 */
@Composable
fun GuideContent(entry: GuideEntry, texts: GuideTexts, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xl)) {
        val total = entry.steps.size
        // O mesmo quadro em todos os passos (ADR-0005 14.1): o boneco não pula de um para o outro.
        val viewport = remember(entry) { GuideViewport.of(entry) }
        entry.steps.forEachIndexed { index, step ->
            val title = stringResource(R.string.guide_step_title, index + 1, total)
            val sentence = texts.steps.getOrNull(index)?.let { stringResource(it) }.orEmpty()
            Column(
                verticalArrangement = Arrangement.spacedBy(Spacing.s),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {},
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                GuideFigure(pose = step.pose, highlight = step.highlight, viewport = viewport)
                Text(sentence, style = MaterialTheme.typography.bodyLarge)
            }
        }
        GuideList(title = stringResource(R.string.guide_tips_title), items = texts.tips)
        GuideList(title = stringResource(R.string.guide_errors_title), items = texts.errors)
        Text(
            text = stringResource(R.string.guide_disclaimer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Uma lista com título (dicas, erros comuns): o título é cabeçalho para o leitor; cada item uma linha. */
@Composable
private fun GuideList(title: String, items: List<Int>) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        items.forEach { item ->
            Row(modifier = Modifier.fillMaxWidth()) {
                // Marcador desenhado (não é texto): o leitor lê só o item.
                Box(
                    modifier = Modifier
                        .padding(top = BULLET_TOP, end = Spacing.s)
                        .size(BULLET_SIZE)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant, CircleShape),
                )
                Text(stringResource(item), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** O marcador dos itens: um ponto, alinhado com o meio da primeira linha do texto. */
private val BULLET_SIZE = 6.dp
private val BULLET_TOP = 9.dp
