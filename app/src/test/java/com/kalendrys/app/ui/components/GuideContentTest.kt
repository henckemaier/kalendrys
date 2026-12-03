package com.kalendrys.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.data.settings.ThemeMode
import com.kalendrys.app.domain.guide.GuideCatalog
import com.kalendrys.app.domain.guide.GuideEntry
import com.kalendrys.app.ui.theme.KalendrysTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Conteúdo do guia (ADR-0005 6 e 13.5): cada passo lido "Passo 1 de 3: <frase>" num nó só, a figura fora da
 * leitura, títulos das listas como cabeçalhos, o aviso presente; nos dois temas e em 320dp com fonte 2.0
 * nenhum texto cortado.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w320dp-h800dp-port")
// Texto medido com fonte de verdade (no modo padrão do Robolectric a largura do texto é 0).
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GuideContentTest {

    @get:Rule
    val compose = createComposeRule()

    private fun render(entry: GuideEntry, theme: ThemeMode, fontScale: Float) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                KalendrysTheme(themeMode = theme) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                        GuideContent(entry = entry, texts = GuideTexts.of(entry.key)!!)
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun text(id: Int) = androidx.test.core.app.ApplicationProvider
        .getApplicationContext<android.content.Context>().getString(id)

    private fun checkReadingAndLayout(entry: GuideEntry) {
        val texts = GuideTexts.of(entry.key)!!
        val total = entry.steps.size
        // Cada passo: UM nó lido "Passo i de n" e a frase, nessa ordem; a figura não entra na leitura.
        texts.steps.forEachIndexed { i, id ->
            val reading = listOf("Passo ${i + 1} de $total", text(id))
            val node = compose.onNode(SemanticsMatcher("passo ${i + 1}") { n ->
                n.config.getOrNull(SemanticsProperties.Text)?.map { it.text } == reading
            }).fetchSemanticsNode()
            assertEquals("passo ${i + 1}: figura fora da leitura", null, node.config.getOrNull(SemanticsProperties.ContentDescription))
        }
        // Dicas e erros: títulos como cabeçalho, itens lidos.
        for (title in listOf("Dicas", "Erros comuns")) {
            compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Heading, Unit) and androidx.compose.ui.test.hasText(title)).assertExists()
        }
        (texts.tips + texts.errors).forEach { compose.onNodeWithText(text(it)).assertExists() }
        // O aviso fixo, visível ao rolar até ele.
        compose.onNodeWithText(text(com.kalendrys.app.R.string.guide_disclaimer)).performScrollTo().assertIsDisplayed()

        // Nada cortado: todo texto cabe na largura e não transborda (nem reticências).
        val rootWidth = compose.onRoot().fetchSemanticsNode().size.width
        val nodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes()
        assertTrue("sem textos medidos", nodes.isNotEmpty())
        // Os títulos dos passos, as frases, as dicas, os erros e o aviso: todos medidos.
        assertTrue("textos medidos: ${nodes.size}", nodes.size >= total * 2 + texts.tips.size + texts.errors.size + 1)
        nodes.forEach { node ->
            val results = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
            val layout = results.single()
            val label = layout.layoutInput.text.text
            // Cortado = reticências numa linha, ou altura transbordando; e o nó do texto (posição e tamanho
            // dele mesmo) tem de caber na largura da tela.
            assertFalse("texto cortado na altura: $label", layout.didOverflowHeight)
            assertTrue("texto com reticências: $label", (0 until layout.lineCount).none { layout.isLineEllipsized(it) })
            assertTrue("texto mais largo que a tela: $label", node.positionInRoot.x + node.size.width <= rootWidth + 1)
            assertTrue("texto sem largura: $label", layout.size.width > 0)
        }
    }

    private fun check(key: String, theme: ThemeMode, fontScale: Float) {
        val entry = GuideCatalog.find(key)!!
        render(entry, theme, fontScale)
        checkReadingAndLayout(entry)
    }

    @Test
    fun `supino - claro, fonte 1_0`() = check("supino_reto_halteres", ThemeMode.LIGHT, 1f)

    @Test
    fun `supino - escuro, fonte 2_0`() = check("supino_reto_halteres", ThemeMode.DARK, 2f)

    @Test
    fun `supino - claro, fonte 2_0`() = check("supino_reto_halteres", ThemeMode.LIGHT, 2f)

    @Test
    fun `terra romeno - claro, fonte 1_0`() = check("levantamento_terra_romeno_halteres", ThemeMode.LIGHT, 1f)

    @Test
    fun `terra romeno - escuro, fonte 2_0`() = check("levantamento_terra_romeno_halteres", ThemeMode.DARK, 2f)

    @Test
    fun `elevacao lateral - claro, fonte 1_0`() = check("elevacao_lateral", ThemeMode.LIGHT, 1f)

    @Test
    fun `elevacao lateral - escuro, fonte 2_0`() = check("elevacao_lateral", ThemeMode.DARK, 2f)

    @Test
    fun `cadeira extensora - claro, fonte 1_0`() = check("cadeira_extensora", ThemeMode.LIGHT, 1f)

    @Test
    fun `cadeira extensora - escuro, fonte 2_0`() = check("cadeira_extensora", ThemeMode.DARK, 2f)

    // B3, lote 1 (ADR-0005 14.17): cada um claro com fonte 1.0 e escuro com fonte 2.0.

    @Test
    fun `rosca direta - claro, fonte 1_0`() = check("rosca_direta", ThemeMode.LIGHT, 1f)

    @Test
    fun `rosca direta - escuro, fonte 2_0`() = check("rosca_direta", ThemeMode.DARK, 2f)

    @Test
    fun `rosca martelo - claro, fonte 1_0`() = check("rosca_martelo", ThemeMode.LIGHT, 1f)

    @Test
    fun `rosca martelo - escuro, fonte 2_0`() = check("rosca_martelo", ThemeMode.DARK, 2f)

    @Test
    fun `rosca alternada - claro, fonte 1_0`() = check("rosca_alternada", ThemeMode.LIGHT, 1f)

    @Test
    fun `rosca alternada - escuro, fonte 2_0`() = check("rosca_alternada", ThemeMode.DARK, 2f)

    @Test
    fun `supino pegada neutra - claro, fonte 1_0`() = check("supino_halteres_pegada_neutra", ThemeMode.LIGHT, 1f)

    @Test
    fun `supino pegada neutra - escuro, fonte 2_0`() = check("supino_halteres_pegada_neutra", ThemeMode.DARK, 2f)

    @Test
    fun `triceps testa - claro, fonte 1_0`() = check("triceps_testa_halteres", ThemeMode.LIGHT, 1f)

    @Test
    fun `triceps testa - escuro, fonte 2_0`() = check("triceps_testa_halteres", ThemeMode.DARK, 2f)

    @Test
    fun `triceps frances - claro, fonte 1_0`() = check("triceps_frances_halter", ThemeMode.LIGHT, 1f)

    @Test
    fun `triceps frances - escuro, fonte 2_0`() = check("triceps_frances_halter", ThemeMode.DARK, 2f)

    // B3, lote 2.

    @Test
    fun `remada unilateral - claro, fonte 1_0`() = check("remada_unilateral_banco", ThemeMode.LIGHT, 1f)

    @Test
    fun `remada unilateral - escuro, fonte 2_0`() = check("remada_unilateral_banco", ThemeMode.DARK, 2f)

    @Test
    fun `agachamento bulgaro - claro, fonte 1_0`() = check("agachamento_bulgaro_halteres", ThemeMode.LIGHT, 1f)

    @Test
    fun `agachamento bulgaro - escuro, fonte 2_0`() = check("agachamento_bulgaro_halteres", ThemeMode.DARK, 2f)

    @Test
    fun `elevacao de quadril - claro, fonte 1_0`() = check("elevacao_quadril_halter_banco", ThemeMode.LIGHT, 1f)

    @Test
    fun `elevacao de quadril - escuro, fonte 2_0`() = check("elevacao_quadril_halter_banco", ThemeMode.DARK, 2f)

    // B3, lote 3.

    @Test
    fun `supino inclinado - claro, fonte 1_0`() = check("supino_inclinado_halteres", ThemeMode.LIGHT, 1f)

    @Test
    fun `supino inclinado - escuro, fonte 2_0`() = check("supino_inclinado_halteres", ThemeMode.DARK, 2f)

    @Test
    fun `desenvolvimento sentado - claro, fonte 1_0`() = check("desenvolvimento_sentado_halteres", ThemeMode.LIGHT, 1f)

    @Test
    fun `desenvolvimento sentado - escuro, fonte 2_0`() = check("desenvolvimento_sentado_halteres", ThemeMode.DARK, 2f)

    @Test
    fun `agachamento goblet - claro, fonte 1_0`() = check("agachamento_goblet_kettlebell", ThemeMode.LIGHT, 1f)

    @Test
    fun `agachamento goblet - escuro, fonte 2_0`() = check("agachamento_goblet_kettlebell", ThemeMode.DARK, 2f)

    // B3, lote 4.

    @Test
    fun `elevacao de joelhos - claro, fonte 1_0`() = check("elevacao_joelhos_pendurado_espaldar", ThemeMode.LIGHT, 1f)

    @Test
    fun `elevacao de joelhos - escuro, fonte 2_0`() = check("elevacao_joelhos_pendurado_espaldar", ThemeMode.DARK, 2f)

    @Test
    fun `panturrilha unilateral - claro, fonte 1_0`() = check("panturrilha_unilateral_halter", ThemeMode.LIGHT, 1f)

    @Test
    fun `panturrilha unilateral - escuro, fonte 2_0`() = check("panturrilha_unilateral_halter", ThemeMode.DARK, 2f)

    @Test
    fun `roda abdominal - claro, fonte 1_0`() = check("roda_abdominal", ThemeMode.LIGHT, 1f)

    @Test
    fun `roda abdominal - escuro, fonte 2_0`() = check("roda_abdominal", ThemeMode.DARK, 2f)

    // B3, lote 5.

    @Test
    fun `flexora sentada - claro, fonte 1_0`() = check("flexora_sentada", ThemeMode.LIGHT, 1f)

    @Test
    fun `flexora sentada - escuro, fonte 2_0`() = check("flexora_sentada", ThemeMode.DARK, 2f)

    @Test
    fun `puxada frontal - claro, fonte 1_0`() = check("puxada_frontal", ThemeMode.LIGHT, 1f)

    @Test
    fun `puxada frontal - escuro, fonte 2_0`() = check("puxada_frontal", ThemeMode.DARK, 2f)

    @Test
    fun `remada baixa - claro, fonte 1_0`() = check("remada_baixa_sentada", ThemeMode.LIGHT, 1f)

    @Test
    fun `remada baixa - escuro, fonte 2_0`() = check("remada_baixa_sentada", ThemeMode.DARK, 2f)

    // B3, lote 6.

    @Test
    fun `crucifixo invertido - claro, fonte 1_0`() = check("crucifixo_invertido_halteres", ThemeMode.LIGHT, 1f)

    @Test
    fun `crucifixo invertido - escuro, fonte 2_0`() = check("crucifixo_invertido_halteres", ThemeMode.DARK, 2f)

    @Test
    fun `abdutora - claro, fonte 1_0`() = check("abdutora", ThemeMode.LIGHT, 1f)

    @Test
    fun `abdutora - escuro, fonte 2_0`() = check("abdutora", ThemeMode.DARK, 2f)

    @Test
    fun `todo exercicio do catalogo tem conteudo renderizavel`() {
        // Um por teste (uma composição por teste): os quatro do portão 2 e os dos lotes.
        assertEquals(
            setOf(
                "supino_reto_halteres", "levantamento_terra_romeno_halteres", "elevacao_lateral", "cadeira_extensora",
                "rosca_direta", "rosca_martelo", "rosca_alternada",
                "supino_halteres_pegada_neutra", "triceps_testa_halteres", "triceps_frances_halter",
                "remada_unilateral_banco", "agachamento_bulgaro_halteres", "elevacao_quadril_halter_banco",
                "supino_inclinado_halteres", "desenvolvimento_sentado_halteres", "agachamento_goblet_kettlebell",
                "elevacao_joelhos_pendurado_espaldar", "panturrilha_unilateral_halter", "roda_abdominal",
                "flexora_sentada", "puxada_frontal", "remada_baixa_sentada",
                "crucifixo_invertido_halteres", "abdutora",
            ),
            GuideCatalog.entries.map { it.key }.toSet(),
        )
    }
}
