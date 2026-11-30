package com.kalendrys.app.testutil

import com.kalendrys.app.reminder.WorkoutRestAlerts

/** Aviso do fim do descanso de teste (v1.12.0, W4): só registra o que o modo treino pediu. */
class FakeRestAlerts : WorkoutRestAlerts {
    /** (sessão, fim) de cada agendamento, em ordem. */
    val scheduled = mutableListOf<Pair<Long, Long>>()
    var cancels = 0

    /** O alarme que ficaria no sistema agora (um só, como o de verdade); null = nenhum. */
    @Volatile
    var active: Pair<Long, Long>? = null
        private set

    @Synchronized
    override fun schedule(sessionId: Long, endsAtMillis: Long) {
        scheduled += sessionId to endsAtMillis
        active = sessionId to endsAtMillis
    }

    @Synchronized
    override fun cancel() {
        cancels++
        active = null
    }
}
