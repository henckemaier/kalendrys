package com.kalendrys.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.Routine
import com.kalendrys.app.data.local.entity.RoutineOverride
import com.kalendrys.app.domain.RoutineDays
import com.kalendrys.app.domain.RoutineKind
import com.kalendrys.app.domain.RoutineOverrideType
import com.kalendrys.app.testutil.FakeAppClock
import com.kalendrys.app.testutil.FakeRoutineAlarms
import com.kalendrys.app.testutil.FakeRoutineNotifications
import com.kalendrys.app.testutil.InMemoryRoutineCatchUpMark
import com.kalendrys.app.testutil.TEST_CREATED_AT
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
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
 * Casos extras do [WorkoutRepository] (v1.12.0, ADR-0004 5.2), além do [WorkoutRepositoryTest]:
 * concorrência em todas as operações (não só na marcação), relógio que anda para trás, virada de dia
 * e de fuso no concluir, exceções pontuais da rotina (pular, remarcar), rotina que muda de estado no
 * meio do treino, exercício que muda no meio, e o que o desfazer pode e não pode tocar.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WorkoutRepositoryExtrasTest {

    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")

    // Segunda, 30/11/2026, 10h.
    private val start = LocalDateTime.of(2026, 11, 30, 10, 0)
    private val today: LocalDate = start.toLocalDate()
    private val clock = FakeAppClock.at(start, zone)

    private lateinit var db: AppDatabase
    private lateinit var routines: RoutineRepository
    private lateinit var workouts: WorkoutRepository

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
        daysOfWeek: Int = RoutineDays.ALL,
        pausedAt: Long? = null,
        startEpochDay: Long? = null,
    ): Long = db.routineDao().insert(
        Routine(
            title = title, startMinute = 6 * 60, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT,
            daysOfWeek = daysOfWeek, pausedAt = pausedAt, startEpochDay = startEpochDay,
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

    private suspend fun numbers(sessionId: Long, exerciseId: Long) =
        db.workoutDao().setsOf(sessionId).filter { it.exerciseId == exerciseId }.map { it.setNumber }.sorted()

    private suspend fun completedDays(routineId: Long): List<LocalDate> =
        db.routineCompletionDao().all().filter { it.routineId == routineId }.map { LocalDate.ofEpochDay(it.epochDay) }.sorted()

    /** Treino de um exercício com descanso, iniciado. */
    private suspend fun started(sets: Int = 3, rest: Int? = 60, daysOfWeek: Int = RoutineDays.ALL): Triple<Long, Long, Long> {
        val routineId = routine(daysOfWeek = daysOfWeek)
        val exerciseId = exercise(routineId, "Supino", sets, rest)
        val sessionId = workouts.start(routineId)!!.session.id
        return Triple(routineId, exerciseId, sessionId)
    }

    /** Treino iniciado, com uma série feita: pronto para concluir. */
    private suspend fun readyToFinish(daysOfWeek: Int = RoutineDays.ALL): Triple<Long, Long, Long> {
        val result = started(daysOfWeek = daysOfWeek)
        assertTrue(workouts.markSet(result.third, result.second, 1))
        return result
    }

    // --- Iniciar ----------------------------------------------------------------------------------

    @Test
    fun `iniciar a mesma rotina de novo, ou uma inexistente, com treino em andamento devolve o que existe`() = runBlocking {
        val routineId = routine()
        val first = workouts.start(routineId)!!

        val again = workouts.start(routineId)!!
        val missing = workouts.start(404)

        assertFalse(again.created)
        assertEquals(first.session.id, again.session.id)
        assertEquals("com treino em andamento a resposta é sempre o que existe", first.session.id, missing?.session?.id)
        assertEquals(1, db.workoutDao().allSessions().size)
    }

    @Test
    fun `iniciar vale em qualquer dia - rotina pausada, fora do dia da semana ou ainda fora da vigencia`() = runBlocking {
        val cases = listOf(
            routine("Pausada", pausedAt = clock.nowMillis() - 1_000),
            routine("Só de domingo", daysOfWeek = RoutineDays.bit(DayOfWeek.SUNDAY)),
            routine("Começa mês que vem", startEpochDay = today.plusDays(30).toEpochDay()),
        )
        for (routineId in cases) {
            val result = workouts.start(routineId)!!

            assertTrue("rotina $routineId", result.created)
            assertEquals(routineId, result.session.routineId)
            assertTrue(workouts.discard(result.session.id))
        }
    }

    @Test
    fun `treino encerrado nao impede iniciar outro, e o nome copiado nao muda quando a rotina e renomeada`() = runBlocking {
        val (routineId, _, sessionId) = readyToFinish()
        assertNotNull(workouts.finish(sessionId))
        db.openHelper.writableDatabase.execSQL("UPDATE routines SET title = 'Renomeada' WHERE id = ?", arrayOf<Any>(routineId))

        val next = workouts.start(routineId)!!

        assertTrue(next.created)
        assertEquals("Renomeada", next.session.routineName)
        assertEquals("o histórico guarda o nome de quando foi feito", "Força", session(sessionId).routineName)
        assertEquals(sessionId, workouts.lastFinishedByRoutine.first()[routineId]?.id)
    }

    // --- Marcar -----------------------------------------------------------------------------------

    @Test
    fun `marcacao invalida nao grava nem mexe no descanso em curso`() = runBlocking {
        val (_, exerciseId, sessionId) = started()
        val otherRoutine = routine("Outra")
        val foreign = exercise(otherRoutine, "De outra rotina", sets = 2, rest = 30)
        assertTrue(workouts.markSet(sessionId, exerciseId, 1))
        val before = session(sessionId)

        assertFalse("número zero", workouts.markSet(sessionId, exerciseId, 0))
        assertFalse("número negativo", workouts.markSet(sessionId, exerciseId, -1))
        assertFalse("série além das cadastradas", workouts.markSet(sessionId, exerciseId, 4))
        assertFalse("exercício de outra rotina", workouts.markSet(sessionId, foreign, 1))
        assertFalse("exercício inexistente", workouts.markSet(sessionId, 404, 1))
        assertFalse("sessão inexistente", workouts.markSet(404, exerciseId, 2))

        assertEquals(before, session(sessionId))
        assertEquals(1, db.workoutDao().allSets().size)
    }

    @Test
    fun `marcacoes simultaneas em exercicios diferentes gravam as duas series e um descanso so, o de uma delas`() = runBlocking {
        val routineId = routine()
        val a = exercise(routineId, "A", sets = 3, rest = 60)
        val b = exercise(routineId, "B", sets = 3, rest = 90, position = 1)
        val sessionId = workouts.start(routineId)!!.session.id

        val results = listOf(
            async(Dispatchers.Default) { workouts.markSet(sessionId, a, 1) },
            async(Dispatchers.Default) { workouts.markSet(sessionId, b, 1) },
        ).awaitAll()

        assertEquals(listOf(true, true), results)
        assertEquals(2, db.workoutDao().setsOf(sessionId).size)
        val rest = session(sessionId)
        val expectedEnd = mapOf(a to clock.nowMillis() + 60_000, b to clock.nowMillis() + 90_000)
        assertEquals("o descanso é inteiro de UMA das marcações", expectedEnd[rest.restExerciseId], rest.restEndsAt)
    }

    @Test
    fun `muitas marcacoes concorrentes - cada exercicio fica com as series 1 a N, sem buraco nem repetida`() = runBlocking {
        val routineId = routine()
        val exercises = listOf(exercise(routineId, "A", sets = 4, rest = 60), exercise(routineId, "B", sets = 3, rest = null, position = 1), exercise(routineId, "C", sets = 5, rest = 0, position = 2))
        val sessionId = workouts.start(routineId)!!.session.id

        // Cada série de cada exercício é tentada por três toques ao mesmo tempo, fora de ordem.
        val attempts = exercises.flatMap { id -> (1..6).flatMap { n -> List(3) { id to n } } }.shuffled(kotlin.random.Random(52))
        val results = attempts.map { (id, n) -> async(Dispatchers.Default) { workouts.markSet(sessionId, id, n) } }.awaitAll()

        val sets = db.workoutDao().setsOf(sessionId)
        assertEquals("cada 'gravou' é uma linha", results.count { it }, sets.size)
        for (id in exercises) {
            val done = numbers(sessionId, id)
            assertEquals("exercício $id: séries em ordem, sem buraco nem repetida", (1..done.size).toList(), done)
        }
        assertTrue("nenhuma série acima das cadastradas", numbers(sessionId, exercises[0]).size <= 4 && numbers(sessionId, exercises[1]).size <= 3 && numbers(sessionId, exercises[2]).size <= 5)
    }

    @Test
    fun `a serie nova copia o cadastro de agora - repeticoes, carga e descanso editados no meio`() = runBlocking {
        val (_, exerciseId, sessionId) = started()
        workouts.markSet(sessionId, exerciseId, 1)
        db.exerciseItemDao().updateFields(exerciseId, "Supino", sets = 3, reps = 6, load = null, restSeconds = 15, guide = "", catalogKey = null)
        clock.advanceBy(Duration.ofSeconds(5))

        assertTrue(workouts.markSet(sessionId, exerciseId, 2))

        val sets = db.workoutDao().setsOf(sessionId).sortedBy { it.setNumber }
        assertEquals(listOf(10 to "20kg", 6 to null), sets.map { it.reps to it.load })
        assertEquals("o descanso é o cadastrado agora", clock.nowMillis() + 15_000, session(sessionId).restEndsAt)
    }

    @Test
    fun `series cadastradas diminuem no meio - o que passou nao e mais marcado, mas ainda se desmarca da ultima para tras`() = runBlocking {
        val (_, exerciseId, sessionId) = started(sets = 3)
        (1..3).forEach { assertTrue(workouts.markSet(sessionId, exerciseId, it)) }
        db.exerciseItemDao().updateFields(exerciseId, "Supino", sets = 1, reps = 10, load = "20kg", restSeconds = 60, guide = "", catalogKey = null)

        assertFalse(workouts.markSet(sessionId, exerciseId, 4))
        assertFalse("a 2 não é a última feita", workouts.unmarkSet(sessionId, exerciseId, 2))
        assertTrue(workouts.unmarkSet(sessionId, exerciseId, 3))
        assertTrue(workouts.unmarkSet(sessionId, exerciseId, 2))
        assertFalse("com uma série cadastrada, a 2 não volta", workouts.markSet(sessionId, exerciseId, 2))
        assertEquals(listOf(1), numbers(sessionId, exerciseId))
    }

    @Test
    fun `exercicio acrescentado depois de tudo feito - o treino volta a ter serie e descanso`() = runBlocking {
        val (routineId, exerciseId, sessionId) = started(sets = 1)
        assertTrue(workouts.markSet(sessionId, exerciseId, 1))
        assertNull("a série que completa o treino não descansa", session(sessionId).restEndsAt)

        val added = exercise(routineId, "Remada", sets = 2, rest = 45, position = 1)

        assertTrue(workouts.markSet(sessionId, added, 1))
        assertEquals(added, session(sessionId).restExerciseId)
        assertEquals(clock.nowMillis() + 45_000, session(sessionId).restEndsAt)
        assertTrue(workouts.markSet(sessionId, added, 2))
        assertNull("agora sim acabou", session(sessionId).restEndsAt)
    }

    @Test
    fun `serie de exercicio apagado nao impede o treino de acabar nem de concluir`() = runBlocking {
        val routineId = routine()
        val a = exercise(routineId, "Supino", sets = 2, rest = 60)
        val b = exercise(routineId, "Remada", sets = 3, rest = 60, position = 1)
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.markSet(sessionId, b, 1)
        db.exerciseItemDao().delete(db.exerciseItemDao().byRoutine(routineId).single { it.id == b })

        assertTrue(workouts.markSet(sessionId, a, 1))
        assertNotNull("ainda falta a série 2 do que sobrou", session(sessionId).restEndsAt)
        assertTrue(workouts.markSet(sessionId, a, 2))
        assertNull("o que sobrou acabou: sem descanso", session(sessionId).restEndsAt)

        assertNotNull(workouts.finish(sessionId))
        assertEquals("a série do apagado fica no histórico", listOf("Remada", "Supino", "Supino"), db.workoutDao().setsOf(sessionId).map { it.exerciseName })
    }

    @Test
    fun `todos os exercicios apagados no meio - nada mais marca, mas o treino com serie feita ainda conclui`() = runBlocking {
        val (routineId, exerciseId, sessionId) = readyToFinish()
        db.exerciseItemDao().deleteByRoutine(routineId)

        assertFalse(workouts.markSet(sessionId, exerciseId, 2))
        assertNotNull(workouts.finish(sessionId))
        assertEquals(listOf(today), completedDays(routineId))
    }

    // --- Relógio que anda para trás ---------------------------------------------------------------

    @Test
    fun `relogio para tras entre as series - a ordem e a do numero e o descanso sai do agora novo`() = runBlocking {
        val (_, exerciseId, sessionId) = started(sets = 3)
        workouts.markSet(sessionId, exerciseId, 1)
        clock.advanceBy(Duration.ofHours(-2))

        assertTrue(workouts.markSet(sessionId, exerciseId, 2))

        val sets = db.workoutDao().setsOf(sessionId).associate { it.setNumber to it.doneAt }
        assertTrue("a série 2 ficou com instante anterior ao da 1", sets.getValue(2) < sets.getValue(1))
        assertEquals(clock.nowMillis() + 60_000, session(sessionId).restEndsAt)
        assertFalse("a desmarcável é a de maior número, não a de instante mais recente", workouts.unmarkSet(sessionId, exerciseId, 1))
        assertTrue(workouts.unmarkSet(sessionId, exerciseId, 2))
        assertTrue(workouts.markSet(sessionId, exerciseId, 2))
        assertTrue(workouts.markSet(sessionId, exerciseId, 3))
    }

    @Test
    fun `relogio para tras durante o descanso - ele continua em curso e pular e mais 30 s agem`() = runBlocking {
        val (_, exerciseId, sessionId) = started()
        workouts.markSet(sessionId, exerciseId, 1)
        val end = session(sessionId).restEndsAt!!
        clock.advanceBy(Duration.ofMinutes(-10))

        assertTrue(workouts.extendRest(sessionId))
        assertEquals(end + 30_000, session(sessionId).restEndsAt)
        assertTrue(workouts.skipRest(sessionId))
        assertNull(session(sessionId).restEndsAt)
    }

    @Test
    fun `relogio para tras antes de concluir - o treino encerra, mesmo com fim anterior ao inicio, e vale como ultimo`() = runBlocking {
        val (routineId, _, sessionId) = readyToFinish()
        clock.advanceBy(Duration.ofHours(-3)) // 07h do mesmo dia

        val finish = workouts.finish(sessionId)!!

        val done = session(sessionId)
        assertEquals(clock.nowMillis(), done.finishedAt)
        assertTrue(done.finishedAt!! < done.startedAt)
        assertEquals(today, finish.completedDay)
        assertNull(workouts.inProgress.first())
        assertEquals(sessionId, workouts.lastFinishedByRoutine.first()[routineId]?.id)
        assertTrue(workouts.undoFinish(finish))
    }

    // --- Descanso ---------------------------------------------------------------------------------

    @Test
    fun `no instante exato do fim o descanso ja nao esta em curso, um milissegundo antes ainda esta`() = runBlocking {
        val (_, exerciseId, sessionId) = started()
        workouts.markSet(sessionId, exerciseId, 1)
        val end = session(sessionId).restEndsAt!!

        clock.advanceTo(end - 1)
        assertTrue(workouts.extendRest(sessionId))
        clock.advanceTo(end + 30_000)
        assertFalse(workouts.extendRest(sessionId))
        assertFalse(workouts.skipRest(sessionId))
        assertEquals("o fim vencido fica como estava, até a próxima marcação", end + 30_000, session(sessionId).restEndsAt)
    }

    @Test
    fun `mais 30 s varias vezes soma, e a sessao em andamento observada traz o descanso`() = runBlocking {
        val (_, exerciseId, sessionId) = started()
        workouts.markSet(sessionId, exerciseId, 1)
        val end = session(sessionId).restEndsAt!!

        repeat(4) { assertTrue(workouts.extendRest(sessionId)) }

        val observed = workouts.inProgress.first()!!
        assertEquals(end + 120_000, observed.restEndsAt)
        assertEquals(exerciseId, observed.restExerciseId)
        assertEquals(1, workouts.observeSets(sessionId).first().size)
    }

    @Test
    fun `pular e mais 30 s simultaneos - o descanso acaba ou anda 30 s, nunca fica pela metade`() = runBlocking {
        val (_, exerciseId, sessionId) = started()
        workouts.markSet(sessionId, exerciseId, 1)

        val (skipped, _) = listOf(
            async(Dispatchers.Default) { workouts.skipRest(sessionId) },
            async(Dispatchers.Default) { workouts.extendRest(sessionId) },
        ).awaitAll()

        // Pular sempre vence no fim: se o +30 s veio antes, o pular encerra; se veio depois, não age.
        assertTrue(skipped)
        val after = session(sessionId)
        assertNull(after.restEndsAt)
        assertNull(after.restExerciseId)
        assertFalse(workouts.extendRest(sessionId))
    }

    // --- Desmarcar --------------------------------------------------------------------------------

    @Test
    fun `desmarcar invalido nao tira nada`() = runBlocking {
        val (_, exerciseId, sessionId) = started()
        workouts.markSet(sessionId, exerciseId, 1)
        val before = session(sessionId)

        assertFalse("série que não foi feita", workouts.unmarkSet(sessionId, exerciseId, 2))
        assertFalse("número zero", workouts.unmarkSet(sessionId, exerciseId, 0))
        assertFalse("exercício sem série", workouts.unmarkSet(sessionId, 404, 1))
        assertFalse("sessão inexistente", workouts.unmarkSet(404, exerciseId, 1))

        assertEquals(before, session(sessionId))
        assertEquals(listOf(1), numbers(sessionId, exerciseId))
    }

    @Test
    fun `dois desmarcar simultaneos da ultima serie tiram uma serie so`() = runBlocking {
        val (_, exerciseId, sessionId) = started(sets = 3)
        (1..3).forEach { workouts.markSet(sessionId, exerciseId, it) }

        val results = List(4) { async(Dispatchers.Default) { workouts.unmarkSet(sessionId, exerciseId, 3) } }.awaitAll()

        assertEquals(1, results.count { it })
        assertEquals(listOf(1, 2), numbers(sessionId, exerciseId))
    }

    @Test
    fun `desmarcar a serie que veio antes de uma marcacao sem descanso nao ressuscita descanso nenhum`() = runBlocking {
        val routineId = routine()
        val a = exercise(routineId, "A", sets = 2, rest = 60)
        val b = exercise(routineId, "B", sets = 2, rest = null, position = 1)
        val sessionId = workouts.start(routineId)!!.session.id
        workouts.markSet(sessionId, a, 1)
        workouts.markSet(sessionId, b, 1) // sem descanso: encerra o de A

        assertTrue(workouts.unmarkSet(sessionId, b, 1))
        assertNull(session(sessionId).restEndsAt)
        assertTrue(workouts.unmarkSet(sessionId, a, 1))
        assertNull(session(sessionId).restEndsAt)
        assertTrue(db.workoutDao().setsOf(sessionId).isEmpty())
        assertNull("sem série, concluir volta a ser recusado", workouts.finish(sessionId))
    }

    // --- Concluir ---------------------------------------------------------------------------------

    @Test
    fun `concluir simultaneos - um so conclui e a rotina ganha uma conclusao so`() = runBlocking {
        val (routineId, _, sessionId) = readyToFinish()

        val results = List(4) { async(Dispatchers.Default) { workouts.finish(sessionId) } }.awaitAll()

        assertEquals(1, results.count { it != null })
        assertEquals(today, results.filterNotNull().single().completedDay)
        assertEquals(listOf(today), completedDays(routineId))
    }

    @Test
    fun `concluir e marcar simultaneos - a serie entra antes do fim ou nao entra`() = runBlocking {
        val (_, exerciseId, sessionId) = readyToFinish()

        val (finished, marked) = listOf(
            async(Dispatchers.Default) { workouts.finish(sessionId) != null },
            async(Dispatchers.Default) { workouts.markSet(sessionId, exerciseId, 2) },
        ).awaitAll()

        assertTrue(finished)
        assertEquals(if (marked) listOf(1, 2) else listOf(1), numbers(sessionId, exerciseId))
        val done = session(sessionId)
        assertNotNull(done.finishedAt)
        assertNull("treino encerrado nunca fica com descanso em curso", done.restEndsAt)
        assertNull(done.restExerciseId)
    }

    @Test
    fun `ocorrencia de hoje pulada ou remarcada para outro dia - concluir o treino nao conclui a rotina`() = runBlocking {
        for (type in listOf(RoutineOverrideType.SKIP, RoutineOverrideType.RESCHEDULE)) {
            val (routineId, _, sessionId) = readyToFinish()
            db.routineOverrideDao().insert(
                RoutineOverride(
                    routineId = routineId, epochDay = today.toEpochDay(), type = type,
                    newEpochDay = today.plusDays(1).toEpochDay().takeIf { type == RoutineOverrideType.RESCHEDULE },
                    createdAt = TEST_CREATED_AT,
                ),
            )

            val finish = workouts.finish(sessionId)!!

            assertNull(type, finish.completedDay)
            assertTrue(type, completedDays(routineId).isEmpty())
        }
    }

    @Test
    fun `ocorrencia remarcada PARA hoje, ou so de horario - concluir o treino conclui a rotina`() = runBlocking {
        // Rotina só de domingo, com a ocorrência de domingo 29/11 remarcada para hoje (segunda).
        val (sundayOnly, _, movedSession) = readyToFinish(daysOfWeek = RoutineDays.bit(DayOfWeek.SUNDAY))
        db.routineOverrideDao().insert(
            RoutineOverride(
                routineId = sundayOnly, epochDay = today.minusDays(1).toEpochDay(), type = RoutineOverrideType.RESCHEDULE,
                newEpochDay = today.toEpochDay(), createdAt = TEST_CREATED_AT,
            ),
        )
        assertEquals(today, workouts.finish(movedSession)!!.completedDay)

        // Rotina de hoje com só o horário remarcado: continua sendo de hoje.
        val (sameDay, _, sameDaySession) = readyToFinish()
        db.routineOverrideDao().insert(
            RoutineOverride(routineId = sameDay, epochDay = today.toEpochDay(), type = RoutineOverrideType.RESCHEDULE, newStartMinute = 20 * 60, createdAt = TEST_CREATED_AT),
        )
        assertEquals(today, workouts.finish(sameDaySession)!!.completedDay)

        assertEquals(listOf(today), completedDays(sundayOnly))
        assertEquals(listOf(today), completedDays(sameDay))
    }

    @Test
    fun `rotina que nao e de hoje pelo dia da semana ou pela vigencia - nao e tocada`() = runBlocking {
        val notToday = routine("Só de domingo", daysOfWeek = RoutineDays.bit(DayOfWeek.SUNDAY))
        val future = routine("Começa amanhã", startEpochDay = today.plusDays(1).toEpochDay())
        for (routineId in listOf(notToday, future)) {
            val exerciseId = exercise(routineId, "Supino", sets = 2, rest = 60)
            val sessionId = workouts.start(routineId)!!.session.id
            workouts.markSet(sessionId, exerciseId, 1)

            val finish = workouts.finish(sessionId)!!

            assertNull("rotina $routineId", finish.completedDay)
            assertNotNull(session(sessionId).finishedAt)
        }
        assertTrue(db.routineCompletionDao().all().isEmpty())
    }

    @Test
    fun `rotina pausada ou excluida DURANTE o treino nao e concluida, e retomada antes do fim e`() = runBlocking {
        val (paused, _, pausedSession) = readyToFinish()
        routines.pause(db.routineDao().byId(paused)!!)
        assertNull(workouts.finish(pausedSession)!!.completedDay)

        val (archived, _, archivedSession) = readyToFinish()
        routines.archive(db.routineDao().byId(archived)!!)
        assertNull(workouts.finish(archivedSession)!!.completedDay)

        val (resumed, _, resumedSession) = readyToFinish()
        routines.pause(db.routineDao().byId(resumed)!!)
        routines.resume(db.routineDao().byId(resumed)!!)
        assertEquals(today, workouts.finish(resumedSession)!!.completedDay)

        assertTrue(completedDays(paused).isEmpty())
        assertTrue(completedDays(archived).isEmpty())
        assertEquals(listOf(today), completedDays(resumed))
    }

    @Test
    fun `concluir nao mexe na conclusao de outros dias nem na de outras rotinas`() = runBlocking {
        val other = routine("Outra")
        routines.complete(other, today)
        val (routineId, _, sessionId) = readyToFinish()
        routines.complete(routineId, today.minusDays(1))

        val finish = workouts.finish(sessionId)!!

        assertEquals(today, finish.completedDay)
        assertEquals(listOf(today.minusDays(1), today), completedDays(routineId))
        assertEquals(listOf(today), completedDays(other))

        assertTrue(workouts.undoFinish(finish))

        assertEquals("o desfazer tira só o dia que este concluir gravou", listOf(today.minusDays(1)), completedDays(routineId))
        assertEquals(listOf(today), completedDays(other))
    }

    // --- Virada de dia e fuso ---------------------------------------------------------------------

    @Test
    fun `treino iniciado no dia da rotina e concluido depois da meia-noite, quando ja nao e dia dela - nao conclui`() = runBlocking {
        clock.setLocal(LocalDateTime.of(2026, 11, 30, 23, 50))
        val (routineId, exerciseId, sessionId) = started(daysOfWeek = RoutineDays.bit(DayOfWeek.MONDAY))
        workouts.markSet(sessionId, exerciseId, 1)
        clock.setLocal(LocalDateTime.of(2026, 12, 1, 0, 0))

        val finish = workouts.finish(sessionId)!!

        assertNull("vale o dia do concluir (terça), e terça não é dia dela", finish.completedDay)
        assertTrue(completedDays(routineId).isEmpty())
    }

    @Test
    fun `treino iniciado na vespera e concluido no primeiro instante do dia da rotina - conclui o dia novo`() = runBlocking {
        clock.setLocal(LocalDateTime.of(2026, 11, 30, 23, 59, 59))
        val (routineId, exerciseId, sessionId) = started(daysOfWeek = RoutineDays.bit(DayOfWeek.TUESDAY))
        workouts.markSet(sessionId, exerciseId, 1)
        clock.advanceBy(Duration.ofMillis(999))
        val early = workouts.finish(sessionId)!!
        assertNull("às 23h59min59,999 ainda é segunda", early.completedDay)
        assertTrue(workouts.undoFinish(early))
        clock.advanceBy(Duration.ofMillis(1))

        val finish = workouts.finish(sessionId)!!

        assertEquals(LocalDate.of(2026, 12, 1), finish.completedDay)
        assertEquals(listOf(LocalDate.of(2026, 12, 1)), completedDays(routineId))
    }

    @Test
    fun `desfazer depois da meia-noite tira a conclusao do dia em que o treino foi concluido`() = runBlocking {
        clock.setLocal(LocalDateTime.of(2026, 11, 30, 23, 58))
        val (routineId, _, sessionId) = readyToFinish()
        val finish = workouts.finish(sessionId)!!
        assertEquals(today, finish.completedDay)
        clock.setLocal(LocalDateTime.of(2026, 12, 1, 0, 3))
        routines.complete(routineId, LocalDate.of(2026, 12, 1)) // a de terça, feita na Hoje

        assertTrue(workouts.undoFinish(finish))

        assertEquals("sai a de segunda; a de terça não é deste treino", listOf(LocalDate.of(2026, 12, 1)), completedDays(routineId))
    }

    @Test
    fun `o dia do concluir e o do fuso em uso no momento`() = runBlocking {
        // 23h30 de segunda em São Paulo já é terça em Tóquio.
        clock.setLocal(LocalDateTime.of(2026, 11, 30, 23, 30))
        val (routineId, _, sessionId) = readyToFinish()
        clock.zoneId = ZoneId.of("Asia/Tokyo")

        val finish = workouts.finish(sessionId)!!

        assertEquals(LocalDate.of(2026, 12, 1), finish.completedDay)
        assertEquals(listOf(LocalDate.of(2026, 12, 1)), completedDays(routineId))
    }

    // --- Desfazer ---------------------------------------------------------------------------------

    @Test
    fun `desfazer simultaneos reabrem uma vez so`() = runBlocking {
        val (routineId, _, sessionId) = readyToFinish()
        val finish = workouts.finish(sessionId)!!

        val results = List(4) { async(Dispatchers.Default) { workouts.undoFinish(finish) } }.awaitAll()

        assertEquals(1, results.count { it })
        assertNull(session(sessionId).finishedAt)
        assertTrue(completedDays(routineId).isEmpty())
    }

    @Test
    fun `depois de desfazer o treino segue - marca, descansa e conclui de novo, com uma conclusao so`() = runBlocking {
        val (routineId, exerciseId, sessionId) = readyToFinish()
        val first = workouts.finish(sessionId)!!
        assertTrue(workouts.undoFinish(first))
        assertNull("reaberto sem descanso em curso", session(sessionId).restEndsAt)

        assertTrue(workouts.markSet(sessionId, exerciseId, 2))
        assertNotNull(session(sessionId).restEndsAt)
        clock.advanceBy(Duration.ofMinutes(1))
        val second = workouts.finish(sessionId)!!

        assertEquals(today, second.completedDay)
        assertEquals(listOf(today), completedDays(routineId))
        assertEquals(clock.nowMillis(), session(sessionId).finishedAt)
        assertEquals(listOf(1, 2), numbers(sessionId, exerciseId))
    }

    @Test
    fun `desfazer volta a valer quando o outro treino foi descartado, e nao vale para sessao que sumiu`() = runBlocking {
        val (_, _, sessionId) = readyToFinish()
        val finish = workouts.finish(sessionId)!!
        val other = workouts.start(routine("Outra"))!!.session.id
        assertFalse(workouts.undoFinish(finish))

        assertTrue(workouts.discard(other))
        assertTrue(workouts.undoFinish(finish))
        assertEquals(sessionId, workouts.inProgress.first()?.id)

        assertTrue(workouts.discard(sessionId))
        assertFalse("a sessão não existe mais", workouts.undoFinish(finish))
        assertTrue(db.workoutDao().allSessions().isEmpty())
    }

    @Test
    fun `desfazer com a rotina ja apagada reabre a sessao sem quebrar`() = runBlocking {
        val (routineId, _, sessionId) = readyToFinish()
        val finish = workouts.finish(sessionId)!!
        assertEquals(today, finish.completedDay)
        db.openHelper.writableDatabase.execSQL("DELETE FROM routines WHERE id = ?", arrayOf<Any>(routineId))

        assertTrue(workouts.undoFinish(finish))

        assertNull(session(sessionId).finishedAt)
        assertTrue(completedDays(routineId).isEmpty())
    }

    // --- Descartar --------------------------------------------------------------------------------

    @Test
    fun `descartar nao tira a conclusao que a rotina ja tinha, e descartar simultaneos descartam uma vez`() = runBlocking {
        val (routineId, _, sessionId) = readyToFinish()
        routines.complete(routineId, today)

        val results = List(4) { async(Dispatchers.Default) { workouts.discard(sessionId) } }.awaitAll()

        assertEquals(1, results.count { it })
        assertEquals(listOf(today), completedDays(routineId))
        assertTrue(db.workoutDao().allSets().isEmpty())
        assertNull(workouts.lastFinishedByRoutine.first()[routineId])
    }

    @Test
    fun `descartar um treino nao apaga o historico dos outros`() = runBlocking {
        val (routineId, _, firstSession) = readyToFinish()
        assertNotNull(workouts.finish(firstSession))
        val second = workouts.start(routineId)!!.session.id
        val exerciseId = db.exerciseItemDao().byRoutine(routineId).single().id
        workouts.markSet(second, exerciseId, 1)

        assertTrue(workouts.discard(second))

        assertEquals(listOf(firstSession), db.workoutDao().allSessions().map { it.id })
        assertEquals(1, db.workoutDao().setsOf(firstSession).size)
        assertEquals(firstSession, workouts.lastFinishedByRoutine.first()[routineId]?.id)
    }
}
