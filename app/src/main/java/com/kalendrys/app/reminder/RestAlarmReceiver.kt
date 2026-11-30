package com.kalendrys.app.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.kalendrys.app.KalendrysApp
import com.kalendrys.app.data.repository.WorkoutRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Fim do descanso com o app fora da tela (v1.12.0, ADR-0004 4.3). Lê a sessão do banco (o processo
 * pode ter morrido no meio) e só avisa se aquele descanso ainda é o em curso: sessão em andamento e
 * o mesmo instante de fim gravado ([WorkoutRepository.restEndedNotice]). Pulado, trocado por outro,
 * treino concluído ou descartado: nada.
 */
class RestAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REST_END) return
        val app = context.applicationContext as KalendrysApp
        val sessionId = intent.getLongExtra(EXTRA_SESSION_ID, -1L)
        val endsAt = intent.getLongExtra(EXTRA_ENDS_AT, -1L)
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                handle(app.workoutRepository, app.restNotifications, sessionId, endsAt)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_REST_END = "com.kalendrys.app.action.WORKOUT_REST_END"
        const val EXTRA_SESSION_ID = "extra_session_id"
        const val EXTRA_ENDS_AT = "extra_ends_at"

        /** O que o alarme faz, sem o Android em volta (testável): avisa se o descanso ainda é o gravado. */
        internal suspend fun handle(workouts: WorkoutRepository, notifications: RestNotifications, sessionId: Long, endsAt: Long) {
            workouts.restEndedNotice(sessionId, endsAt)?.let(notifications::show)
        }
    }
}
