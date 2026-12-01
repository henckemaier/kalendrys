package com.kalendrys.app.ui.workout

import android.content.res.Resources
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.kalendrys.app.R

/** "45 s", "1 min 30 s", "2 min": a duração de um descanso, para ver e para o leitor de tela. */
@Composable
internal fun restDurationLabel(totalSeconds: Long): String = LocalResources.current.restDurationLabel(totalSeconds)

/**
 * O mesmo [restDurationLabel] fora da composição (o anúncio do descanso monta o texto na hora, num
 * efeito). Uma regra só para as duas formas (O1 do Esquadro na W5, como o dateLabel da v1.11.0).
 */
internal fun Resources.restDurationLabel(totalSeconds: Long): String {
    val seconds = totalSeconds.coerceAtLeast(0L)
    val minutes = (seconds / 60).toInt()
    val rest = (seconds % 60).toInt()
    return when {
        minutes == 0 -> getString(R.string.workout_seconds, rest)
        rest == 0 -> getString(R.string.workout_minutes, minutes)
        else -> getString(R.string.workout_minutes_seconds, minutes, rest)
    }
}

/** "1:05": o que falta do descanso no relógio grande (arredonda para cima: 0,4 s mostra 0:01). */
internal fun clockLabel(remainingMillis: Long): String {
    val seconds = (remainingMillis.coerceAtLeast(0L) + 999) / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

/** O guia "Como fazer" de um exercício (ADR-0004 3): o texto do usuário, ou o aviso de que não há. */
@Composable
internal fun GuideDialog(name: String, guide: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.workout_guide_title, name)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = guide.ifBlank { stringResource(R.string.workout_guide_empty) },
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}
