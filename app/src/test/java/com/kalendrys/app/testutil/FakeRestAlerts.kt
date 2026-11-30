package com.kalendrys.app.testutil

import com.kalendrys.app.reminder.WorkoutRestAlerts

/** Aviso do fim do descanso de teste (v1.12.0, W4): só registra o que o modo treino pediu. */
class FakeRestAlerts : WorkoutRestAlerts {
    /** (sessão, fim) de cada agendamento, em ordem. */
    val scheduled = mutableListOf<Pair<Long, Long>>()
    var cancels = 0

    override fun schedule(sessionId: Long, endsAtMillis: Long) {
        scheduled += sessionId to endsAtMillis
    }

    override fun cancel() {
        cancels++
    }
}
