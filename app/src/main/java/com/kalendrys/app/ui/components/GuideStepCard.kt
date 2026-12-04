package com.kalendrys.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kalendrys.app.R
import com.kalendrys.app.domain.guide.GuideEntry
import com.kalendrys.app.domain.guide.GuideViewport
import com.kalendrys.app.ui.theme.Spacing

/**
 * O cartão do guia com desenho na página do treino (v1.13.0, ADR-0005 14.16, T3): a figura do passo [step]
 * (0-based) no quadro do exercício, com altura máxima [maxFigureHeight]; "Passo n de N" e a frase inteira;
 * embaixo, os pontos de passo à esquerda e o botão "Como fazer" à direita (o botão desce se os dois não cabem
 * numa linha).
 *
 * Tocar na figura ou no texto chama [onNextStep] (quem guarda o passo dá a volta do último ao primeiro); o
 * botão é um alvo à parte. Leitor de tela: a área do passo é UM nó, sem região viva: o passo e a frase são o
 * ESTADO do nó (dito de novo quando muda, depois do toque) e a ação é "Próximo passo"; figura e pontos ficam
 * fora da leitura.
 */
@Composable
fun GuideStepCard(
    entry: GuideEntry,
    texts: GuideTexts,
    step: Int,
    onNextStep: () -> Unit,
    onOpenGuide: () -> Unit,
    modifier: Modifier = Modifier,
    /** A altura máxima da figura; nula, a do quadro do exercício ([figureMaxHeight]). */
    maxFigureHeight: Dp? = null,
    /** Um teto a mais (em paisagem, a fração da janela, 14.16). */
    heightCap: Dp = Dp.Infinity,
) {
    val colors = MaterialTheme.colorScheme
    val total = entry.steps.size
    val index = step.coerceIn(0, total - 1)
    val current = entry.steps[index]
    val viewport = remember(entry) { GuideViewport.of(entry) }
    val figureHeight = minOf(maxFigureHeight ?: figureMaxHeight(viewport), heightCap)
    val title = stringResource(R.string.guide_step_title, index + 1, total)
    val sentence = texts.steps.getOrNull(index)?.let { stringResource(it) }.orEmpty()
    val nextLabel = stringResource(R.string.guide_next_step)
    Surface(
        color = colors.surfaceContainerLowest,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("guide_step_card"),
    ) {
        Column(modifier = Modifier.padding(Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Column(
                verticalArrangement = Arrangement.spacedBy(Spacing.s),
                modifier = Modifier
                    .fillMaxWidth()
                    // A marca de teste antes de limpar a semântica: depois dela, seria limpa junto.
                    .testTag("guide_step_area")
                    .clickable(onClickLabel = nextLabel, onClick = onNextStep)
                    .clearAndSetSemantics {
                        stateDescription = "$title. $sentence"
                        onClick(label = nextLabel) {
                            onNextStep()
                            true
                        }
                    },
            ) {
                // A figura cabe na altura máxima: a largura fica a que o quadro pede nessa altura, centrada.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = figureHeight),
                ) {
                    GuideFigure(
                        pose = current.pose,
                        highlight = current.highlight,
                        viewport = viewport,
                        modifier = Modifier
                            .widthIn(max = figureHeight * viewport.aspect.toFloat())
                            .testTag("guide_step_figure"),
                    )
                }
                Text(title, style = MaterialTheme.typography.titleSmall, color = colors.primary)
                // O-c (14.26): as frases de TODOS os passos empilhadas no mesmo lugar, só a atual visível: o cartão
                // reserva a altura da mais longa, e a tabela embaixo não pula ao trocar de passo. A leitura é a do
                // estado do nó (a área já limpa a semântica de dentro).
                Box {
                    texts.steps.forEachIndexed { i, id ->
                        Text(
                            text = stringResource(id),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .alpha(if (i == index) 1f else 0f)
                                .then(if (i == index) Modifier.testTag("guide_step_sentence") else Modifier),
                        )
                    }
                }
            }
            DotsAndButton(
                dots = { StepDots(total, index) },
                button = {
                    OutlinedButton(
                        onClick = onOpenGuide,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("workout_how_to_open"),
                    ) {
                        Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.workout_how_to), modifier = Modifier.padding(start = Spacing.s))
                    }
                },
            )
        }
    }
}

/** Os pontos de passo (decorativos): um por passo, o atual cheio na cor primária. */
@Composable
private fun StepDots(total: Int, current: Int) {
    val colors = MaterialTheme.colorScheme
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .testTag("guide_step_dots")
            .clearAndSetSemantics {},
    ) {
        repeat(total) { i ->
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(if (i == current) colors.primary else colors.outlineVariant, CircleShape),
            )
        }
    }
}

/**
 * Os pontos à esquerda e o botão à direita, na mesma linha, centrados na altura; se não cabem os dois (320dp
 * com fonte 2.0), o botão desce para a linha de baixo, à direita.
 */
@Composable
private fun DotsAndButton(dots: @Composable () -> Unit, button: @Composable () -> Unit) {
    Layout(contents = listOf(dots, button), modifier = Modifier.fillMaxWidth()) { (dotsM, buttonM), constraints ->
        val width = constraints.maxWidth
        val loose = Constraints(maxWidth = width)
        val d = dotsM.first().measure(loose)
        val b = buttonM.first().measure(loose)
        val gap = Spacing.s.roundToPx()
        if (d.width + gap + b.width <= width) {
            val height = maxOf(d.height, b.height)
            layout(width, height) {
                d.placeRelative(0, (height - d.height) / 2)
                b.placeRelative(width - b.width, (height - b.height) / 2)
            }
        } else {
            layout(width, d.height + gap + b.height) {
                d.placeRelative(0, 0)
                b.placeRelative(width - b.width, d.height + gap)
            }
        }
    }
}

/** A altura máxima da figura no cartão (ADR-0005 14.16: partida de 160dp em pé). */
val FIGURE_MAX_HEIGHT = 160.dp

/** O teto da figura que cresce com o quadro (ADR-0005 14.28). */
val FIGURE_MAX_HEIGHT_TALL = 210.dp

/**
 * A altura máxima da figura no cartão (ADR-0005 14.28): acompanha a altura do quadro do exercício. Um quadro mais
 * alto que o de quem está em pé (pendurado no espaldar, a barra lá em cima), com a largura mínima da proporção
 * (quadrado), deixaria a figura estreita e pequena em 160dp: ela cresce na mesma razão, nunca abaixo de 160dp e
 * com teto de 210dp.
 */
fun figureMaxHeight(viewport: GuideViewport): Dp =
    (FIGURE_MAX_HEIGHT * (viewport.height / GuideViewport.STANDING_HEIGHT).toFloat()).coerceIn(FIGURE_MAX_HEIGHT, FIGURE_MAX_HEIGHT_TALL)
