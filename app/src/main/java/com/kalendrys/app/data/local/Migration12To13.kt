package com.kalendrys.app.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Banco 12 → 13 (v1.12.0, ADR-0004 4.1): treino. Só acrescenta; nenhuma tabela é recriada e nenhuma
 * linha muda. Roda na transação do Room: falhou um passo, nada fica pela metade.
 *
 * - `guide` ("Como fazer") no exercício da rotina e no salvo, vazio em todas as linhas existentes.
 * - `workout_session`: a sessão de treino, com o descanso em curso.
 * - `workout_set`: as séries feitas, com índice único por sessão, exercício e número.
 *
 * ATENÇÃO: o SQL daqui é FIXO no formato do banco 13 (`13.json`). Se uma destas tabelas mudar numa
 * versão futura, esta migração continua produzindo o 13 e a seguinte parte dele.
 */
object Migration12To13 : Migration(12, 13) {

    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `exercise_item` ADD COLUMN `guide` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `saved_exercise` ADD COLUMN `guide` TEXT NOT NULL DEFAULT ''")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `workout_session` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`routineId` INTEGER NOT NULL, `routineName` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, " +
                "`finishedAt` INTEGER, `restExerciseId` INTEGER, `restEndsAt` INTEGER)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_session_routineId` ON `workout_session` (`routineId`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `workout_set` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`sessionId` INTEGER NOT NULL, `exerciseId` INTEGER NOT NULL, `setNumber` INTEGER NOT NULL, " +
                "`doneAt` INTEGER NOT NULL, `exerciseName` TEXT NOT NULL, `reps` INTEGER NOT NULL, `load` TEXT)",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_workout_set_sessionId_exerciseId_setNumber` " +
                "ON `workout_set` (`sessionId`, `exerciseId`, `setNumber`)",
        )
    }
}
