package com.kalendrys.app.ui.workout

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.R
import com.kalendrys.app.domain.SetValues
import com.kalendrys.app.domain.WeightText
import com.kalendrys.app.ui.theme.KalendrysTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A tabela de séries (v1.13.0, ADR-0005 14.2 e 14.8) com as linhas MUDANDO como na tela: cada toque de menos e
 * mais é aplicado (repetições de 1 a 999; peso pelo [WeightText]) e o editar grava o texto. Cobre pesos em
 * formatos estranhos (quem ganha menos e mais, quem ganha o editar, e qual botão fica desligado), segurar até
 * o limite e voltar a usar o botão depois, e a passagem de um formato para outro pelo editar.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WorkoutSetTableExtrasTest {

    @get:Rule
    val compose = createComposeRule()

    private val events = mutableListOf<String>()
    private val rows = mutableStateOf(emptyList<SetRowState>())

    private fun row(number: Int, reps: Int = 10, load: String? = "20 kg") =
        SetRowState(number, reps, load, SetStatus.CURRENT, canToggle = true)

    private fun change(number: Int, transform: (SetRowState) -> SetRowState) {
        rows.value = rows.value.map { if (it.number == number) transform(it) else it }
    }

    private fun show(initial: List<SetRowState>) {
        rows.value = initial
        compose.setContent {
            KalendrysTheme {
                Surface {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                        WorkoutSetTable(
                            exerciseName = "Supino reto",
                            totalSets = initial.size,
                            rows = rows.value,
                            onRepsStep = { n, d ->
                                events += "reps $n $d"
                                change(n) { it.copy(reps = (it.reps + d).coerceIn(1, SetValues.MAX_REPS)) }
                            },
                            onLoadStep = { n, d ->
                                events += "load $n $d"
                                change(n) { it.copy(load = WeightText.step(it.load, d) ?: it.load) }
                            },
                            onLoadEdit = { n, text ->
                                events += "edit $n [$text]"
                                change(n) { it.copy(load = text.ifEmpty { null }) }
                            },
                            onToggle = { n -> events += "toggle $n" },
                            testTagPrefix = "t",
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun node(suffix: String) = compose.onNodeWithTag("t_$suffix", useUnmergedTree = true)

    private fun exists(suffix: String) =
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, "t_$suffix"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun description(suffix: String) =
        node(suffix).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()

    private fun load(number: Int) = rows.value.first { it.number == number }.load

    private fun hold(suffix: String, ms: Long) {
        node(suffix).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(ms)
        node(suffix).performTouchInput { up() }
        compose.waitForIdle()
    }

    // --- Formatos de peso ---------------------------------------------------------------------------

    @Test
    fun `pesos numericos em formatos estranhos tem menos e mais, com o botao do limite desligado`() {
        // (peso, menos ligado, mais ligado)
        val cases = listOf(
            Triple("0 kg", false, true),
            Triple("0,5 kg", false, true),
            Triple("0,99", false, true),
            Triple("999", true, false),
            Triple("998,5 kg", true, false),
            Triple("999,5 kg", true, false),
            Triple("1000 kg", true, false),
            Triple("05", true, true),
            Triple("  20 kg  ", true, true),
            Triple("12.50lb", true, true),
            Triple("7 quilos", true, true),
        )
        show(cases.mapIndexed { i, case -> row(i + 1, load = case.first) })

        cases.forEachIndexed { i, (text, minus, plus) ->
            val n = i + 1
            assertTrue("[$text] tem menos e mais", exists("${n}_load_minus") && exists("${n}_load_plus"))
            assertFalse("[$text] não tem editar", exists("${n}_load_edit"))
            if (minus) node("${n}_load_minus").assertIsEnabled() else node("${n}_load_minus").assertIsNotEnabled()
            if (plus) node("${n}_load_plus").assertIsEnabled() else node("${n}_load_plus").assertIsNotEnabled()
            assertEquals("o leitor lê o peso como foi escrito, aparado", "Peso da série $n: ${text.trim()}", description("${n}_load"))
        }
    }

    @Test
    fun `pesos que nao sao um numero com uma unidade so ganham o editar, com o texto inteiro`() {
        val texts = listOf("2x10 kg", "20 kg cada", "20-25 kg", "-5", "12,5,5", "1001 kg", "5000", "20 kg.", "２０ kg", "1e3")
        show(texts.mapIndexed { i, text -> row(i + 1, load = text) })

        texts.forEachIndexed { i, text ->
            val n = i + 1
            assertTrue("[$text] tem editar", exists("${n}_load_edit"))
            assertFalse("[$text] não tem menos nem mais", exists("${n}_load_minus") || exists("${n}_load_plus"))
            assertEquals("Peso da série $n: $text", description("${n}_load"))
        }
    }

    @Test
    fun `um toque no desligado nao chama nada`() {
        show(listOf(row(1, reps = 1, load = "0 kg"), row(2, reps = 999, load = "999 kg")))

        node("1_reps_minus").performClick()
        node("1_load_minus").performClick()
        node("2_reps_plus").performClick()
        node("2_load_plus").performClick()
        compose.waitForIdle()

        assertEquals(emptyList<String>(), events)
    }

    // --- Passos aplicados ---------------------------------------------------------------------------

    @Test
    fun `mais e menos no peso decimal guardam virgula, casas e unidade, e o leitor le o valor novo`() {
        show(listOf(row(1, load = "12,5 kg")))

        repeat(3) { node("1_load_plus").performClick() }
        compose.waitForIdle()
        assertEquals("15,5 kg", load(1))
        assertEquals("Peso da série 1: 15,5 kg", description("1_load"))

        repeat(5) { node("1_load_minus").performClick() }
        compose.waitForIdle()
        assertEquals("10,5 kg", load(1))
        assertEquals(List(3) { "load 1 1" } + List(5) { "load 1 -1" }, events)
    }

    @Test
    fun `segurar o menos do peso para no zero, e depois de subir o menos volta a funcionar`() {
        show(listOf(row(1, load = "3 kg")))

        // Começa em 400 ms e repete a cada 100 ms: 3, 2, 1, 0 e para (desligado).
        hold("1_load_minus", 2_000)
        assertEquals("0 kg", load(1))
        assertEquals(List(3) { "load 1 -1" }, events)
        node("1_load_minus").assertIsNotEnabled()

        events.clear()
        node("1_load_plus").performClick()
        node("1_load_plus").performClick()
        compose.waitForIdle()
        assertEquals("2 kg", load(1))
        node("1_load_minus").assertIsEnabled()
        node("1_load_minus").performClick()
        compose.waitForIdle()
        assertEquals("o menos, que tinha desligado com o dedo em cima, responde de novo", "1 kg", load(1))
        assertEquals(listOf("load 1 1", "load 1 1", "load 1 -1"), events)
    }

    @Test
    fun `segurar o mais do peso para em 999, e o menos traz de volta`() {
        show(listOf(row(1, load = "996,5 kg")))

        hold("1_load_plus", 2_000)
        assertEquals("998,5 kg", load(1))
        node("1_load_plus").assertIsNotEnabled()
        node("1_load_minus").assertIsEnabled()

        hold("1_load_minus", 300)
        assertEquals("um toque curto é um passo", "997,5 kg", load(1))
        node("1_load_plus").assertIsEnabled()
    }

    @Test
    fun `segurar o menos das repeticoes para em 1, e segurar o mais em seguida sobe`() {
        show(listOf(row(1, reps = 3)))

        hold("1_reps_minus", 2_000)
        assertEquals(1, rows.value.single().reps)
        assertEquals(List(2) { "reps 1 -1" }, events)
        node("1_reps_minus").assertIsNotEnabled()

        events.clear()
        // 400, 500, 600 e 700 ms em 750 ms: quatro passos.
        hold("1_reps_plus", 750)
        assertEquals(5, rows.value.single().reps)
        assertEquals(List(4) { "reps 1 1" }, events)
        node("1_reps_minus").assertIsEnabled()
    }

    @Test
    fun `segurar numa linha nao mexe nas outras`() {
        show(listOf(row(1, reps = 10, load = "20 kg"), row(2, reps = 10, load = "20 kg")))

        hold("2_load_plus", 650)

        assertEquals("20 kg", load(1))
        assertEquals("23 kg", load(2))
        assertEquals(listOf(10, 10), rows.value.map { it.reps })
    }

    // --- Editar ---------------------------------------------------------------------------------------

    @Test
    fun `editar um peso acima do limite para um numero que cabe troca o editar pelo menos e mais`() {
        show(listOf(row(1, load = "1001 kg")))

        node("1_load_edit").performClick()
        compose.waitForIdle()
        node("1_load_field").performTextClearance()
        node("1_load_field").performTextInput("  999 kg ")
        node("1_load_save").performClick()
        compose.waitForIdle()

        assertEquals("o texto volta aparado", listOf("edit 1 [999 kg]"), events)
        assertEquals("999 kg", load(1))
        assertFalse(exists("1_load_edit"))
        node("1_load_minus").assertIsEnabled()
        node("1_load_plus").assertIsNotEnabled()
    }

    @Test
    fun `editar corporal para um numero e depois descer - o menos e mais aparece e anda`() {
        show(listOf(row(1, load = "corporal")))

        node("1_load_edit").performClick()
        compose.waitForIdle()
        node("1_load_field").performTextClearance()
        node("1_load_field").performTextInput("7,5 kg")
        node("1_load_save").performClick()
        compose.waitForIdle()
        node("1_load_minus").performClick()
        compose.waitForIdle()

        assertEquals("6,5 kg", load(1))
        assertEquals(listOf("edit 1 [7,5 kg]", "load 1 -1"), events)
    }

    @Test
    fun `cancelar o editar nao muda nada, e abrir de novo mostra o peso gravado, nao o que foi digitado`() {
        show(listOf(row(1, load = "banda")))
        val cancel = ApplicationProvider.getApplicationContext<Context>().getString(R.string.cancel)

        node("1_load_edit").performClick()
        compose.waitForIdle()
        node("1_load_field").performTextClearance()
        node("1_load_field").performTextInput("outra coisa")
        compose.onNodeWithText(cancel).performClick()
        compose.waitForIdle()

        assertEquals(emptyList<String>(), events)
        assertEquals("banda", load(1))
        assertFalse("o diálogo fechou", exists("1_load_field"))

        node("1_load_edit").performClick()
        compose.waitForIdle()
        assertEquals("banda", node("1_load_field").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }

    // --- Editar pesos (ADR-0005 14.34) ---------------------------------------------------------------

    @Test
    fun `Editar pesos com as linhas mudando - 22,5 kg em todas vira menos e mais com virgula, e salvar de novo sem mexer nao chama nada`() {
        show(listOf(row(1, load = "20 kg"), row(2, load = "corporal"), row(3, load = null)))

        node("edit_loads").performClick()
        compose.waitForIdle()
        for (n in 1..3) {
            node("${n}_loads_field").performTextClearance()
            node("${n}_loads_field").performTextInput(" 22,5 kg ")
        }
        node("loads_save").performClick()
        compose.waitForIdle()

        assertEquals("um editar por série, com o texto aparado", (1..3).map { "edit $it [22,5 kg]" }, events)
        assertEquals(listOf<String?>("22,5 kg", "22,5 kg", "22,5 kg"), rows.value.map { it.load })
        for (n in 1..3) {
            assertFalse("série $n: sem o lápis da linha", exists("${n}_load_edit"))
            node("${n}_load_plus").assertIsEnabled()
        }
        node("2_load_plus").performClick()
        node("3_load_minus").performClick()
        compose.waitForIdle()
        assertEquals(listOf<String?>("22,5 kg", "23,5 kg", "21,5 kg"), rows.value.map { it.load })

        // Abrir de novo mostra o valor de AGORA de cada série; salvar sem mexer não chama nada.
        events.clear()
        node("edit_loads").performClick()
        compose.waitForIdle()
        assertEquals(
            listOf("22,5 kg", "23,5 kg", "21,5 kg"),
            (1..3).map { node("${it}_loads_field").fetchSemanticsNode().config[SemanticsProperties.EditableText].text },
        )
        node("loads_save").performClick()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), events)

        // Só a série que mudou é chamada; em branco quer dizer sem peso, e volta o lápis da linha.
        node("edit_loads").performClick()
        compose.waitForIdle()
        node("1_loads_field").performTextClearance()
        node("loads_save").performClick()
        compose.waitForIdle()
        assertEquals(listOf("edit 1 []"), events)
        assertEquals(listOf<String?>(null, "23,5 kg", "21,5 kg"), rows.value.map { it.load })
        assertTrue(exists("1_load_edit"))
    }
}
