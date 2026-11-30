package com.kalendrys.app.reminder

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.kalendrys.app.AppLinks
import com.kalendrys.app.KalendrysApp
import com.kalendrys.app.R
import com.kalendrys.app.data.repository.WorkoutRepository

/**
 * "Descanso terminou" (v1.12.0, ADR-0004 3 e 4.3), no canal "Descanso do treino": som e vibração são
 * os do canal, que o usuário regula no sistema (P58). O toque abre o modo treino da sessão, com a
 * aba Treino por baixo. Sem permissão de notificação, nada: fica só o aviso na tela.
 */
open class RestNotifications(private val context: Context) {

    open fun show(notice: WorkoutRepository.RestNotice) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val tapIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE,
            AppLinks.openWorkoutSession(context, notice.sessionId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = notice.exerciseName?.let { context.getString(R.string.workout_rest_notification_next, it, notice.routineName) }
            ?: notice.routineName
        val notification = NotificationCompat.Builder(context, KalendrysApp.WORKOUT_REST_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(context.getString(R.string.workout_rest_ended))
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(tapIntent)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(TAG, NOTIFICATION_ID, notification)
    }

    open fun cancel() {
        NotificationManagerCompat.from(context).cancel(TAG, NOTIFICATION_ID)
    }

    internal companion object {
        /** Tag própria: os ids das tarefas e das rotinas também começam em 1. */
        const val TAG = "workout_rest"

        /** Uma só (um treino por vez): o aviso novo substitui o anterior. */
        const val NOTIFICATION_ID = 1
        private const val REQUEST_CODE = Int.MAX_VALUE - 3
    }
}
