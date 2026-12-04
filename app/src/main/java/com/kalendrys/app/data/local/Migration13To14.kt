package com.kalendrys.app.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Banco 13 → 14 (v1.13.0, ADR-0005 14.15, B4): a chave do catálogo do guia ilustrado (`catalogKey`) no
 * exercício da rotina e no salvo. Texto, pode ser nulo, sem valor padrão: nulo quer dizer "automático pelo
 * nome" ([com.kalendrys.app.domain.guide.GuideMatch]). Só acrescenta; nenhuma linha muda e nenhuma tabela é
 * recriada. Roda na transação do Room.
 *
 * ADR-0005 14.35 (decisão 2), ainda na v1.13.0 e no mesmo banco 14: a tabela `workout_set_draft`, o ajuste
 * gravado de cada série por fazer ([com.kalendrys.app.data.local.entity.WorkoutSetDraft]), com o índice único.
 *
 * ATENÇÃO: o SQL daqui é FIXO no formato do banco 14 (`14.json`). Se uma destas tabelas mudar numa versão
 * futura, esta migração continua produzindo o 14 e a seguinte parte dele.
 */
object Migration13To14 : Migration(13, 14) {

    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `exercise_item` ADD COLUMN `catalogKey` TEXT")
        db.execSQL("ALTER TABLE `saved_exercise` ADD COLUMN `catalogKey` TEXT")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `workout_set_draft` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`sessionId` INTEGER NOT NULL, `exerciseId` INTEGER NOT NULL, `setNumber` INTEGER NOT NULL, " +
                "`reps` INTEGER NOT NULL, `load` TEXT)",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_workout_set_draft_sessionId_exerciseId_setNumber` " +
                "ON `workout_set_draft` (`sessionId`, `exerciseId`, `setNumber`)",
        )
    }
}
