package com.kalendrys.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import android.content.res.Resources
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kalendrys.app.R
import com.kalendrys.app.domain.AppLocale
import com.kalendrys.app.ui.theme.Spacing
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/*
 * Peças da linha de detalhes de uma tarefa, compartilhadas pela aba Tarefas e pela Hoje (v1.11.0, P52:
 * data e hora na linha das atrasadas). Movidas da aba Tarefas sem mudança.
 */

private val FULL_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy", AppLocale.LOCALE)

/** "Hoje", "Amanhã", "Ontem", "Qua, 30/10" (dia da semana pela tabela pt-BR) ou, em outro ano, "30/10/2027". */
@Composable
fun dateLabel(date: LocalDate, today: LocalDate): String = LocalResources.current.dateLabel(date, today)

/**
 * O mesmo [dateLabel] fora da composição (v1.11.0, ADR-0002 17.8: o texto do Desfazer, montado num
 * efeito). Uma regra só para as duas formas.
 */
fun Resources.dateLabel(date: LocalDate, today: LocalDate): String = when {
    date == today -> getString(R.string.reminder_today)
    date == today.plusDays(1) -> getString(R.string.reminder_tomorrow)
    date == today.minusDays(1) -> getString(R.string.yesterday)
    date.year == today.year -> weekdayNumericDateLabel(date)
    else -> date.format(FULL_DATE)
}

/** Um item da linha de detalhes: ícone pequeno e texto de uma linha, na mesma cor. */
@Composable
internal fun MetaItem(icon: ImageVector, text: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
