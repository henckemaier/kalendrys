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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.kalendrys.app.R
import com.kalendrys.app.domain.guide.GuideEntry
import com.kalendrys.app.domain.guide.GuideViewport
import com.kalendrys.app.ui.theme.Spacing
import androidx.compose.ui.unit.dp

/**
 * Os textos de um exercício do catálogo (ADR-0005 4 e 13.2): passos, dicas e erros comuns, como recursos do
 * app (`res/values/exercise_guides.xml`). A ligação é EXPLÍCITA, chave por chave, e não por nome montado em
 * tempo de execução: o build de release encolhe os recursos e apagaria os que só um nome montado acha.
 */
data class GuideTexts(
    val steps: List<Int>,
    val tips: List<Int>,
    val errors: List<Int>,
) {
    companion object {
        /** Os textos da chave [key], ou `null` se o exercício não tem texto no app. */
        fun of(key: String): GuideTexts? = BY_KEY[key]

        private val BY_KEY: Map<String, GuideTexts> = mapOf(
            "supino_reto_halteres" to GuideTexts(
                steps = listOf(
                    R.string.guide_supino_reto_halteres_step_1,
                    R.string.guide_supino_reto_halteres_step_2,
                    R.string.guide_supino_reto_halteres_step_3,
                ),
                tips = listOf(
                    R.string.guide_supino_reto_halteres_tip_1,
                    R.string.guide_supino_reto_halteres_tip_2,
                    R.string.guide_supino_reto_halteres_tip_3,
                ),
                errors = listOf(
                    R.string.guide_supino_reto_halteres_error_1,
                    R.string.guide_supino_reto_halteres_error_2,
                    R.string.guide_supino_reto_halteres_error_3,
                ),
            ),
            "levantamento_terra_romeno_halteres" to GuideTexts(
                steps = listOf(
                    R.string.guide_levantamento_terra_romeno_halteres_step_1,
                    R.string.guide_levantamento_terra_romeno_halteres_step_2,
                    R.string.guide_levantamento_terra_romeno_halteres_step_3,
                    R.string.guide_levantamento_terra_romeno_halteres_step_4,
                ),
                tips = listOf(
                    R.string.guide_levantamento_terra_romeno_halteres_tip_1,
                    R.string.guide_levantamento_terra_romeno_halteres_tip_2,
                    R.string.guide_levantamento_terra_romeno_halteres_tip_3,
                ),
                errors = listOf(
                    R.string.guide_levantamento_terra_romeno_halteres_error_1,
                    R.string.guide_levantamento_terra_romeno_halteres_error_2,
                    R.string.guide_levantamento_terra_romeno_halteres_error_3,
                ),
            ),
            "elevacao_lateral" to GuideTexts(
                steps = listOf(
                    R.string.guide_elevacao_lateral_step_1,
                    R.string.guide_elevacao_lateral_step_2,
                    R.string.guide_elevacao_lateral_step_3,
                ),
                tips = listOf(
                    R.string.guide_elevacao_lateral_tip_1,
                    R.string.guide_elevacao_lateral_tip_2,
                    R.string.guide_elevacao_lateral_tip_3,
                ),
                errors = listOf(
                    R.string.guide_elevacao_lateral_error_1,
                    R.string.guide_elevacao_lateral_error_2,
                    R.string.guide_elevacao_lateral_error_3,
                ),
            ),
            "cadeira_extensora" to GuideTexts(
                steps = listOf(
                    R.string.guide_cadeira_extensora_step_1,
                    R.string.guide_cadeira_extensora_step_2,
                    R.string.guide_cadeira_extensora_step_3,
                ),
                tips = listOf(
                    R.string.guide_cadeira_extensora_tip_1,
                    R.string.guide_cadeira_extensora_tip_2,
                    R.string.guide_cadeira_extensora_tip_3,
                ),
                errors = listOf(
                    R.string.guide_cadeira_extensora_error_1,
                    R.string.guide_cadeira_extensora_error_2,
                    R.string.guide_cadeira_extensora_error_3,
                ),
            ),
        )
    }
}

/**
 * O conteúdo do guia de um exercício, na forma final (ADR-0005 6): os passos empilhados (título "Passo 1 de
 * 3", a figura na largura toda e a frase embaixo), as dicas, os erros comuns e o aviso fixo (P69). Nada lado a
 * lado: cabe em 320dp com fonte 2.0. Não rola sozinho: quem o mostra põe a rolagem.
 *
 * Leitor de tela: cada passo é UM nó, lido "Passo 1 de 3" e a frase (o título e a frase juntos; a figura é
 * decorativa e fica fora); "Dicas" e "Erros comuns" são títulos, seguidos dos itens.
 *
 * T3 (14.16): [notes], o "Como fazer" que o usuário escreveu, entra como "Minhas anotações" depois dos erros
 * comuns, quando há; o aviso fica por último. [sideBySide] (paisagem): em cada passo, a figura à esquerda e o
 * título e a frase à direita.
 */
@Composable
fun GuideContent(
    entry: GuideEntry,
    texts: GuideTexts,
    modifier: Modifier = Modifier,
    notes: String? = null,
    sideBySide: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xl)) {
        val total = entry.steps.size
        // O mesmo quadro em todos os passos (ADR-0005 14.1): o boneco não pula de um para o outro.
        val viewport = remember(entry) { GuideViewport.of(entry) }
        entry.steps.forEachIndexed { index, step ->
            val title = stringResource(R.string.guide_step_title, index + 1, total)
            val sentence = texts.steps.getOrNull(index)?.let { stringResource(it) }.orEmpty()
            val stepModifier = Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {}
            if (sideBySide) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.l), modifier = stepModifier) {
                    // Paisagem: a figura limitada pela altura da tela (o passo inteiro à vista), centrada na metade.
                    val maxHeight = (LocalConfiguration.current.screenHeightDp * SIDE_FIGURE_HEIGHT_FRACTION).dp
                    Box(contentAlignment = Alignment.TopCenter, modifier = Modifier.weight(1f)) {
                        GuideFigure(
                            pose = step.pose,
                            highlight = step.highlight,
                            viewport = viewport,
                            modifier = Modifier.widthIn(max = maxHeight * viewport.aspect.toFloat()),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s), modifier = Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Text(sentence, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s), modifier = stepModifier) {
                    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    GuideFigure(pose = step.pose, highlight = step.highlight, viewport = viewport)
                    Text(sentence, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        GuideList(title = stringResource(R.string.guide_tips_title), items = texts.tips)
        GuideList(title = stringResource(R.string.guide_errors_title), items = texts.errors)
        if (!notes.isNullOrBlank()) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs), modifier = Modifier.testTag("guide_notes")) {
                Text(
                    text = stringResource(R.string.guide_my_notes),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Text(notes, style = MaterialTheme.typography.bodyLarge)
            }
        }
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

/** Em paisagem, a figura de cada passo fica limitada a esta fração da altura da tela. */
private const val SIDE_FIGURE_HEIGHT_FRACTION = 0.6f

/** O marcador dos itens: um ponto, alinhado com o meio da primeira linha do texto. */
private val BULLET_SIZE = 6.dp
private val BULLET_TOP = 9.dp
