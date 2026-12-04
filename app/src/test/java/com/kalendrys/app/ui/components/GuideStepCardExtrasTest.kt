package com.kalendrys.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.domain.guide.GuideCatalog
import com.kalendrys.app.domain.guide.GuideEntry
import com.kalendrys.app.ui.theme.KalendrysTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * O cartão do guia com desenho (v1.13.0, ADR-0005 14.16, T3) para TODA entrada do catálogo, e não só a do
 * teste da tela: o que o leitor ouve em cada passo é "Passo n de N" mais a frase DA FICHA, o toque avança e dá
 * a volta no último, o "Como fazer" é um alvo à parte, e um passo fora da faixa não quebra.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class GuideStepCardExtrasTest {

    @get:Rule
    val compose = createComposeRule()

    private var entry by mutableStateOf(GuideCatalog.entries.first())
    private var step by mutableIntStateOf(0)
    private val calls = mutableListOf<String>()

    private fun show() {
        compose.setContent {
            KalendrysTheme {
                Surface {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        val shown = entry
                        key(shown.key) {
                            GuideStepCard(
                                entry = shown,
                                texts = GuideTexts.of(shown.key)!!,
                                step = step,
                                onNextStep = {
                                    calls += "next"
                                    step = (step + 1) % shown.steps.size
                                },
                                onOpenGuide = { calls += "open" },
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    /** Troca o exercício e o passo num instantâneo aplicado na hora (a tela é avisada pela aplicação). */
    private fun set(newEntry: GuideEntry, newStep: Int) {
        Snapshot.withMutableSnapshot {
            entry = newEntry
            step = newStep
        }
        compose.waitForIdle()
    }

    private fun area() = compose.onNodeWithTag("guide_step_area")

    private fun spoken(): String? = area().fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    /** Os passos da ficha em docs/exercicios/<chave>.md (os testes rodam a partir da pasta do módulo app). */
    private fun sheetSteps(key: String): List<String> {
        val file = listOf(File("../docs/exercicios/$key.md"), File("docs/exercicios/$key.md")).first { it.exists() }
        val sheet = file.readText(Charsets.UTF_8).replace("\r\n", "\n")
        val body = sheet.substringAfter("## Passos\n").substringBefore("\n## ")
        return Regex("""^\d+\.\s+(.+)$""", RegexOption.MULTILINE).findAll(body).map { it.groupValues[1].trim() }.toList()
    }

    @Test
    fun `toda entrada - em cada passo o leitor ouve Passo n de N e a frase da ficha, o toque avanca e da a volta`() {
        show()
        var taps = 0
        for (shown in GuideCatalog.entries) {
            set(shown, 0)
            val sentences = sheetSteps(shown.key)
            val total = shown.steps.size
            assertEquals("${shown.key}: passos da ficha e da pose", total, sentences.size)
            for (i in 0 until total) {
                assertEquals("${shown.key} passo ${i + 1}", "Passo ${i + 1} de $total. ${sentences[i]}", spoken())
                area().performClick()
                compose.waitForIdle()
                taps++
            }
            assertEquals("${shown.key}: do último volta ao primeiro", "Passo 1 de $total. ${sentences[0]}", spoken())
        }
        assertEquals("cada toque na área chamou o próximo passo, e só ele", List(taps) { "next" }, calls)
    }

    @Test
    fun `toda entrada - a area do passo e um no so com a acao Proximo passo, sem regiao viva, e Como fazer nao troca o passo`() {
        show()
        for (shown in GuideCatalog.entries) {
            set(shown, 0)
            calls.clear()
            val node = area().fetchSemanticsNode()
            assertEquals("${shown.key}", "Próximo passo", node.config[SemanticsActions.OnClick].label)
            assertNull(node.config.getOrNull(SemanticsProperties.LiveRegion))
            assertTrue("${shown.key}: nada lido dentro do nó", node.children.isEmpty())
            val before = spoken()

            compose.onNodeWithTag("workout_how_to_open").performClick()
            compose.waitForIdle()
            assertEquals("${shown.key}: Como fazer abre o guia e não troca o passo", listOf("open"), calls)
            assertEquals(before, spoken())

            area().performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
            assertEquals(listOf("open", "next"), calls)
            assertTrue("${shown.key}: a ação do leitor foi ao passo 2", spoken()!!.startsWith("Passo 2 de ${shown.steps.size}. "))
        }
    }

    @Test
    fun `passo fora da faixa nao quebra - abaixo mostra o primeiro e acima o ultimo`() {
        show()
        for (shown in GuideCatalog.entries) {
            val total = shown.steps.size
            set(shown, -3)
            assertTrue("${shown.key}: ${spoken()}", spoken()!!.startsWith("Passo 1 de $total. "))
            set(shown, 99)
            assertTrue("${shown.key}: ${spoken()}", spoken()!!.startsWith("Passo $total de $total. "))
            set(shown, total - 1)
            assertEquals("Passo $total de $total. ${sheetSteps(shown.key).last()}", spoken())
        }
    }
}
