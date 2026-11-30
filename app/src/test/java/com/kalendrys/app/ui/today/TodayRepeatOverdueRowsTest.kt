package com.kalendrys.app.ui.today

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.data.local.entity.Routine
import com.kalendrys.app.data.local.entity.Task
import com.kalendrys.app.domain.DayTimeline
import com.kalendrys.app.domain.ReminderRepeat
import com.kalendrys.app.testutil.TEST_CREATED_AT
import com.kalendrys.app.ui.theme.KalendrysTheme
import com.kalendrys.app.ui.today.TodayViewModel.DayTask
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * P52 (v1.11.0, ADR-0002 17.2/17.3): na Hoje, a tarefa que se repete é lida como tal ("se repete" logo
 * depois do título; "dentro de <rotina>" por último) e a linha das atrasadas diz de quando é (data e,
 * com lembrete, hora). Ícone e segunda linha ficam fora da árvore: só a descrição da linha lê.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TodayRepeatOverdueRowsTest {

    @get:Rule
    val compose = createComposeRule()

    private val today = LocalDate.of(2026, 11, 12)

    private fun task(title: String, repeat: ReminderRepeat = ReminderRepeat.NONE) =
        Task(id = title.hashCode().toLong(), title = title, createdAt = TEST_CREATED_AT, dueDate = today.toEpochDay(), repeat = repeat)

    private fun descriptionOf(title: String): String =
        compose.onNode(
            SemanticsMatcher("descrição com $title") { node ->
                node.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }?.any { title in it } == true
            },
        ).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first()

    private fun trail(vararg items: DayTimeline.TaskItem) = compose.setContent {
        KalendrysTheme {
            Column {
                items.forEach { TaskRow(item = it, listProgress = null, canComplete = true, onOpen = {}, onToggle = {}) }
            }
        }
    }

    private fun sections(vararg rows: DayTask) = compose.setContent {
        KalendrysTheme {
            Column {
                rows.forEach { DayTaskRow(dayTask = it, today = today, listProgress = null, canComplete = true, onOpen = {}, onToggle = {}) }
            }
        }
    }

    private fun item(task: Task, container: Routine? = null) = DayTimeline.TaskItem(
        task = task,
        startMinute = 9 * 60,
        done = false,
        linkAbove = DimeLink,
        linkBelow = DimeLink,
        container = container,
    )

    // ---- Trilha ----

    @Test
    fun `trilha - repetida le se repete depois do titulo, a unica nao`() {
        trail(item(task("Remédio", ReminderRepeat.DAILY)), item(task("Ligar para o banco")))
        assertEquals("Tarefa, 09:00, Remédio, se repete", descriptionOf("Remédio"))
        assertEquals("Tarefa, 09:00, Ligar para o banco", descriptionOf("Ligar para o banco"))
    }

    @Test
    fun `trilha aninhada - se repete depois do titulo e dentro de por ultimo`() {
        val treino = Routine(id = 3, title = "Treino", startMinute = 8 * 60, durationMinutes = 90, createdAt = TEST_CREATED_AT)
        trail(item(task("Alongar", ReminderRepeat.WEEKLY), container = treino))
        assertEquals("Tarefa, 09:00, Alongar, se repete, dentro de Treino", descriptionOf("Alongar"))
    }

    // ---- Seção ----

    @Test
    fun `secao - repetida sem horario le se repete`() {
        sections(DayTask(task("Regar plantas", ReminderRepeat.WEEKDAYS), done = false), DayTask(task("Comprar pão"), done = false))
        assertEquals("Tarefa, Regar plantas, se repete", descriptionOf("Regar plantas"))
        assertEquals("Tarefa, Comprar pão", descriptionOf("Comprar pão"))
    }

    // ---- Atrasadas ----

    @Test
    fun `atrasada com lembrete e repeticao - de quando, a hora e se repete`() {
        sections(
            DayTask(task("Remédio", ReminderRepeat.WEEKLY), done = false, overdueDate = today.minusDays(1), overdueTime = LocalTime.of(9, 0)),
        )
        assertEquals("Tarefa atrasada de ontem às 09:00, Remédio, se repete", descriptionOf("Remédio"))
    }

    @Test
    fun `atrasada sem lembrete e sem repeticao - so de quando`() {
        sections(DayTask(task("Pagar conta"), done = false, overdueDate = today.minusDays(1)))
        assertEquals("Tarefa atrasada de ontem, Pagar conta", descriptionOf("Pagar conta"))
    }

    @Test
    fun `atrasada sem lembrete e com repeticao`() {
        sections(DayTask(task("Regar plantas", ReminderRepeat.DAILY), done = false, overdueDate = today.minusDays(1)))
        assertEquals("Tarefa atrasada de ontem, Regar plantas, se repete", descriptionOf("Regar plantas"))
    }

    @Test
    fun `atrasada com lembrete sem repeticao, data mais antiga - dia da semana e data`() {
        sections(DayTask(task("Levar o carro"), done = false, overdueDate = LocalDate.of(2026, 11, 9), overdueTime = LocalTime.of(14, 30)))
        val read = descriptionOf("Levar o carro")
        assertTrue(read, read.startsWith("Tarefa atrasada de ") && read.endsWith(" às 14:30, Levar o carro"))
        assertTrue(read, "09/11" in read)
    }

    @Test
    fun `atrasada - a segunda linha mostra a data e a hora e fica fora da arvore`() {
        sections(DayTask(task("Remédio", ReminderRepeat.WEEKLY), done = false, overdueDate = today.minusDays(1), overdueTime = LocalTime.of(9, 0)))
        // Fora da árvore que o leitor de tela lê (a mesclada): só a descrição da linha fala da data e da hora.
        assertTrue(compose.onAllNodesWithText("Ontem").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("09:00").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("Remédio", substring = true).fetchSemanticsNodes().isEmpty())
    }

    private companion object {
        val DimeLink = DayTimeline.Link.NONE
    }
}

/** Layout das atrasadas em 320dp com fonte 2.0 (aceite da E3): a linha cabe, sem cortar a data. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp-port")
class TodayOverdueRow320Test {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `atrasada repetida com titulo longo em 320dp com fonte 2_0 - descricao completa e linha exibida`() {
        val today = LocalDate.of(2026, 11, 12)
        val task = Task(
            id = 1, title = "Levar o lixo reciclável até a esquina", createdAt = TEST_CREATED_AT,
            dueDate = today.toEpochDay(), repeat = ReminderRepeat.WEEKLY,
        )
        compose.setContent {
            val density = LocalDensity.current
            // Fonte 2.0, no padrão dos testes de medida do app (WeekdayToggleRowTest).
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                KalendrysTheme {
                    DayTaskRow(
                        dayTask = DayTask(task, done = false, overdueDate = today.minusDays(3), overdueTime = LocalTime.of(21, 45)),
                        today = today,
                        listProgress = null,
                        canComplete = true,
                        onOpen = {},
                        onToggle = {},
                    )
                }
            }
        }
        val node = compose.onNode(SemanticsMatcher("linha") { it.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null } != null })
        node.assertIsDisplayed()
        val read = node.fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first()
        assertTrue(read, read.endsWith(" às 21:45, Levar o lixo reciclável até a esquina, se repete"))
        // A linha cabe nos 320dp (não transborda para o lado) e cresce na altura para título e detalhes.
        val bounds = node.fetchSemanticsNode().boundsInRoot
        val widthDp = bounds.width / compose.density.density
        assertTrue("largura $widthDp dp", widthDp <= 320.5f)
        assertTrue("altura ${bounds.height / compose.density.density} dp", bounds.height / compose.density.density >= 48f)
    }
}
