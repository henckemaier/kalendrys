package com.kalendrys.app.ui.workout

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.data.settings.ThemeMode
import com.kalendrys.app.ui.theme.KalendrysTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.performSemanticsAction
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A tabela de séries do modo treino por páginas (v1.13.0, ADR-0005 14.2 e 14.4): toques e limites, o
 * editar do peso, a leitura do leitor de tela e o layout em 320dp com fonte 2.0 e em 360dp, claro e escuro.
 */
@RunWith(AndroidJUnit4::class)
// Sem qualificador de tela na classe: com "w411dp-h891dp-port" a janela do diálogo de editar não fica ociosa
// no Robolectric. Cada teste de layout diz a sua tela.
@Config(sdk = [34])
class WorkoutSetTableTest {

    @get:Rule
    val compose = createComposeRule()

    private val events = mutableListOf<String>()
    private val rows = mutableStateOf(emptyList<SetRowState>())

    private fun row(number: Int, reps: Int = 10, load: String? = "20 kg", status: SetStatus = SetStatus.PENDING, canToggle: Boolean = false) =
        SetRowState(number, reps, load, status, canToggle)

    /** Três feitas/da vez/por fazer padrão: 1 feita (desmarca), 2 da vez (marca), 3 e 4 por fazer. */
    private val standard = listOf(
        row(1, status = SetStatus.DONE, canToggle = true),
        row(2, status = SetStatus.CURRENT, canToggle = true),
        row(3),
        row(4),
    )

