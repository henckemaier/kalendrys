package com.kalendrys.app.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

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
 * O dono do aviso com a marca de visibilidade do modo treino (N1 do Lince na W4, decisão do Esquadro):
 * UMA marca para o app inteiro (um treino por vez), a mesma para qualquer instância da tela. A tela só
 * diz que saiu ([screenHidden]) ou voltou ([screenShown]); a decisão de agendar lê o fim do descanso
 * (pela leitura que o chamador passa, sob a trava do treino) no escopo do app e só agenda se a tela
 * CONTINUA fora quando a leitura volta. Qualquer instância que aparece invalida a leitura em voo de
 * outra (a que sumiu antes de a nova aparecer não agenda por cima dela).
 */
abstract class GatedRestAlerts : WorkoutRestAlerts {

    /** Trava das decisões de agendar e cancelar: nenhuma passa à frente da outra. */
    private val lock = Any()

    /** Uma tela do modo treino está fora da frente; [visibility] muda a cada saída e volta. */
    private var hidden = false
    private var visibility = 0

    /**
     * A tela da sessão [sessionId] saiu da frente. Em [scope] (o do app), [readRunningEnd] lê o fim do
     * descanso em curso (null se não há); se a tela continua fora e [stillWanted] ainda vale (a tela não
     * está fechando por concluir ou descartar), agenda.
     */
    fun screenHidden(
        sessionId: Long,
        scope: CoroutineScope,
        stillWanted: () -> Boolean,
        readRunningEnd: suspend () -> Long?,
    ) {
        val ticket = synchronized(lock) {
            hidden = true
            ++visibility
        }
        scope.launch {
            val endsAt = readRunningEnd() ?: return@launch
            synchronized(lock) {
                if (hidden && visibility == ticket && stillWanted()) schedule(sessionId, endsAt)
            }
        }
    }

    /** Uma tela do modo treino voltou à frente (ou outra instância apareceu): cancela e invalida a leitura em voo. */
    fun screenShown() = synchronized(lock) {
        hidden = false
        ++visibility
        cancel()
    }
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
) : GatedRestAlerts() {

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
