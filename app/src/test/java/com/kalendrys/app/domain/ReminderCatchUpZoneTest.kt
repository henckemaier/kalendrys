package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.Task
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O2 do Esquadro na E2 (v1.11.0): AFIRMA o comportamento atual de [ReminderCatchUp.isDiscarded] com troca
 * de fuso perto da meia-noite, sem conserto. O lembrete guarda um instante (a âncora); a data da tarefa é
 * um dia sem fuso. Num fuso em que o instante do toque cai num dia local que NÃO é dia da tarefa, a pergunta
 * "ocorrência satisfeita?" é feita para esse dia, que não é ocorrência: o lembrete toca mesmo com a
 * ocorrência concluída. Limite registrado (ADR-0003, 8.6 e seção 9).
 */
class ReminderCatchUpZoneTest {

    private val saoPaulo = ZoneId.of("America/Sao_Paulo") // UTC-3
    private val manaus = ZoneId.of("America/Manaus") // UTC-4

    // Semanal de segunda, 02/11/2026, às 00h30 de São Paulo (= domingo 01/11 às 23h30 em Manaus).
    private val monday = LocalDate.of(2026, 11, 2)
    private val firedAt = monday.atTime(0, 30).atZone(saoPaulo).toInstant().toEpochMilli()
    private val weekly = Task(
        id = 1, title = "Semanal", createdAt = 0L, dueDate = monday.toEpochDay(),
        reminderAt = firedAt, repeat = ReminderRepeat.WEEKLY,
    )

    @Test
    fun `no fuso da tarefa o toque e da segunda e a segunda concluida descarta`() {
        assertTrue(ReminderCatchUp.isDiscarded(weekly, firedAt, listOf(monday), saoPaulo))
    }

    @Test
    fun `em outro fuso o toque cai no domingo, que nao e dia da tarefa - toca mesmo concluida`() {
        // A segunda está concluída, mas em Manaus o instante é domingo 23h30: domingo não é ocorrência.
        assertFalse(ReminderCatchUp.isDiscarded(weekly, firedAt, listOf(monday), manaus))
        // Nem um registro no próprio domingo local descarta: o domingo não é dia da tarefa.
        assertFalse(ReminderCatchUp.isDiscarded(weekly, firedAt, listOf(monday.minusDays(1)), manaus))
    }
}
