package com.kalendrys.app.ui.taskdetail

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Os cinco textos do cartão de estado de uma repetida (v1.11.0, ADR-0002 17.8), pelo estado do detalhe. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class RepeatStatusTextTest {

    @get:Rule
    val compose = createComposeRule()

    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val today = LocalDate.of(2026, 11, 12)

    private fun text(status: RepeatStatus, date: LocalDate?, doneAt: Long? = null): String {
        var result = ""
        compose.setContent { result = repeatStatusText(status, date, today, doneAt, zone) }
        compose.waitForIdle()
        return result
    }

    @Test
    fun `pendente hoje`() = assertEquals("Pendente hoje", text(RepeatStatus.PENDING_TODAY, today))

    @Test
    fun `atrasada com a data`() = assertEquals("Atrasada: Ontem", text(RepeatStatus.OVERDUE, today.minusDays(1)))

    @Test
    fun `proxima com a data`() = assertEquals("Próxima: Amanhã", text(RepeatStatus.NEXT, today.plusDays(1)))

    @Test
    fun `concluida adiantada com a data da ocorrencia`() =
        assertEquals("Concluída adiantada: Amanhã", text(RepeatStatus.DONE_AHEAD, today.plusDays(1)))

    @Test
    fun `concluida hoje com a hora`() {
        val doneAt = today.atTime(9, 30).atZone(zone).toInstant().toEpochMilli()
        assertEquals("Concluída hoje às 09:30", text(RepeatStatus.DONE_TODAY, today, doneAt))
    }
}
