package com.kalendrys.app.ui.routineeditor

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.R
import com.kalendrys.app.domain.ExerciseFields
import com.kalendrys.app.ui.theme.KalendrysTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * O campo "Como fazer" do diálogo do exercício (v1.12.0, W3; O2 da revisão da W1): o diálogo mostra o
 * guia do item e devolve o guia que a pessoa VÊ, aparado. Diálogo isolado e texto medido com fonte de
 * verdade: no modo gráfico padrão do Robolectric, a quebra de texto simulada deste diálogo (campos de
 * várias linhas numa coluna rolável) encheu o registro de objetos nativos até estourar a memória.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExerciseItemDialogGuideTest {

    @get:Rule
    val compose = createComposeRule()

    private var confirmed: ExerciseFields? = null

    private fun show(initial: ExerciseFields?) {
        compose.setContent {
            KalendrysTheme {
                ExerciseItemDialog(
                    initial = initial,
                    stateKey = "guide-test",
                    titleRes = R.string.exercise_add_title,
                    offerSaveForReuse = true,
                    onConfirm = { fields, _ -> confirmed = fields },
                    onDismiss = {},
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `novo exercicio - o guia digitado volta aparado, com as quebras de linha de dentro`() {
        show(initial = null)

        compose.onNode(hasSetTextAction() and hasText("Exercício")).performTextReplacement("Supino")
        compose.onNode(hasSetTextAction() and hasText("Como fazer (opcional)")).performTextReplacement("  Escápulas presas.\nDesça devagar. ")
        compose.waitForIdle()
        compose.onNode(hasText("Salvar") and hasClickAction()).performClick()

        assertEquals("Escápulas presas.\nDesça devagar.", confirmed?.guide)
        assertEquals("Supino", confirmed?.name)
    }

    @Test
    fun `editar - o dialogo mostra o guia do item e devolve o mesmo se nao mexer`() {
        show(initial = ExerciseFields("Remada", sets = 3, reps = 12, guide = "Puxe com os cotovelos."))

        compose.onNode(hasSetTextAction() and hasText("Puxe com os cotovelos.")).assertExists()
        compose.onNode(hasText("Salvar") and hasClickAction()).performClick()

        assertEquals(ExerciseFields("Remada", 3, 12, null, null, "Puxe com os cotovelos."), confirmed)
    }

    @Test
    fun `editar - apagar o guia no campo devolve sem guia`() {
        show(initial = ExerciseFields("Remada", sets = 3, reps = 12, guide = "Puxe com os cotovelos."))

        compose.onNode(hasSetTextAction() and hasText("Puxe com os cotovelos.")).performTextReplacement("")
        compose.onNode(hasText("Salvar") and hasClickAction()).performClick()

        assertEquals("", confirmed?.guide)
    }
}
