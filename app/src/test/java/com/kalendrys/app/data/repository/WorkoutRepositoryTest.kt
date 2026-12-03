package com.kalendrys.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.Routine
import com.kalendrys.app.domain.RoutineKind
import com.kalendrys.app.testutil.FakeAppClock
import com.kalendrys.app.testutil.FakeRoutineAlarms
import com.kalendrys.app.testutil.FakeRoutineNotifications
import com.kalendrys.app.testutil.InMemoryRoutineCatchUpMark
import com.kalendrys.app.testutil.TEST_CREATED_AT
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * [WorkoutRepository] (v1.12.0, ADR-0004 5.2) com Room em memória e relógio falso: um treino por vez,
 * marcação concorrente, descanso, desmarcar, concluir e desfazer nos estados da rotina, descartar,
 * virada de dia e exercício editado ou apagado no meio da sessão.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WorkoutRepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var routines: RoutineRepository
    private lateinit var workouts: WorkoutRepository
    private val start = LocalDateTime.of(2026, 11, 30, 10, 0)
    private val today: LocalDate = start.toLocalDate()
    private val clock = FakeAppClock.at(start)

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        routines = RoutineRepository(
            db.routineDao(),
            db.routineCompletionDao(),
            db.routineOverrideDao(),
            FakeRoutineAlarms(context) { clock.zone() },
            FakeRoutineNotifications(context),
            InMemoryRoutineCatchUpMark(),
            clock = clock,
        )
        workouts = WorkoutRepository(db, routines, clock)
    }

    @After
    fun tearDown() = db.close()

    // --- Montagem ---------------------------------------------------------------------------------

    private suspend fun routine(
        title: String = "Força",
        pausedAt: Long? = null,
        archivedAt: Long? = null,
        endEpochDay: Long? = null,
    ): Long = db.routineDao().insert(
        Routine(
            title = title, startMinute = 6 * 60, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT,
            pausedAt = pausedAt, archivedAt = archivedAt, endEpochDay = endEpochDay,
        ),
    )

    private suspend fun exercise(routineId: Long, name: String, sets: Int, rest: Int?, position: Int = 0): Long =
        db.exerciseItemDao().insert(
            ExerciseItem(
                routineId = routineId, name = name, sets = sets, reps = 10, load = "20kg", restSeconds = rest,
                position = position, createdAt = TEST_CREATED_AT,
            ),
        )

    private suspend fun session(id: Long) = db.workoutDao().sessionById(id)!!

    private suspend fun completedToday(routineId: Long) = routineId in db.routineCompletionDao().doneOn(today.toEpochDay())

    /** Treino de duas séries de um exercício com 60 s de descanso, iniciado. */
    private suspend fun started(sets: Int = 2, rest: Int? = 60): Triple<Long, Long, Long> {
        val routineId = routine()
        val exerciseId = exercise(routineId, "Supino", sets, rest)
        val sessionId = workouts.start(routineId)!!.session.id
        return Triple(routineId, exerciseId, sessionId)
    }

    // --- Iniciar ----------------------------------------------------------------------------------

    @Test
    fun `iniciar cria a sessao com o nome da rotina copiado e o instante do relogio`() = runBlocking {
        val routineId = routine("Pernas")

        val result = workouts.start(routineId)!!

        assertTrue(result.created)
        assertEquals("Pernas", result.session.routineName)
        assertEquals(clock.nowMillis(), result.session.startedAt)
        assertNull(result.session.finishedAt)
        assertEquals(result.session.id, workouts.inProgress.first()?.id)
    }

    @Test
    fun `iniciar com outro treino em andamento devolve o que existe, sem criar outro`() = runBlocking {
        val first = workouts.start(routine("A"))!!

        val second = workouts.start(routine("B"))!!

        assertFalse(second.created)
        assertEquals(first.session.id, second.session.id)
        assertEquals(1, db.workoutDao().allSessions().size)
    }

    @Test
    fun `dois iniciar simultaneos criam uma sessao so`() = runBlocking {
        val a = routine("A")
        val b = routine("B")

        val results = listOf(async(Dispatchers.Default) { workouts.start(a)!! }, async(Dispatchers.Default) { workouts.start(b)!! }).awaitAll()

        assertEquals(1, results.count { it.created })
        assertEquals(1, db.workoutDao().allSessions().size)
        assertEquals(results[0].session.id, results[1].session.id)
    }

    @Test
    fun `iniciar rotina excluida ou que nao e do tipo Exercicio nao abre sessao (A1)`() = runBlocking {
        val archived = routine("Excluída", archivedAt = clock.nowMillis() - 1_000)
        val plain = db.routineDao().insert(Routine(title = "Leitura", startMinute = 600, kind = RoutineKind.NONE.name, createdAt = TEST_CREATED_AT))

        assertNull(workouts.start(archived))
        assertNull(workouts.start(plain))
        assertTrue(db.workoutDao().allSessions().isEmpty())

        // Com treino em andamento a resposta é sempre o que existe (como para a inexistente); nada é criado.
        val open = workouts.start(routine("Força"))!!.session
        assertEquals(WorkoutRepository.Start(open, created = false), workouts.start(archived))
        assertEquals(WorkoutRepository.Start(open, created = false), workouts.start(plain))
        assertEquals(listOf(open.id), db.workoutDao().allSessions().map { it.id })
    }

    @Test
    fun `rotina pausada pode treinar (P55)`() = runBlocking {
        val paused = routine("Pausada", pausedAt = clock.nowMillis() - 1_000)

        val result = workouts.start(paused)

        assertNotNull(result)
        assertTrue(result!!.created)
    }

    // --- A2 da revisão da W2 (ADR-0004 5.2.1): a ficha do concluir ----------------------------------

    @Test
    fun `A2 - a ficha guarda o fim gravado e a linha de conclusao que este concluir gravou`() = runBlocking {
        val (routineId, exerciseId, sessionId) = started()
        workouts.markSet(sessionId, exerciseId, 1)

        val finish = workouts.finish(sessionId)!!

        val row = db.routineCompletionDao().on(routineId, today.toEpochDay())!!
        assertEquals(sessionId, finish.sessionId)
        assertEquals(session(sessionId).finishedAt, finish.finishedAt)
        assertEquals(today.toEpochDay(), finish.completedEpochDay)
        assertEquals(row.id, finish.completionId)
        assertEquals(today, finish.completedDay)
    }

    @Test
    fun `A2 - desfeita e refeita na Hoje antes do desfazer do treino - o treino reabre e a conclusao manual fica`() = runBlocking {
        // Roteiro 1 do Lince (OB1): o desfazer do treino olhava só o dia e apagava a conclusão manual.
        val (routineId, exerciseId, sessionId) = started()
        workouts.markSet(sessionId, exerciseId, 1)
        val finish = workouts.finish(sessionId)!!
        routines.uncomplete(routineId, today) // desfaz na Hoje
        routines.complete(routineId, today) // e conclui de novo, à mão: outra linha
        val manual = db.routineCompletionDao().on(routineId, today.toEpochDay())!!

        assertTrue(workouts.undoFinish(finish))

        assertNull("o treino reabre", session(sessionId).finishedAt)
        assertEquals("a conclusão manual fica", manual, db.routineCompletionDao().on(routineId, today.toEpochDay()))
    }

    @Test
    fun `A2 - ficha velha - depois do desfazer a mesma ficha nao desfaz de novo nem toca a rotina`() = runBlocking {
        // Roteiro 2 do Lince: a ficha sobrevive ao desfazer e é usada de novo.
        val (routineId, exerciseId, sessionId) = started()
        workouts.markSet(sessionId, exerciseId, 1)
        val finish = workouts.finish(sessionId)!!
        assertTrue(workouts.undoFinish(finish))
        routines.complete(routineId, today) // concluída à mão com o treino reaberto

        assertFalse(workouts.undoFinish(finish))

        assertNull(session(sessionId).finishedAt)
        assertTrue("a conclusão manual fica", completedToday(routineId))
    }

    @Test
    fun `A2 - sessao reaberta e encerrada de novo - a ficha do primeiro concluir nao vale, a do segundo vale`() = runBlocking {
        val (routineId, exerciseId, sessionId) = started(sets = 3)
        workouts.markSet(sessionId, exerciseId, 1)
        val first = workouts.finish(sessionId)!!
        assertTrue(workouts.undoFinish(first))
        workouts.markSet(sessionId, exerciseId, 2)
        clock.advanceBy(Duration.ofMinutes(1))
        val second = workouts.finish(sessionId)!!

        assertFalse("outro fim gravado: a ficha velha não vale", workouts.undoFinish(first))
        assertNotNull(session(sessionId).finishedAt)
        assertTrue(completedToday(routineId))

        assertTrue(workouts.undoFinish(second))
        assertNull(session(sessionId).finishedAt)
        assertFalse(completedToday(routineId))
    }

    @Test
    fun `A2 - desfazer usa a rotina da sessao lida do banco (absorve o O1)`() = runBlocking {
        val (routineId, exerciseId, sessionId) = started()
        val other = routine("Outra")
        routines.complete(other, today)
        workouts.markSet(sessionId, exerciseId, 1)
        val finish = workouts.finish(sessionId)!!
        // A ficha não leva rotina; mesmo com o id da linha de OUTRA rotina, só a da sessão é conferida.
        val otherRow = db.routineCompletionDao().on(other, today.toEpochDay())!!

        assertTrue(workouts.undoFinish(finish.copy(completionId = otherRow.id)))

        assertTrue("a linha da sessão não é a da ficha: fica", completedToday(routineId))
        assertTrue("a outra rotina não é tocada", completedToday(other))
    }

    @Test
    fun `iniciar rotina inexistente nao cria nada`() = runBlocking {
        assertNull(workouts.start(404))
        assertTrue(db.workoutDao().allSessions().isEmpty())
    }

    // --- Marcar e descanso ------------------------------------------------------------------------

    @Test
    fun `marcar grava a serie com a copia do cadastro e inicia o descanso`() = runBlocking {
        val (_, exerciseId, sessionId) = started()

        assertTrue(workouts.markSet(sessionId, exerciseId, 1))

        val set = db.workoutDao().setsOf(sessionId).single()
        assertEquals(listOf("Supino", "20kg"), listOf(set.exerciseName, set.load))
        assertEquals(10, set.reps)
        assertEquals(clock.nowMillis(), set.doneAt)
        assertEquals(exerciseId, session(sessionId).restExerciseId)
        assertEquals(clock.nowMillis() + 60_000, session(sessionId).restEndsAt)
    }

    @Test
    fun `duas marcacoes simultaneas da mesma serie gravam uma serie e um descanso`() = runBlocking {
        val (_, exerciseId, sessionId) = started(sets = 3)

        val results = List(4) { async(Dispatchers.Default) { workouts.markSet(sessionId, exerciseId, 1) } }.awaitAll()

        assertEquals(1, results.count { it })
        assertEquals(listOf(1), db.workoutDao().setsOf(sessionId).map { it.setNumber })
        assertEquals(clock.nowMillis() + 60_000, session(sessionId).restEndsAt)
    }

    @Test
    fun `serie fora de ordem nao grava`() = runBlocking {
        val (_, exerciseId, sessionId) = started(sets = 3)

        assertFalse(workouts.markSet(sessionId, exerciseId, 2))
        assertTrue(workouts.markSet(sessionId, exerciseId, 1))
        assertFalse(workouts.markSet(sessionId, exerciseId, 3))
        assertFalse(workouts.markSet(sessionId, exerciseId, 4))
        assertEquals(listOf(1), db.workoutDao().setsOf(sessionId).map { it.setNumber })
    }

    @Test
    fun `marcar em exercicio sem descanso ou com descanso zero nao abre descanso`() = runBlocking {
        val routineId = routine()
        val none = exercise(routineId, "Prancha", sets = 2, rest = null)
        val zero = exercise(routineId, "Abdominal", sets = 2, rest = 0, position = 1)
        val sessionId = workouts.start(routineId)!!.session.id

        workouts.markSet(sessionId, none, 1)
        assertNull(session(sessionId).restEndsAt)
        workouts.markSet(sessionId, zero, 1)
        assertNull(session(sessionId).restEndsAt)
    }

    @Test
    fun `a serie que completa o treino nao abre descanso e encerra o que havia`() = runBlocking {
        val (_, exerciseId, sessionId) = started(sets = 2)
        workouts.markSet(sessionId, exerciseId, 1)
        assertNotNull(session(sessionId).restEndsAt)

        workouts.markSet(sessionId, exerciseId, 2)

        assertNull(session(sessionId).restEndsAt)
        assertNull(session(sessionId).restExerciseId)
    }

    @Test
    fun `marcar outra serie troca o descanso em curso pelo novo`() = runBlocking {
        val routineId = routine()
        val a = exercise(routineId, "A", sets = 2, rest = 60)
        val b = exercise(routineId, "B", sets = 2, rest = 120, position = 1)
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.markSet(sessionId, a, 1)
        clock.advanceBy(Duration.ofSeconds(10))

        workouts.markSet(sessionId, b, 1)

        assertEquals(b, session(sessionId).restExerciseId)
        assertEquals(clock.nowMillis() + 120_000, session(sessionId).restEndsAt)
    }

    @Test
    fun `mais 30 s e pular so agem sobre descanso em curso`() = runBlocking {
        val (_, exerciseId, sessionId) = started(sets = 3)
        assertFalse("sem descanso", workouts.extendRest(sessionId))
        assertFalse("sem descanso", workouts.skipRest(sessionId))

        workouts.markSet(sessionId, exerciseId, 1)
        val end = session(sessionId).restEndsAt!!
        assertTrue(workouts.extendRest(sessionId))
        assertEquals(end + 30_000, session(sessionId).restEndsAt)

        assertTrue(workouts.skipRest(sessionId))
        assertNull(session(sessionId).restEndsAt)
        assertFalse(workouts.skipRest(sessionId))

        workouts.markSet(sessionId, exerciseId, 2)
        clock.advanceBy(Duration.ofSeconds(61))
        assertFalse("descanso que já venceu não está em curso", workouts.extendRest(sessionId))
        assertFalse(workouts.skipRest(sessionId))
    }

    // --- Desmarcar --------------------------------------------------------------------------------

    @Test
    fun `desmarcar so vale para a ultima serie do exercicio e cancela o descanso que veio dela`() = runBlocking {
        val (_, exerciseId, sessionId) = started(sets = 3)
        workouts.markSet(sessionId, exerciseId, 1)
        workouts.markSet(sessionId, exerciseId, 2)

        assertFalse("não é a última", workouts.unmarkSet(sessionId, exerciseId, 1))
        assertTrue(workouts.unmarkSet(sessionId, exerciseId, 2))

        assertEquals(listOf(1), db.workoutDao().setsOf(sessionId).map { it.setNumber })
        assertNull(session(sessionId).restEndsAt)
        assertTrue("a desmarcada volta a ser a próxima", workouts.markSet(sessionId, exerciseId, 2))
    }

    @Test
    fun `desmarcar num exercicio nao cancela o descanso que veio de outro`() = runBlocking {
        val routineId = routine()
        val a = exercise(routineId, "A", sets = 2, rest = 60)
        val b = exercise(routineId, "B", sets = 2, rest = 90, position = 1)
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.markSet(sessionId, a, 1)
        workouts.markSet(sessionId, b, 1)

        assertTrue(workouts.unmarkSet(sessionId, a, 1))

        assertEquals(b, session(sessionId).restExerciseId)
    }

    // --- Exercício editado ou apagado no meio ------------------------------------------------------

    @Test
    fun `exercicio editado ou apagado no meio - a serie feita guarda a copia e a regra nao quebra`() = runBlocking {
        val routineId = routine()
        val a = exercise(routineId, "Supino", sets = 2, rest = 60)
        val b = exercise(routineId, "Remada", sets = 1, rest = 60, position = 1)
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.markSet(sessionId, a, 1)
        workouts.markSet(sessionId, b, 1)

        db.exerciseItemDao().updateFields(a, "Supino inclinado", sets = 2, reps = 6, load = "30kg", restSeconds = 60, guide = "", catalogKey = null)
        db.exerciseItemDao().delete(db.exerciseItemDao().byRoutine(routineId).single { it.id == b })

        val kept = db.workoutDao().setsOf(sessionId)
        assertEquals(listOf("Supino", "Remada"), kept.map { it.exerciseName })
        assertFalse("o apagado não marca mais", workouts.markSet(sessionId, b, 2))
        assertTrue(workouts.unmarkSet(sessionId, b, 1))
        assertTrue(workouts.markSet(sessionId, a, 2))
        assertEquals("a série nova copia o cadastro de agora", "Supino inclinado", db.workoutDao().setsOf(sessionId).last().exerciseName)
        assertNotNull(workouts.finish(sessionId))
    }

    // --- Concluir e desfazer ----------------------------------------------------------------------

    @Test
    fun `concluir sem serie feita e recusado`() = runBlocking {
        val (routineId, _, sessionId) = started()

        assertNull(workouts.finish(sessionId))
        assertNull(session(sessionId).finishedAt)
        assertFalse(completedToday(routineId))
    }

    @Test
    fun `concluir rotina que ocorre hoje e esta aberta conclui uma vez so e limpa o descanso`() = runBlocking {
        val (routineId, exerciseId, sessionId) = started(sets = 3)
        workouts.markSet(sessionId, exerciseId, 1)
        clock.advanceBy(Duration.ofMinutes(5))

        val finish = workouts.finish(sessionId)!!

        assertEquals(today, finish.completedDay)
        assertTrue(completedToday(routineId))
        assertEquals(1, db.routineCompletionDao().all().size)
        val done = session(sessionId)
        assertEquals(clock.nowMillis(), done.finishedAt)
        assertNull(done.restEndsAt)
        assertNull(done.restExerciseId)
        assertNull(workouts.inProgress.first())
        assertEquals(sessionId, workouts.lastFinishedByRoutine.first()[routineId]?.id)
        assertNull("concluir de novo não vale", workouts.finish(sessionId))
        assertEquals(1, db.routineCompletionDao().all().size)
    }

    @Test
    fun `desfazer reabre a sessao e tira a conclusao que este concluir gravou`() = runBlocking {
        val (routineId, exerciseId, sessionId) = started()
        workouts.markSet(sessionId, exerciseId, 1)
        val finish = workouts.finish(sessionId)!!

        assertTrue(workouts.undoFinish(finish))

        assertNull(session(sessionId).finishedAt)
        assertFalse(completedToday(routineId))
        assertEquals(sessionId, workouts.inProgress.first()?.id)
        assertEquals("as séries ficam", 1, db.workoutDao().setsOf(sessionId).size)
        assertFalse("desfazer de novo não vale", workouts.undoFinish(finish))
    }

    @Test
    fun `rotina ja concluida hoje nao e tocada, e o desfazer mantem a conclusao`() = runBlocking {
        val (routineId, exerciseId, sessionId) = started()
        routines.complete(routineId, today)
        val before = db.routineCompletionDao().all()
        workouts.markSet(sessionId, exerciseId, 1)

        val finish = workouts.finish(sessionId)!!

        assertNull(finish.completedDay)
        assertEquals(before, db.routineCompletionDao().all())
        assertTrue(workouts.undoFinish(finish))
        assertEquals("a conclusão de antes fica", before, db.routineCompletionDao().all())
    }

    @Test
    fun `rotina pausada, excluida (arquivada), apagada ou que nao ocorre hoje nao e concluida`() = runBlocking {
        val paused = routine("Pausada", pausedAt = clock.nowMillis() - 1_000)
        // Excluída no meio do treino (iniciar uma excluída é recusado, A1 da W2).
        val archived = routine("Excluída")
        val ended = routine("Fora da vigência", endEpochDay = today.minusDays(1).toEpochDay())
        val gone = routine("Apagada")
        for (routineId in listOf(paused, archived, ended, gone)) {
            val exerciseId = exercise(routineId, "Supino", sets = 2, rest = 60)
            val sessionId = workouts.start(routineId)!!.session.id
            workouts.markSet(sessionId, exerciseId, 1)
            // Apagada de verdade (linha fora do banco): o app só arquiva, mas o treino não pode quebrar.
            if (routineId == gone) db.openHelper.writableDatabase.execSQL("DELETE FROM routines WHERE id = ?", arrayOf<Any>(gone))
            if (routineId == archived) {
                db.openHelper.writableDatabase.execSQL("UPDATE routines SET archivedAt = ? WHERE id = ?", arrayOf<Any>(clock.nowMillis() - 1_000, archived))
            }

            val finish = workouts.finish(sessionId)!!

            assertNull("rotina $routineId", finish.completedDay)
            assertNotNull("a sessão encerra mesmo assim", session(sessionId).finishedAt)
            assertTrue(workouts.undoFinish(finish))
            workouts.discard(sessionId)
        }
        assertTrue(db.routineCompletionDao().all().isEmpty())
    }

    @Test
    fun `virada de dia entre iniciar e concluir - vale o dia do concluir`() = runBlocking {
        clock.setLocal(LocalDateTime.of(2026, 11, 30, 23, 50))
        val (routineId, exerciseId, sessionId) = started()
        workouts.markSet(sessionId, exerciseId, 1)
        clock.setLocal(LocalDateTime.of(2026, 12, 1, 0, 10))

        val finish = workouts.finish(sessionId)!!

        val nextDay = LocalDate.of(2026, 12, 1)
        assertEquals(nextDay, finish.completedDay)
        assertEquals(listOf(nextDay.toEpochDay()), db.routineCompletionDao().all().map { it.epochDay })
        assertTrue(workouts.undoFinish(finish))
        assertTrue(db.routineCompletionDao().all().isEmpty())
        assertEquals(routineId, session(sessionId).routineId)
    }

    @Test
    fun `desfazer nao reabre se outro treino ja comecou`() = runBlocking {
        val (_, exerciseId, sessionId) = started()
        workouts.markSet(sessionId, exerciseId, 1)
        val finish = workouts.finish(sessionId)!!
        val other = workouts.start(routine("Outra"))!!
        assertTrue(other.created)

        assertFalse(workouts.undoFinish(finish))
        assertNotNull(session(sessionId).finishedAt)
    }

    // --- Descartar --------------------------------------------------------------------------------

    @Test
    fun `descartar apaga a sessao e as series, com o descanso, e nao conclui nada`() = runBlocking {
        val (routineId, exerciseId, sessionId) = started(sets = 3)
        workouts.markSet(sessionId, exerciseId, 1)

        assertTrue(workouts.discard(sessionId))

        assertNull(db.workoutDao().sessionById(sessionId))
        assertTrue(db.workoutDao().setsOf(sessionId).isEmpty())
        assertNull(workouts.inProgress.first())
        assertFalse(completedToday(routineId))
        assertFalse("não há o que descartar de novo", workouts.discard(sessionId))
        assertNotNull("depois de descartar, iniciar cria", workouts.start(routineId)?.takeIf { it.created })
    }

    @Test
    fun `treino encerrado nao e descartado nem marcado`() = runBlocking {
        val (_, exerciseId, sessionId) = started(sets = 3)
        workouts.markSet(sessionId, exerciseId, 1)
        workouts.finish(sessionId)!!

        assertFalse(workouts.discard(sessionId))
        assertFalse(workouts.markSet(sessionId, exerciseId, 2))
        assertFalse(workouts.unmarkSet(sessionId, exerciseId, 1))
        assertNotNull(db.workoutDao().sessionById(sessionId))
    }
}