    /**
     * Mostra a tabela. Com [applySteps], os toques de menos/mais mudam as linhas (como a tela faria), para
     * conferir que o valor mostrado e lido muda.
     */
    private fun show(
        initial: List<SetRowState> = standard,
        theme: ThemeMode = ThemeMode.LIGHT,
        fontScale: Float = 1f,
        applySteps: Boolean = false,
    ) {
        rows.value = initial
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                KalendrysTheme(themeMode = theme) {
                    Surface {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                            WorkoutSetTable(
                                exerciseName = "Supino reto",
                                totalSets = 4,
                                rows = rows.value,
                                onRepsStep = { n, d ->
                                    events += "reps $n $d"
                                    if (applySteps) rows.value = rows.value.map { if (it.number == n) it.copy(reps = it.reps + d) else it }
                                },
                                onLoadStep = { n, d -> events += "load $n $d" },
                                onLoadEdit = { n, t -> events += "edit $n [$t]" },
                                onToggle = { n -> events += "toggle $n" },
                                testTagPrefix = "workout_set_7",
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun node(suffix: String) = compose.onNodeWithTag("workout_set_7_$suffix", useUnmergedTree = true)

    private fun bounds(suffix: String): Rect = node(suffix).fetchSemanticsNode().boundsInRoot

    private fun fieldText(suffix: String) = node(suffix).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun description(suffix: String) =
        node(suffix).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()

    // --- Toques ---

    @Test
    fun `menos e mais chamam com o numero e o delta, o Feito da vez e o da ultima feita chamam`() {
        show()
        node("2_reps_minus").performClick()
        node("2_reps_plus").performClick()
        node("3_load_minus").performClick()
        node("3_load_plus").performClick()
        node("1_reps_plus").performClick() // feita: correção
        node("2").performClick()
        node("1").performClick()
        assertEquals(listOf("reps 2 -1", "reps 2 1", "load 3 -1", "load 3 1", "reps 1 1", "toggle 2", "toggle 1"), events)
    }

    @Test
    fun `Feito por fazer fica desligado e nao chama`() {
        show(listOf(row(1, status = SetStatus.DONE, canToggle = false), row(2, status = SetStatus.CURRENT, canToggle = true), row(3)))
        node("3").assertIsNotEnabled().performClick()
        node("1").assertIsNotEnabled().performClick()
        node("2").assertIsEnabled()
        assertTrue(events.isEmpty())
    }

    @Test
    fun `limites - repeticoes 1 e 999, peso 0 e 999`() {
        show(listOf(row(1, reps = 1, load = "0 kg", status = SetStatus.CURRENT, canToggle = true), row(2, reps = 999, load = "999kg")))
        node("1_reps_minus").assertIsNotEnabled().performClick()
        node("1_reps_plus").assertIsEnabled()
        node("1_load_minus").assertIsNotEnabled().performClick()
        node("1_load_plus").assertIsEnabled()
        node("2_reps_plus").assertIsNotEnabled().performClick()
        node("2_reps_minus").assertIsEnabled()
        node("2_load_plus").assertIsNotEnabled().performClick()
        node("2_load_minus").assertIsEnabled()
        // Nem segurando.
        for (suffix in listOf("1_reps_minus", "1_load_minus", "2_reps_plus", "2_load_plus")) hold(suffix, 900)
        assertTrue(events.toString(), events.isEmpty())
    }

    /** Segura o botão por [ms] e solta. */
    private fun hold(suffix: String, ms: Long) {
        node(suffix).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(ms)
        node(suffix).performTouchInput { up() }
        compose.waitForIdle()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `teclado - Tab chega em cada menos e mais da linha, e Enter ou Espaco da um passo (14_13, reteste)`() {
        show()
        fun focused(suffix: String) = node(suffix).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true

        node("2_reps_minus").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        assertTrue("o menos recebe foco de teclado", focused("2_reps_minus"))
        node("2_reps_minus").performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        assertEquals(listOf("reps 2 -1"), events)

        // Tab passa pelos outros três botões da linha, na ordem.
        for (suffix in listOf("2_reps_plus", "2_load_minus", "2_load_plus")) {
            node("2_reps_minus").performKeyInput { pressKey(Key.Tab) }
            compose.waitForIdle()
            assertTrue("Tab não chegou em $suffix", focused(suffix))
        }
        node("2_load_plus").performKeyInput { pressKey(Key.Spacebar) }
        compose.waitForIdle()
        assertEquals(listOf("reps 2 -1", "load 2 1"), events)
    }

    @Test
    fun `segurar o mais repete o passo, um toque e um passo so`() {
        show()
        node("2_reps_plus").performClick()
        assertEquals(listOf("reps 2 1"), events)
        events.clear()
        // Começa em 400 ms e repete a cada 100 ms: 400, 500, 600 e 700 em 750 ms.
        hold("2_load_plus", 750)
        assertEquals(listOf("load 2 1", "load 2 1", "load 2 1", "load 2 1"), events)
        events.clear()
        // Soltar antes de 400 ms: um passo.
        hold("2_reps_minus", 300)
        assertEquals(listOf("reps 2 -1"), events)
    }

    @Test
    fun `segurar para no limite`() {
        show(listOf(row(1, reps = 997, status = SetStatus.CURRENT, canToggle = true)), applySteps = true)
        hold("1_reps_plus", 1_500)
        assertEquals(listOf("reps 1 1", "reps 1 1"), events)
        node("1_reps").assertTextEquals("999")
        node("1_reps_plus").assertIsNotEnabled()
    }

    // --- Peso: editar ---

    @Test
    fun `peso nao numerico, sem peso e acima de 999 mostram o texto e Editar, sem menos e mais`() {
        show(listOf(row(1, load = "corporal"), row(2, load = null), row(3, load = "  "), row(4, load = "1500 kg")))
        for ((n, shown) in listOf(1 to "corporal", 2 to "Sem peso", 3 to "Sem peso", 4 to "1500 kg")) {
            node("${n}_load").assertTextEquals(shown)
            node("${n}_load_edit").assertIsEnabled()
            assertTrue(compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, "workout_set_7_${n}_load_minus")).fetchSemanticsNodes().isEmpty())
            assertTrue(compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, "workout_set_7_${n}_load_plus")).fetchSemanticsNodes().isEmpty())
        }
    }

    @Test
    fun `editar abre o dialogo preenchido e devolve o texto digitado`() {
        show(listOf(row(1, load = "corporal", status = SetStatus.CURRENT, canToggle = true)))
        node("1_load_edit").performClick()
        compose.waitForIdle()
        assertEquals("corporal", fieldText("1_load_field"))
        node("1_load_field").performTextClearance()
        node("1_load_field").performTextInput("banda vermelha")
        node("1_load_save").performClick()
        compose.waitForIdle()
        assertEquals(listOf("edit 1 [banda vermelha]"), events)
        assertTrue("o diálogo fecha", compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, "workout_set_7_1_load_field")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `editar em branco devolve vazio`() {
        show(listOf(row(1, load = null, status = SetStatus.CURRENT, canToggle = true)))
        node("1_load_edit").performClick()
        compose.waitForIdle()
        assertEquals("", fieldText("1_load_field"))
        node("1_load_field").performTextInput("   ")
        node("1_load_save").performClick()
        compose.waitForIdle()
        assertEquals(listOf("edit 1 []"), events)
    }

    // --- Editar pesos (ADR-0005 14.34) ---

    @Test
    fun `Editar pesos existe com peso numerico e com nao numerico, e o leitor diz de qual exercicio`() {
        show()
        assertEquals("Editar pesos de Supino reto", description("edit_loads"))
        node("edit_loads").assertHasClickAction()
        rows.value = listOf(row(1, load = "corporal", status = SetStatus.CURRENT, canToggle = true), row(2, load = null))
        compose.waitForIdle()
        node("edit_loads").assertHasClickAction()
    }

    @Test
    fun `o dialogo mostra um campo por serie com o peso atual, titulo e rotulos`() {
        show(listOf(row(1, load = "22 kg", status = SetStatus.DONE, canToggle = true), row(2, load = "21 kg", status = SetStatus.CURRENT, canToggle = true), row(3, load = null), row(4, load = "corporal")))
        node("edit_loads").performClick()
        compose.waitForIdle()
        assertEquals(listOf("22 kg", "21 kg", "", "corporal"), (1..4).map { fieldText("${it}_loads_field") })
        assertTrue(compose.onAllNodes(hasText("Pesos de Supino reto")).fetchSemanticsNodes().isNotEmpty())
        for (n in 1..4) assertTrue("rótulo Série $n", compose.onAllNodes(hasText("Série $n"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `L1 - os dois dialogos de peso anunciam o titulo como paneTitle`() {
        fun panes(title: String) = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title), useUnmergedTree = true)
            .fetchSemanticsNodes().size
        show(listOf(row(1, load = "corporal", status = SetStatus.CURRENT, canToggle = true), row(2, load = "20 kg")))
        node("edit_loads").performClick()
        compose.waitForIdle()
        assertEquals("Editar pesos: paneTitle = o título", 1, panes("Pesos de Supino reto"))
        node("loads_cancel").performClick()
        compose.waitForIdle()
        assertEquals("fechado, sem painel", 0, panes("Pesos de Supino reto"))
        node("1_load_edit").performClick()
        compose.waitForIdle()
        assertEquals("peso de uma série: paneTitle = o título", 1, panes("Peso da série 1"))
    }

    @Test
    fun `salvar aplica so o que mudou - 22,5 kg numa, em branco noutra`() {
        show()
        node("edit_loads").performClick()
        compose.waitForIdle()
        node("2_loads_field").performTextClearance()
        node("2_loads_field").performTextInput("22,5 kg")
        node("4_loads_field").performTextClearance()
        node("loads_save").performClick()
        compose.waitForIdle()
        assertEquals(listOf("edit 2 [22,5 kg]", "edit 4 []"), events)
        assertTrue("o diálogo fecha", compose.onAllNodes(hasTestTag("workout_set_7_1_loads_field")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `cancelar nao muda nada e salvar sem mudar nao grava nada`() {
        show()
        node("edit_loads").performClick()
        compose.waitForIdle()
        node("1_loads_field").performTextInput("9")
        node("loads_cancel").performClick()
        compose.waitForIdle()
        node("edit_loads").performClick()
        compose.waitForIdle()
        assertEquals("cancelar não guardou o digitado", "20 kg", fieldText("1_loads_field"))
        node("loads_save").performClick()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `22,5 kg e numerico - a linha mostra o numero com menos e mais`() {
        assertTrue(com.kalendrys.app.domain.WeightText.isNumeric("22,5 kg"))
        assertEquals("23,5 kg", com.kalendrys.app.domain.WeightText.step("22,5 kg", +1))
        show(listOf(row(1, load = "22,5 kg", status = SetStatus.CURRENT, canToggle = true)))
        node("1_load_minus").assertIsEnabled()
        node("1_load_plus").assertIsEnabled()
        assertTrue(compose.onAllNodes(hasTestTag("workout_set_7_1_load_edit")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `o digitado no dialogo sobrevive a girar`() {
        val restorer = StateRestorationTester(compose)
        rows.value = standard
        restorer.setContent {
            KalendrysTheme(themeMode = ThemeMode.LIGHT) {
                Surface {
                    WorkoutSetTable(
                        exerciseName = "Supino reto", totalSets = 4, rows = rows.value,
                        onRepsStep = { _, _ -> }, onLoadStep = { _, _ -> }, onLoadEdit = { n, t -> events += "edit $n [$t]" },
                        onToggle = {}, testTagPrefix = "workout_set_7",
                    )
                }
            }
        }
        node("edit_loads").performClick()
        compose.waitForIdle()
        node("3_loads_field").performTextClearance()
        node("3_loads_field").performTextInput("corporal")
        restorer.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertEquals("corporal", fieldText("3_loads_field"))
        node("loads_save").performClick()
        compose.waitForIdle()
        assertEquals(listOf("edit 3 [corporal]"), events)
    }

    @Test
    fun `o numero do peso nao e tocavel`() {
        show()
        assertEquals(null, node("2_load").fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick))
        node("2_load").performClick()
        compose.waitForIdle()
        assertTrue(events.toString(), events.isEmpty())
        assertTrue("sem diálogo", compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, "workout_set_7_2_load_field")).fetchSemanticsNodes().isEmpty())
    }

    // --- Leitor de tela ---

    @Test
    fun `menos e mais dizem o que fazem e o Feito e caixa de selecao com a serie e o estado`() {
        show(listOf(row(1, status = SetStatus.DONE, canToggle = true), row(2, reps = 1, load = null, status = SetStatus.CURRENT, canToggle = true), row(3, load = "corporal")))
        assertEquals("Diminuir repetições da série 1", description("1_reps_minus"))
        assertEquals("Aumentar repetições da série 1", description("1_reps_plus"))
        assertEquals("Diminuir peso da série 1", description("1_load_minus"))
        assertEquals("Aumentar peso da série 1", description("1_load_plus"))
        assertEquals("Editar peso da série 3", description("3_load_edit"))
        // Os valores com o que são e de qual série.
        assertEquals("Repetições da série 1: 10", description("1_reps"))
        assertEquals("Peso da série 1: 20 kg", description("1_load"))
        assertEquals("Peso da série 2: sem peso", description("2_load"))
        assertEquals("Peso da série 3: corporal", description("3_load"))
        // Os botões são botões, e o desligado é dito desligado.
        assertEquals(Role.Button, node("1_reps_minus").fetchSemanticsNode().config[SemanticsProperties.Role])
        assertTrue(node("2_reps_minus").fetchSemanticsNode().config.contains(SemanticsProperties.Disabled))
        assertFalse(node("1_reps_minus").fetchSemanticsNode().config.contains(SemanticsProperties.Disabled))

        val done = node("1").fetchSemanticsNode().config
        assertEquals(Role.Checkbox, done[SemanticsProperties.Role])
        assertEquals("Supino reto, série 1 de 4, 10 repetições, 20 kg", done[SemanticsProperties.ContentDescription].joinToString())
        assertEquals("feita", done[SemanticsProperties.StateDescription])
        // Sem peso: sem a parte do peso; plural de uma repetição.
        val current = node("2").fetchSemanticsNode().config
        assertEquals("Supino reto, série 2 de 4, 1 repetição", current[SemanticsProperties.ContentDescription].joinToString())
        assertEquals("não feita", current[SemanticsProperties.StateDescription])
    }

    private fun state(suffix: String) = node(suffix).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    @Test
    fun `o valor e o estado dos botoes e muda depois do toque, sem regiao viva`() {
        show(applySteps = true)
        assertTrue(
            "nenhuma região viva na tabela",
            compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(),
        )
        assertEquals("Repetições da série 2: 10", description("2_reps"))
        assertEquals("10 repetições", state("2_reps_plus"))
        assertEquals("10 repetições", state("2_reps_minus"))
        assertEquals("20 kg", state("2_load_plus"))
        assertEquals("20 kg", state("2_load_minus"))
        node("2_reps_plus").performClick()
        compose.waitForIdle()
        node("2_reps").assertTextEquals("11")
        assertEquals("Repetições da série 2: 11", description("2_reps"))
        assertEquals("11 repetições", state("2_reps_plus"))
        assertEquals("11 repetições", state("2_reps_minus"))
        // E o Feito já descreve o valor novo.
        assertEquals("Supino reto, série 2 de 4, 11 repetições, 20 kg", description("2"))
    }

    // --- Layout ---
    // Os testes de layout medem texto com fonte de verdade (desenho nativo do Robolectric; no padrão a largura
    // do texto é 0).

    /** Linhas com pesos de larguras diferentes, uma não numérica, e a série da vez. */
    private val layoutRows = listOf(
        row(1, reps = 12, load = "12,5 kg", status = SetStatus.DONE, canToggle = true),
        row(2, reps = 10, load = "102,5 kg", status = SetStatus.CURRENT, canToggle = true),
        row(3, reps = 100, load = "corporal"),
        row(4, reps = 8, load = null),
    )

    private fun checkLayout(theme: ThemeMode, fontScale: Float, rows: List<SetRowState> = layoutRows): Boolean {
        show(rows, theme, fontScale)
        val rootWidth = compose.onRoot().fetchSemanticsNode().size.width
        val nodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes()
        // Número (4), repetições (4) e peso (4), mais o cabeçalho ou as legendas.
        assertTrue("textos medidos: ${nodes.size}", nodes.size >= 16)
        nodes.forEach { n ->
            val results = mutableListOf<TextLayoutResult>()
            n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
            val layout = results.single()
            val label = layout.layoutInput.text.text
            assertFalse("texto cortado na altura: $label", layout.didOverflowHeight)
            assertTrue("texto com reticências: $label", (0 until layout.lineCount).none { layout.isLineEllipsized(it) })
            assertTrue("texto fora da largura: $label", n.positionInRoot.x >= 0f && n.positionInRoot.x + n.size.width <= rootWidth + 1)
            assertTrue("texto sem largura: $label", layout.size.width > 0)
            for (line in 0 until layout.lineCount - 1) {
                val end = layout.getLineEnd(line)
                assertTrue("palavra quebrada no meio: $label", label[end - 1].isWhitespace() || label.getOrNull(end)?.isWhitespace() == true)
            }
        }
        // Nenhum botão fora da largura, todos com 48dp de toque.
        val px48 = with(compose.density) { 48.dp.toPx() } - 1f
        for (n in 1..4) {
            for (suffix in listOf("${n}_reps_minus", "${n}_reps_plus", "$n")) {
                val b = bounds(suffix)
                assertTrue("$suffix fora da largura: $b", b.left >= 0f && b.right <= rootWidth + 1)
                // O tamanho do nó, não o recorte da tela (a última linha pode ficar abaixo, para rolar).
                val size = node(suffix).fetchSemanticsNode().size
                assertTrue("$suffix menor que 48dp: $size", size.width >= px48 && size.height >= px48)
            }
        }
        // "Editar pesos" (14.34) em toda forma da tabela: inteiro na largura e com 48dp de altura.
        val edit = node("edit_loads").fetchSemanticsNode()
        assertTrue("Editar pesos fora da largura: ${edit.boundsInRoot}", edit.boundsInRoot.left >= 0f && edit.boundsInRoot.right <= rootWidth + 1)
        assertTrue("Editar pesos menor que 48dp: ${edit.size}", edit.size.height >= px48)
        // O Feito da série da vez à vista, com 48dp de toque.
        node("2").assertIsDisplayed()
        // Repetições e peso na mesma linha ou o peso embaixo; o Feito ao lado, centrado na linha.
        val reps = bounds("2_reps_minus")
        val load = bounds("2_load_minus")
        val stacked = load.top >= reps.bottom - 1
        if (!stacked) assertTrue("lado a lado: peso à direita das repetições", load.left >= reps.right - 1)
        val row = bounds("2_row")
        val done = bounds("2")
        assertTrue("Feito à direita", done.left >= maxOf(reps.right, load.right) - 1)
        assertEquals("Feito centrado na linha", row.center.y, done.center.y, 2f)
        // Em duas linhas sem cabeçalho e com as legendas; numa linha, o cabeçalho.
        val texts = nodes.map { n ->
            val results = mutableListOf<TextLayoutResult>()
            n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
            results.single().layoutInput.text.text
        }
        assertEquals("cabeçalho só numa linha", !stacked, "SÉRIE" in texts)
        assertEquals("legendas só em duas linhas", stacked, "repetições" in texts)
        return stacked
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w320dp-h640dp-port")
    fun `320dp fonte 2_0, claro - repeticoes e peso em duas linhas, nada cortado`() {
        assertTrue("em 320dp com fonte 2.0 quebra em duas linhas", checkLayout(ThemeMode.LIGHT, 2f))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w320dp-h640dp-port")
    fun `320dp fonte 2_0, escuro - repeticoes e peso em duas linhas, nada cortado`() {
        assertTrue("em 320dp com fonte 2.0 quebra em duas linhas", checkLayout(ThemeMode.DARK, 2f))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w360dp-h740dp-port")
    fun `360dp fonte 1_0, claro - nada cortado`() {
        checkLayout(ThemeMode.LIGHT, 1f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w360dp-h740dp-port")
    fun `360dp fonte 1_0, escuro - nada cortado`() {
        checkLayout(ThemeMode.DARK, 1f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w360dp-h740dp-port")
    fun `360dp fonte 1_0, repeticoes de 2 algarismos e 20 kg - uma linha so, unidade embaixo (A2)`() {
        val rows = listOf(
            row(1, reps = 12, load = "20 kg", status = SetStatus.DONE, canToggle = true),
            row(2, reps = 10, load = "20 kg", status = SetStatus.CURRENT, canToggle = true),
            row(3, reps = 10, load = "20 kg"),
            row(4, reps = 10, load = "20 kg"),
        )
        val stacked = checkLayout(ThemeMode.LIGHT, 1f, rows)
        // 360dp: a unidade embaixo (V6).
        // As medidas por coluna (dp), para o Esquadro.
        val d = compose.density.density
        val row = bounds("2_row")
        val repsMinus = bounds("2_reps_minus")
        val repsPlus = bounds("2_reps_plus")
        val loadMinus = bounds("2_load_minus")
        val loadPlus = bounds("2_load_plus")
        val done = bounds("2")
        println(
            "MEDIDA 360dp: tabela=${row.width / d} numero=${(repsMinus.left - row.left) / d} " +
                "repeticoes=${(repsPlus.right - repsMinus.left) / d} peso=${(loadPlus.right - loadMinus.left) / d} " +
                "feito=${done.width / d} sobra=${(row.right - done.right) / d} duas_linhas=$stacked",
        )
        assertFalse("em 360dp com fonte 1.0, 2 algarismos e '20 kg' cabe numa linha", stacked)
        assertTrue("Feito na mesma linha do -/+", done.top < repsMinus.bottom && repsMinus.top < done.bottom)
        // A unidade embaixo do número, e o peso lido inteiro.
        val number = bounds("2_load_number")
        val unit = bounds("2_load_unit")
        assertTrue("kg embaixo de 20", unit.top >= number.bottom - 1)
        val gap = (row.bottom - unit.bottom) / d
        println("RESPIRO 360dp 20 kg uma linha: unidade_ate_a_borda=${gap}dp")
        assertTrue("a unidade fica >= 4dp acima da borda de baixo: ${gap}dp", gap >= 4f)
        node("2_load_number").assertTextEquals("20")
        node("2_load_unit").assertTextEquals("kg")
        assertEquals("Peso da série 2: 20 kg", description("2_load"))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w360dp-h740dp-port")
    fun `360dp fonte 1_0, repeticoes de 2 algarismos e 22,5 kg - uma linha, o numero avanca sem encostar nos icones (14_35)`() {
        val rows = listOf(
            row(1, reps = 12, load = "22,5 kg", status = SetStatus.DONE, canToggle = true),
            row(2, reps = 10, load = "22,5 kg", status = SetStatus.CURRENT, canToggle = true),
            row(3, reps = 10, load = "22,5 kg"),
            row(4, reps = 10, load = "22,5 kg"),
        )
        assertFalse("em 360dp com fonte 1.0, 2 algarismos e '22,5 kg' cabe numa linha", checkLayout(ThemeMode.LIGHT, 1f, rows))
        // O número inteiro: uma linha, sem reticências nem corte.
        node("2_load_number").assertTextEquals("22,5")
        val results = mutableListOf<TextLayoutResult>()
        node("2_load_number").fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        val text = results.single()
        // Sem encostar nos ícones desenhados do menos e do mais (18dp no meio dos 48dp de toque), e avançando no
        // máximo 8dp sobre cada área de toque.
        val number = node("2_load_number").getUnclippedBoundsInRoot()
        val minus = node("2_load_minus").getUnclippedBoundsInRoot()
        val plus = node("2_load_plus").getUnclippedBoundsInRoot()
        val minusIcon = (minus.left + minus.right) / 2 + 9.dp
        val plusIcon = (plus.left + plus.right) / 2 - 9.dp
        println(
            "MEDIDA 14.35 360dp: numero=${number.right - number.left} celula=${plus.left - minus.right} " +
                "folga_menos=${number.left - minusIcon} folga_mais=${plusIcon - number.right} " +
                "avanco_menos=${minus.right - number.left} avanco_mais=${number.right - plus.left}",
        )
        assertEquals(1, text.lineCount)
        assertFalse("número com reticências", text.isLineEllipsized(0))
        // Inteiro: o nó do número tem a largura do texto todo (a largura natural dele, sem limite).
        val whole = text.multiParagraph.intrinsics.maxIntrinsicWidth
        val shownPx = node("2_load_number").fetchSemanticsNode().size.width
        assertTrue("número cortado: $shownPx < $whole", shownPx >= whole - 1f)
        assertTrue("número encosta no ícone do menos", number.left > minusIcon)
        assertTrue("número encosta no ícone do mais", number.right < plusIcon)
        assertTrue("número passa mais de 8dp sobre o menos", number.left >= minus.right - 8.5.dp)
        assertTrue("número passa mais de 8dp sobre o mais", number.right <= plus.left + 8.5.dp)
        // A unidade embaixo, e o peso lido inteiro.
        assertTrue("kg embaixo de 22,5", bounds("2_load_unit").top >= bounds("2_load_number").bottom - 1)
        assertEquals("Peso da série 2: 22,5 kg", description("2_load"))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp-port")
    fun `411dp fonte 1_0 - tudo numa linha so`() {
        val typical = listOf(
            row(1, reps = 12, load = "20 kg", status = SetStatus.DONE, canToggle = true),
            row(2, reps = 10, load = "22,5 kg", status = SetStatus.CURRENT, canToggle = true),
            row(3, reps = 10, load = "corporal"),
            row(4, reps = 8, load = null),
        )
        assertFalse("em 411dp com fonte 1.0 cabe numa linha", checkLayout(ThemeMode.LIGHT, 1f, typical))
        // A partir de ~380dp a unidade vai ao lado do número (V6).
        val number = bounds("2_load_number")
        val unit = bounds("2_load_unit")
        assertTrue("kg ao lado de 22,5: $number $unit", unit.left >= number.right - 1 && unit.top < number.bottom && number.top < unit.bottom)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w360dp-h740dp-port")
    fun `360dp fonte 1_0, 100 repeticoes e 120 kg - a unidade nao encosta na borda de baixo`() {
        val rows = listOf(
            row(1, reps = 100, load = "120 kg", status = SetStatus.DONE, canToggle = true),
            row(2, reps = 100, load = "120 kg", status = SetStatus.CURRENT, canToggle = true),
        )
        val stacked = checkLayout(ThemeMode.LIGHT, 1f, rows + listOf(row(3, reps = 100, load = "120 kg"), row(4, reps = 100, load = "120 kg")))
        val gap = (bounds("2_row").bottom - bounds("2_load_unit").bottom) / compose.density.density
        println("RESPIRO 360dp 100/120 kg: duas_linhas=$stacked unidade_ate_a_borda=${gap}dp")
        assertTrue("a unidade fica >= 4dp acima da borda de baixo: ${gap}dp", gap >= 4f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w360dp-h740dp-port")
    fun `no limite o botao aparece apagado`() {
        show(listOf(row(1, reps = 1), row(2, reps = 10)))
        fun contrast(suffix: String): Float {
            val pixels = node(suffix).captureToImage().toPixelMap()
            fun lum(x: Int, y: Int) = pixels[x, y].let { 0.299f * it.red + 0.587f * it.green + 0.114f * it.blue }
            val background = lum(1, 1)
            var max = 0f
            for (x in 0 until pixels.width) for (y in 0 until pixels.height) max = maxOf(max, kotlin.math.abs(lum(x, y) - background))
            return max
        }
        val off = contrast("1_reps_minus")
        val on = contrast("2_reps_minus")
        assertTrue("apagado: $off contra $on", off < on * 0.6f)
    }
}
