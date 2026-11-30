package com.kalendrys.app.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

/**
 * O aviso do fim do descanso com o modo treino fora da tela (v1.12.0, ADR-0004 4.3): o modo treino
 * agenda ao sair e cancela ao voltar. Interface para o modo treino ser testado sem AlarmManager.
 */
interface WorkoutRestAlerts {

    /** Agenda o aviso do fim do descanso da sessão [sessionId] para o instante [endsAtMillis]. */
    fun schedule(sessionId: Long, endsAtMillis: Long)

    /** Cancela o aviso agendado e tira da barra o que já tiver aparecido (a pessoa voltou ao treino). */
    fun cancel()
}

/**
 * Um alarme só (um treino por vez, P63), no mesmo mecanismo de despertador dos lembretes
 * ([setAlarmClockOrInexact]): não pede permissão nova nem serviço em primeiro plano (4.3). O custo
 * aceito (P60) é o ícone de despertador enquanto o descanso corre com o app fora da tela.
 *
 * O alarme leva a sessão e o instante de fim; quem decide se ainda avisa é o [RestAlarmReceiver],
 * lendo o banco (o processo pode ter morrido no meio).
 */
open class RestAlarms(
    private val context: Context,
    private val notifications: RestNotifications = RestNotifications(context),
) : WorkoutRestAlerts {

    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    override fun schedule(sessionId: Long, endsAtMillis: Long) {
        // Sem permissão de notificação não há o que avisar: fica só o aviso da tela (O1 da revisão da W4).
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        alarmManager?.setAlarmClockOrInexact(context, endsAtMillis, pendingIntent(sessionId, endsAtMillis))
    }

    override fun cancel() {
        // Mesma ação e requestCode: os extras não entram na igualdade, então cancela o agendado qualquer.
        alarmManager?.cancel(pendingIntent(sessionId = 0, endsAtMillis = 0))
        notifications.cancel()
    }

    private fun pendingIntent(sessionId: Long, endsAtMillis: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, RestAlarmReceiver::class.java)
                .setAction(RestAlarmReceiver.ACTION_REST_END)
                .putExtra(RestAlarmReceiver.EXTRA_SESSION_ID, sessionId)
                .putExtra(RestAlarmReceiver.EXTRA_ENDS_AT, endsAtMillis),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private companion object {
        /** Fora da faixa dos ids e dos outros códigos fixos ([Int.MAX_VALUE] - 1 é o do "próximo alarme"). */
        const val REQUEST_CODE = Int.MAX_VALUE - 2
    }
}
