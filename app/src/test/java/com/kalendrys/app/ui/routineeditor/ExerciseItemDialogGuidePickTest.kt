package com.kalendrys.app.ui.routineeditor

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.R
import com.kalendrys.app.domain.ExerciseFields
import com.kalendrys.app.domain.guide.GuideCatalog
import com.kalendrys.app.domain.guide.GuideMatch
import com.kalendrys.app.ui.theme.KalendrysTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A escolha do guia ilustrado no diálogo do exercício (v1.13.0, ADR-0005 14.15, B4): a linha "Guia ilustrado"
 * mostra o estado (as quatro linhas da tabela de casamento) e o automático acompanha o nome digitado;
 * confirmar sem abrir a lista devolve a chave que havia, a desconhecida inclusive; a lista tem "Automático",
 * "Sem ilustração" e as entradas em ordem alfabética, com busca; escolher uma entrada com o nome vazio
 * preenche o nome; leitor de tela e 48dp; a escolha sobrevive a girar; 320dp com fonte 2.0 sem nada cortado.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExerciseItemDialogGuidePickTest {

    @get:Rule
    val compose = createComposeRule()

    private var confirmed: ExerciseFields? = null

    private val content = { initial: ExerciseFields? ->
        @androidx.compose.runtime.Composable {
            KalendrysTheme {
                ExerciseItemDialog(
                    initial = initial,
                    stateKey = "guide-pick",
                    titleRes = R.string.exercise_add_title,
                    offerSaveForReuse = false,
                    onConfirm = { fields, _ -> confirmed = fields },
                    onDismiss = {},
                )
            }
        }
    }

    private fun show(initial: ExerciseFields?, restorer: StateRestorationTester? = null) {
        if (restorer != null) restorer.setContent(content(initial)) else compose.setContent(content(initial))
        compose.waitForIdle()
    }

    private fun exists(tag: String) = compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun rowDescription(): String =
        compose.onNodeWithTag("guide_pick_row").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString()

    private fun nameField() = compose.onNode(hasSetTextAction() and hasText("Exercício"))

    private fun save() = compose.onNode(hasText("Salvar") and hasClickAction()).performClick()

    /** Uma opção da lista (preguiçosa): rola a lista até ela antes. */
    private fun option(tag: String): androidx.compose.ui.test.SemanticsNodeInteraction {
        compose.onNodeWithTag("guide_picker_list").performScrollToNode(hasTestTag(tag))
        return compose.onNodeWithTag(tag)
    }

    private fun openList() {
        compose.onNodeWithTag("guide_pick_row").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(5_000) { exists("guide_picker") }
    }

    @Test
    fun `estado - automatico com entrada e sem, escolhido, sem ilustracao e chave desconhecida`() {
        show(ExerciseFields("Cadeira extensora", 3, 12))
        assertEquals("Guia ilustrado, Automático: Cadeira extensora", rowDescription())
        // O automático acompanha o nome enquanto ele é digitado.
        nameField().performTextReplacement("Cadeira extensora do clube")
        compose.waitForIdle()
        assertEquals("Guia ilustrado, Automático: nenhum encontrado", rowDescription())
    }

    @Test
    fun `estado - escolhido mostra o nome da entrada, reservado e desconhecida`() {
        show(ExerciseFields("Minha extensora", 3, 12, catalogKey = "cadeira_extensora"))
        assertEquals("Guia ilustrado, Cadeira extensora", rowDescription())
    }

    @Test
    fun `estado - sem ilustracao`() {
        show(ExerciseFields("Cadeira extensora", 3, 12, catalogKey = GuideMatch.NO_ILLUSTRATION))
        assertEquals("Guia ilustrado, Sem ilustração", rowDescription())
    }

    @Test
    fun `confirmar sem abrir a lista devolve a chave desconhecida que o exercicio tinha`() {
        show(ExerciseFields("Agachamento sumo", 3, 10, catalogKey = "agachamento_sumo"))
        assertEquals("Guia ilustrado, Sem ilustração (guia indisponível nesta versão)", rowDescription())
        compose.onNode(hasSetTextAction() and hasText("10")).performTextReplacement("12")
        save()
        assertEquals("agachamento_sumo", confirmed?.catalogKey)
        assertEquals(12, confirmed?.reps)
    }

    @Test
    fun `a lista - Automatico, Sem ilustracao e as entradas em ordem alfabetica, com busca`() {
        show(ExerciseFields("Supino", 3, 10))
        openList()
        val tags = compose.onAllNodes(hasTestTag("guide_picker")).fetchSemanticsNodes().isNotEmpty()
        assertTrue(tags)
        val names = GuideCatalog.entries.map { it.name }.sortedBy { GuideMatch.normalize(it) }
        // A ordem da lista: os dois fixos e as entradas por nome normalizado.
        val shown = compose.onAllNodes(hasTestTag("guide_option_auto") or hasTestTag("guide_option_none") or hasTestOptionEntry(), useUnmergedTree = false)
            .fetchSemanticsNodes().map { node -> node.config.getOrNull(SemanticsProperties.Text)?.joinToString().orEmpty() }
        // A lista é preguiçosa: confere a parte composta, que começa pelo topo.
        val expected = listOf("Automático (pelo nome)", "Sem ilustração") + names
        assertTrue("poucas opções compostas: $shown", shown.size >= 6)
        assertEquals(expected.take(shown.size), shown)

        // A busca com a mesma normalização, por trecho.
        compose.onNodeWithTag("guide_picker_search").performTextReplacement("ROSCA")
        compose.waitForIdle()
        assertTrue(exists("guide_option_rosca_direta"))
        assertTrue(exists("guide_option_rosca_martelo"))
        assertTrue(!exists("guide_option_cadeira_extensora"))
        assertTrue("os dois fixos ficam", exists("guide_option_auto") && exists("guide_option_none"))
        compose.onNodeWithTag("guide_picker_search").performTextReplacement("elevação")
        compose.waitForIdle()
        assertTrue(exists("guide_option_elevacao_lateral"))
        compose.onNodeWithTag("guide_picker_search").performTextReplacement("zzz")
        compose.waitForIdle()
        assertTrue(exists("guide_picker_empty"))
    }

    private fun hasTestOptionEntry() = androidx.compose.ui.test.SemanticsMatcher("opção de entrada") { node ->
        val tag = node.config.getOrNull(SemanticsProperties.TestTag).orEmpty()
        tag.startsWith("guide_option_") && tag != "guide_option_auto" && tag != "guide_option_none"
    }

    @Test
    fun `escolher uma entrada fecha a lista e devolve a chave - o nome escrito nao muda`() {
        show(ExerciseFields("Minha rosca", 3, 10))
        openList()
        option("guide_option_rosca_martelo").performClick()
        compose.waitUntil(5_000) { !exists("guide_picker") }
        assertEquals("Guia ilustrado, Rosca martelo", rowDescription())
        save()
        assertEquals("rosca_martelo", confirmed?.catalogKey)
        assertEquals("Minha rosca", confirmed?.name)
    }

    @Test
    fun `com o nome vazio, escolher uma entrada preenche o nome - Sem ilustracao e Automatico nao`() {
        show(null)
        openList()
        compose.onNodeWithTag("guide_option_none").performClick()
        compose.waitUntil(5_000) { !exists("guide_picker") }
        assertTrue("sem ilustração não preenche", compose.onAllNodes(hasSetTextAction() and hasText("Sem ilustração")).fetchSemanticsNodes().isEmpty())
        openList()
        option("guide_option_cadeira_extensora").performClick()
        compose.waitUntil(5_000) { !exists("guide_picker") }
        save()
        assertEquals("Cadeira extensora", confirmed?.name)
        assertEquals("cadeira_extensora", confirmed?.catalogKey)
    }

    @Test
    fun `escolher Automatico volta a chave nula, e o voltar fecha so a lista sem mudar nada`() {
        show(ExerciseFields("Minha extensora", 3, 12, catalogKey = "cadeira_extensora"))
        openList()
        compose.onNodeWithTag("guide_picker_back").performClick()
        compose.waitUntil(5_000) { !exists("guide_picker") }
        assertTrue("o diálogo do exercício continua", exists("guide_pick_row"))
        assertEquals("Guia ilustrado, Cadeira extensora", rowDescription())
        openList()
        compose.onNodeWithTag("guide_option_auto").performClick()
        compose.waitUntil(5_000) { !exists("guide_picker") }
        save()
        assertEquals(null, confirmed?.catalogKey)
    }

    @Test
    fun `leitor - a linha e um no com a acao e 48dp, e cada opcao e de escolha unica com o estado selecionado`() {
        show(ExerciseFields("Minha extensora", 3, 12, catalogKey = "cadeira_extensora"))
        val row = compose.onNodeWithTag("guide_pick_row").fetchSemanticsNode()
        assertEquals("Escolher guia ilustrado", row.config[SemanticsActions.OnClick].label)
        // Sem recorte: a linha pode estar parcialmente fora da área visível do diálogo, que rola.
        val height = compose.onNodeWithTag("guide_pick_row").getUnclippedBoundsInRoot().let { it.bottom - it.top }
        assertTrue("a linha tem 48dp ($height)", height >= 48.dp)
        openList()
        val selected = option("guide_option_cadeira_extensora").fetchSemanticsNode().config
        assertEquals(true, selected.getOrNull(SemanticsProperties.Selected))
        assertEquals(androidx.compose.ui.semantics.Role.RadioButton, selected.getOrNull(SemanticsProperties.Role))
        assertEquals(false, compose.onNodeWithTag("guide_option_auto").fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected))
        // O-b (14.26): o título do painel para o leitor.
        assertEquals(
            "Guia ilustrado",
            compose.onNodeWithTag("guide_picker", useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.PaneTitle),
        )
        assertTrue(
            "o título é cabeçalho",
            compose.onAllNodes(hasText("Guia ilustrado")).fetchSemanticsNodes().any { it.config.getOrNull(SemanticsProperties.Heading) != null },
        )
    }

    @Test
    fun `a escolha sobrevive a girar a tela`() {
        val restorer = StateRestorationTester(compose)
        show(ExerciseFields("Minha rosca", 3, 10), restorer)
        openList()
        option("guide_option_rosca_direta").performClick()
        compose.waitUntil(5_000) { !exists("guide_picker") }

        restorer.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertEquals("Guia ilustrado, Rosca direta", rowDescription())
        save()
        assertEquals("rosca_direta", confirmed?.catalogKey)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-port")
    fun `320dp com fonte 2_0 - opcoes com 48dp e o nome inteiro, a linha inteira`() {
        RuntimeEnvironment.setFontScale(2f)
        try {
            show(ExerciseFields("Supino com halteres pegada neutra do clube", 3, 10, catalogKey = "supino_halteres_pegada_neutra"))
            val row = compose.onNodeWithTag("guide_pick_state", useUnmergedTree = true).performScrollTo().fetchSemanticsNode()
            val layout = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            row.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layout)
            assertTrue("estado da linha cortado", !layout.single().hasVisualOverflow)
            openList()
            val optionNode = option("guide_option_supino_halteres_pegada_neutra").fetchSemanticsNode()
            assertTrue("opção com menos de 48dp", optionNode.boundsInRoot.height >= 48 * compose.density.density - 0.5f)
            val text = compose.onAllNodes(hasText("Supino com halteres pegada neutra"), useUnmergedTree = true).fetchSemanticsNodes()
                .first { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null }
            val optionLayout = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            text.config[SemanticsActions.GetTextLayoutResult].action?.invoke(optionLayout)
            assertTrue("nome da opção cortado", !optionLayout.single().hasVisualOverflow)
        } finally {
            RuntimeEnvironment.setFontScale(1f)
        }
    }
}
