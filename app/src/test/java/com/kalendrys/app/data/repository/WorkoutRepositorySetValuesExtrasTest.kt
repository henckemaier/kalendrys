package com.kalendrys.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.Routine
import com.kalendrys.app.data.local.entity.WorkoutSession
import com.kalendrys.app.domain.RoutineKind
import com.kalendrys.app.domain.SetValues
import com.kalendrys.app.testutil.FakeAppClock
import com.kalendrys.app.testutil.FakeRoutineAlarms
import com.kalendrys.app.testutil.FakeRoutineNotifications
import com.kalendrys.app.testutil.InMemoryRoutineCatchUpMark
import com.kalendrys.app.testutil.TEST_CREATED_AT
import java.time.Duration
import java.time.LocalDateTime
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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

/** Uma série como o modelo a guarda: repetições, peso e a hora em que foi feita. */
private data class SetRec(val reps: Int, val load: String?, val at: Long)

/**
 * Modelo independente do treino com valores por série (v1.13.0, ADR-0005 14.8): séries em ordem, descanso,
 * corrigir, concluir e desfazer, e o "último treino concluído" de onde parte o peso (P87). Não usa as regras
 * do app: a conta é refeita aqui.
 */
private class SetValuesModel(val exercises: List<ExerciseItem>) {
    var open = false
    var sets = mapOf<Pair<Long, Int>, SetRec>()
    var restEnd: Long? = null
    var restExercise: Long? = null
    var last = mapOf<Pair<Long, Int>, SetRec>()

    /** O último concluir, enquanto pode ser desfeito: as séries dele e o "último treino" de antes dele. */
    var ticket: Pair<Map<Pair<Long, Int>, SetRec>, Map<Pair<Long, Int>, SetRec>>? = null

    private fun numbers(exerciseId: Long) = sets.keys.filter { it.first == exerciseId }.map { it.second }.toSet()

    fun next(e: ExerciseItem): Int? = (1..e.sets).firstOrNull { it !in numbers(e.id) }

    fun lastDone(e: ExerciseItem): Int? = numbers(e.id).maxOrNull()

    private fun complete() = exercises.all { next(it) == null }

    private fun clearRest() {
        restEnd = null
        restExercise = null
    }

    fun norm(reps: Int, load: String?): Pair<Int, String?> = reps.coerceIn(1, 999) to load?.trim()?.takeIf { it.isNotEmpty() }

    fun starting(e: ExerciseItem, n: Int): Pair<Int, String?> {
        val previous = last.filterKeys { it.first == e.id }
        val chosen = previous[e.id to n] ?: previous.maxByOrNull { it.key.second }?.value
        val load = chosen?.load?.takeIf { it.isNotBlank() } ?: e.load
        return norm(e.reps, load)
    }

    fun start(): Boolean {
        if (open) return false
        open = true
        sets = emptyMap()
        clearRest()
        return true
    }

    fun mark(e: ExerciseItem, n: Int, values: Pair<Int, String?>?, now: Long): Boolean {
        if (!open || next(e) != n) return false
        val recorded = if (values != null) norm(values.first, values.second) else starting(e, n)
        sets = sets + ((e.id to n) to SetRec(recorded.first, recorded.second, now))
        val rest = e.restSeconds?.takeIf { it > 0 }
        if (rest != null && !complete()) {
            restEnd = now + rest * 1_000L
            restExercise = e.id
        } else {
            clearRest()
        }
        return true
    }

    fun unmark(e: ExerciseItem, n: Int): Boolean {
        if (!open || lastDone(e) != n) return false
        sets = sets - (e.id to n)
        if (restExercise == e.id) clearRest()
        return true
    }

    fun correct(e: ExerciseItem, n: Int, values: Pair<Int, String?>): Boolean {
        val old = sets[e.id to n]
        if (!open || old == null) return false
        val v = norm(values.first, values.second)
        sets = sets + ((e.id to n) to SetRec(v.first, v.second, old.at))
        return true
    }

    fun skip(now: Long): Boolean {
        val end = restEnd
        if (!open || end == null || end <= now) return false
        clearRest()
        return true
    }

    fun extend(now: Long): Boolean {
        val end = restEnd
        if (!open || end == null || end <= now) return false
        restEnd = end + 30_000L
        return true
    }

    fun finish(): Boolean {
        if (!open || sets.isEmpty()) return false
        ticket = sets to last
        last = sets
        open = false
        sets = emptyMap()
        clearRest()
        return true
    }

    fun undo(): Boolean {
        val t = ticket
        if (open || t == null) return false
        sets = t.first
        last = t.second
        open = true
        ticket = null
        return true
    }

    fun discard(): Boolean {
        if (!open) return false
        open = false
        sets = emptyMap()
        clearRest()
        return true
    }
}

/**
 * O repositório do treino na T1 das páginas (v1.13.0, ADR-0005 14.8), além do que a entrega já cobre:
 * concorrência (toques seguidos, marcar com corrigir, corrigir com desmarcar e com concluir), a cadeia do
 * peso de partida de treino em treino (P87), pesos em formatos estranhos, o relógio, "o modo treino nunca
 * altera a rotina" e uma simulação longa contra um modelo independente (regressão da v1.12.0: séries em
 * ordem, descanso, concluir e desfazer).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WorkoutRepositorySetValuesExtrasTest {

    private lateinit var db: AppDatabase
    private lateinit var workouts: WorkoutRepository
    private val clock = FakeAppClock.at(LocalDateTime.of(2026, 12, 3, 10, 0))

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val routines = RoutineRepository(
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

    private suspend fun routine(title: String = "Força"): Long = db.routineDao().insert(
        Routine(title = title, startMinute = 6 * 60, kind = RoutineKind.EXERCISE.name, createdAt = TEST_CREATED_AT),
    )

    private suspend fun exercise(
        routineId: Long,
        sets: Int = 3,
        load: String? = "20 kg",
        position: Int = 0,
        reps: Int = 10,
        rest: Int? = 60,
        name: String = "Supino",
    ): Long = db.exerciseItemDao().insert(
        ExerciseItem(
            routineId = routineId, name = name, sets = sets, reps = reps, load = load, restSeconds = rest,
            position = position, createdAt = TEST_CREATED_AT,
        ),
    )

    private suspend fun start(routineId: Long): Long = workouts.start(routineId)!!.session.id

    private suspend fun session(id: Long): WorkoutSession = db.workoutDao().sessionById(id)!!

    /** As séries da sessão por número: (repetições, peso). */
    private suspend fun values(sessionId: Long, exerciseId: Long): List<Pair<Int, String?>> =
        db.workoutDao().setsOf(sessionId).filter { it.exerciseId == exerciseId }.sortedBy { it.setNumber }.map { it.reps to it.load }

    private fun tick(seconds: Long = 60) = clock.advanceBy(Duration.ofSeconds(seconds))

    // --- Concorrência -------------------------------------------------------------------------------

    @Test
    fun `oito marcacoes da mesma serie ao mesmo tempo com valores diferentes - um registro, um descanso, os valores de quem gravou`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        repeat(15) { round ->
            val id = start(routineId)
            val candidates = List(8) { SetValues(it + 1, "${it + 10} kg") }

            val results = candidates.map { v -> async(Dispatchers.Default) { workouts.markSet(id, supino, 1, v) } }.awaitAll()

            assertEquals("rodada $round: só uma grava", 1, results.count { it })
            val set = db.workoutDao().setsOf(id).single()
            assertEquals("rodada $round: os valores são os de quem gravou", candidates[results.indexOf(true)], SetValues(set.reps, set.load))
            assertEquals(clock.nowMillis() + 60_000, session(id).restEndsAt)
            assertTrue(workouts.discard(id))
        }
    }

    @Test
    fun `marcar a serie da vez e a seguinte ao mesmo tempo nunca pula serie`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId, sets = 4)
        repeat(15) { round ->
            val id = start(routineId)

            val results = (1..4).map { n -> async(Dispatchers.Default) { workouts.markSet(id, supino, n, SetValues(n, "$n kg")) } }.awaitAll()

            val numbers = db.workoutDao().setsOf(id).map { it.setNumber }.sorted()
            assertEquals("rodada $round: as feitas são as primeiras, sem buraco", (1..numbers.size).toList(), numbers)
            assertEquals("rodada $round: gravou quem disse que gravou", results.count { it }, numbers.size)
            assertTrue("a série 1 sempre entra", results[0])
            assertEquals("cada série com os seus valores", numbers.map { it to "$it kg" }, values(id, supino))
            assertTrue(workouts.discard(id))
        }
    }

    @Test
    fun `marcar e corrigir ao mesmo tempo - a correcao vale se chegou depois, e nunca muda a hora nem o descanso`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        val marked = SetValues(8, "22 kg")
        val corrected = SetValues(6, "18 kg")
        repeat(40) { round ->
            val id = start(routineId)
            val now = clock.nowMillis()

            val mark = async(Dispatchers.Default) { workouts.markSet(id, supino, 1, marked) }
            val correct = async(Dispatchers.Default) { workouts.correctSet(id, supino, 1, corrected) }

            assertTrue("rodada $round: marcar grava", mark.await())
            val didCorrect = correct.await()
            val set = db.workoutDao().setsOf(id).single()
            assertEquals("rodada $round: corrigiu=$didCorrect", if (didCorrect) corrected else marked, SetValues(set.reps, set.load))
            assertEquals(now, set.doneAt)
            assertEquals(now + 60_000, session(id).restEndsAt)
            assertEquals(supino, session(id).restExerciseId)
            assertTrue(workouts.discard(id))
        }
    }

    @Test
    fun `corrigir e desmarcar ao mesmo tempo - a serie sai, nao sobra linha, e marcar de novo grava os de partida`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        repeat(30) { round ->
            val id = start(routineId)
            assertTrue(workouts.markSet(id, supino, 1, SetValues(9, "21 kg")))
            assertTrue(workouts.markSet(id, supino, 2, SetValues(8, "22 kg")))

            val unmark = async(Dispatchers.Default) { workouts.unmarkSet(id, supino, 2) }
            val correct = async(Dispatchers.Default) { workouts.correctSet(id, supino, 2, SetValues(1, "99 kg")) }

            assertTrue("rodada $round: desmarca", unmark.await())
            correct.await()
            assertEquals("rodada $round: só a série 1, intacta", listOf<Pair<Int, String?>>(9 to "21 kg"), values(id, supino))
            assertNull("o descanso era dela", session(id).restEndsAt)
            assertFalse("corrigir a que saiu é recusado", workouts.correctSet(id, supino, 2, SetValues(1, "99 kg")))
            assertTrue(workouts.markSet(id, supino, 2))
            assertEquals(listOf<Pair<Int, String?>>(9 to "21 kg", 10 to "20 kg"), values(id, supino))
            assertTrue(workouts.discard(id))
        }
    }

    @Test
    fun `corrigir e concluir ao mesmo tempo - concluido nao corrige mais, e o ultimo treino mostra o que ficou gravado`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        val marked = SetValues(8, "22 kg")
        val corrected = SetValues(6, "18 kg")
        repeat(30) { round ->
            val id = start(routineId)
            assertTrue(workouts.markSet(id, supino, 1, marked))
            tick()

            val finish = async(Dispatchers.Default) { workouts.finish(id) }
            val correct = async(Dispatchers.Default) { workouts.correctSet(id, supino, 1, corrected) }

            val ticket = finish.await()
            assertNotNull("rodada $round: conclui", ticket)
            val didCorrect = correct.await()
            val expected = if (didCorrect) corrected else marked
            assertEquals("rodada $round: corrigiu=$didCorrect", listOf(expected.reps to expected.load), values(id, supino))
            assertFalse("treino concluído não corrige", workouts.correctSet(id, supino, 1, SetValues(3, "1 kg")))
            assertEquals(listOf(expected.reps to expected.load), workouts.lastFinishedSets(routineId).map { it.reps to it.load })

            // Desfeito o concluir, o treino está em andamento de novo e a correção volta a valer.
            assertTrue(workouts.undoFinish(ticket!!))
            assertTrue(workouts.correctSet(id, supino, 1, SetValues(3, "1 kg")))
            assertEquals(listOf<Pair<Int, String?>>(3 to "1 kg"), values(id, supino))
            assertTrue(workouts.discard(id))
            tick()
        }
    }

    // --- O peso de partida de treino em treino (P87) -------------------------------------------------

    @Test
    fun `a partida segue o que foi feito e corrigido no ultimo treino, serie por serie, e desfazer o concluir volta um treino`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId, sets = 3)

        val first = start(routineId)
        assertTrue(workouts.markSet(first, supino, 1, SetValues(10, "22 kg")))
        assertTrue(workouts.markSet(first, supino, 2, SetValues(9, "24 kg")))
        assertTrue(workouts.correctSet(first, supino, 1, SetValues(8, "23 kg")))
        tick()
        assertNotNull(workouts.finish(first))
        tick()

        // Segundo treino, sem informar nada: repetições da rotina; peso da mesma série lá (o corrigido) e, na
        // série que lá não houve, o da última feita.
        val second = start(routineId)
        (1..3).forEach { assertTrue(workouts.markSet(second, supino, it)) }
        assertEquals(listOf<Pair<Int, String?>>(10 to "23 kg", 10 to "24 kg", 10 to "24 kg"), values(second, supino))
        tick()
        assertNotNull(workouts.finish(second))
        tick()

        val third = start(routineId)
        assertTrue(workouts.markSet(third, supino, 1, SetValues(10, "30 kg")))
        tick()
        val thirdFinish = workouts.finish(third)!!
        tick()

        // O terceiro só teve a série 1: todas partem dela.
        val fourth = start(routineId)
        assertTrue(workouts.markSet(fourth, supino, 1))
        assertTrue(workouts.markSet(fourth, supino, 2))
        assertEquals(listOf<Pair<Int, String?>>(10 to "30 kg", 10 to "30 kg"), values(fourth, supino))
        assertTrue(workouts.discard(fourth))

        // Desfeito o concluir do terceiro, o último concluído volta a ser o segundo.
        assertTrue(workouts.undoFinish(thirdFinish))
        assertTrue(workouts.markSet(third, supino, 2))
        assertEquals(listOf<Pair<Int, String?>>(10 to "30 kg", 10 to "24 kg"), values(third, supino))
    }

    @Test
    fun `treino descartado, treino em andamento e treino de outra rotina nao sao o ultimo treino`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        val otherRoutine = routine("Pernas")
        val agachamento = exercise(otherRoutine, load = "60 kg", name = "Agachamento")

        val discarded = start(routineId)
        assertTrue(workouts.markSet(discarded, supino, 1, SetValues(10, "40 kg")))
        assertTrue(workouts.discard(discarded))
        val other = start(otherRoutine)
        assertTrue(workouts.markSet(other, agachamento, 1, SetValues(10, "80 kg")))
        tick()
        assertNotNull(workouts.finish(other))
        tick()

        val id = start(routineId)
        assertEquals(emptyList<Any>(), workouts.lastFinishedSets(routineId))
        assertTrue(workouts.markSet(id, supino, 1))
        assertTrue("a série feita agora não é partida da seguinte (limite aceito)", workouts.correctSet(id, supino, 1, SetValues(10, "45 kg")))
        assertTrue(workouts.markSet(id, supino, 2))
        assertEquals(listOf<Pair<Int, String?>>(10 to "45 kg", 10 to "20 kg"), values(id, supino))
    }

    @Test
    fun `exercicio apagado e criado de novo com o mesmo nome parte do peso da rotina`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        val first = start(routineId)
        assertTrue(workouts.markSet(first, supino, 1, SetValues(10, "33 kg")))
        tick()
        assertNotNull(workouts.finish(first))
        tick()
        db.exerciseItemDao().delete(db.exerciseItemDao().byRoutine(routineId).single())
        val again = exercise(routineId, load = "25 kg")

        val id = start(routineId)
        assertTrue(workouts.markSet(id, again, 1))

        assertEquals(listOf<Pair<Int, String?>>(10 to "25 kg"), values(id, again))
    }

    // --- Pesos estranhos ----------------------------------------------------------------------------

    @Test
    fun `peso em qualquer formato e gravado como foi escrito (aparado) e volta igual como partida do treino seguinte`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId, sets = 1)
        val texts = listOf(
            "2x10 kg", "banda | vermelha", "20 kg cada lado", "  12,5 kg  ", "", "   ", "🏋 20", "１２ kg",
            "x".repeat(300), "20 kg", "'; DROP TABLE workout_set; --", "%", "null", "1500 kg", "0,0",
        )
        for (text in texts) {
            val expected = text.trim().takeIf { it.isNotEmpty() }
            val id = start(routineId)
            assertTrue(workouts.markSet(id, supino, 1, SetValues(10, text)))
            assertEquals("[$text] gravado", listOf(10 to expected), values(id, supino))
            // Corrigir para outro e de volta: o texto continua o mesmo.
            assertTrue(workouts.correctSet(id, supino, 1, SetValues(10, "outro")))
            assertTrue(workouts.correctSet(id, supino, 1, SetValues(10, text)))
            assertEquals("[$text] corrigido de volta", listOf(10 to expected), values(id, supino))
            tick()
            assertNotNull(workouts.finish(id))
            tick()

            val next = start(routineId)
            assertTrue(workouts.markSet(next, supino, 1))
            // Sem peso lá: a partida é o da rotina.
            assertEquals("[$text] partida do treino seguinte", listOf(10 to (expected ?: "20 kg")), values(next, supino))
            assertTrue(workouts.discard(next))
        }
    }

    @Test
    fun `repeticoes fora da faixa sao gravadas dentro dela, ao marcar e ao corrigir`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId, sets = 4)
        val id = start(routineId)

        assertTrue(workouts.markSet(id, supino, 1, SetValues(0, null)))
        assertTrue(workouts.markSet(id, supino, 2, SetValues(-7, "20 kg")))
        assertTrue(workouts.markSet(id, supino, 3, SetValues(5_000, "20 kg")))
        assertTrue(workouts.markSet(id, supino, 4, SetValues(999, "20 kg")))
        assertEquals(listOf(1, 1, 999, 999), values(id, supino).map { it.first })

        assertTrue(workouts.correctSet(id, supino, 1, SetValues(Int.MAX_VALUE, " ")))
        assertTrue(workouts.correctSet(id, supino, 3, SetValues(Int.MIN_VALUE, " 1 ")))
        assertEquals(listOf<Pair<Int, String?>>(999 to null, 1 to "20 kg", 1 to "1", 999 to "20 kg"), values(id, supino))
    }

    // --- Relógio ------------------------------------------------------------------------------------

    @Test
    fun `corrigir com o relogio andando para a frente e para tras nao mexe na hora da serie nem no fim do descanso`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        val id = start(routineId)
        val markedAt = clock.nowMillis()
        assertTrue(workouts.markSet(id, supino, 1))
        val end = markedAt + 60_000

        tick(20)
        assertTrue(workouts.correctSet(id, supino, 1, SetValues(9, "21 kg")))
        clock.advanceBy(Duration.ofHours(-3))
        assertTrue(workouts.correctSet(id, supino, 1, SetValues(8, "22 kg")))
        clock.advanceBy(Duration.ofHours(8))
        assertTrue("descanso vencido: corrigir continua valendo", workouts.correctSet(id, supino, 1, SetValues(7, "23 kg")))

        val set = db.workoutDao().setsOf(id).single()
        assertEquals(markedAt, set.doneAt)
        assertEquals(7 to "23 kg", set.reps to set.load)
        assertEquals(end, session(id).restEndsAt)
        assertEquals(supino, session(id).restExerciseId)
    }

    // --- A rotina não muda --------------------------------------------------------------------------

    @Test
    fun `o modo treino nunca altera a rotina - marcar com outros numeros, corrigir, concluir e desfazer deixam os exercicios iguais`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId, sets = 2, load = "20 kg", position = 0)
        val rosca = exercise(routineId, sets = 1, load = null, position = 1, rest = null, name = "Rosca")
        val before = db.exerciseItemDao().all()

        val id = start(routineId)
        assertTrue(workouts.markSet(id, supino, 1, SetValues(3, "99 kg")))
        assertTrue(workouts.correctSet(id, supino, 1, SetValues(4, "corporal")))
        assertTrue(workouts.unmarkSet(id, supino, 1))
        assertTrue(workouts.markSet(id, supino, 1, SetValues(5, "50 kg")))
        assertTrue(workouts.extendRest(id))
        assertTrue(workouts.skipRest(id))
        assertTrue(workouts.markSet(id, supino, 2, SetValues(6, null)))
        assertTrue(workouts.markSet(id, rosca, 1, SetValues(20, "12 kg")))
        tick()
        val ticket = workouts.finish(id)!!
        assertTrue(workouts.undoFinish(ticket))
        assertTrue(workouts.correctSet(id, rosca, 1, SetValues(21, "13 kg")))
        tick()
        assertNotNull(workouts.finish(id))
        tick()
        val next = start(routineId)
        assertTrue(workouts.markSet(next, supino, 1))

        assertEquals(before, db.exerciseItemDao().all())
        assertEquals("o segundo treino parte do primeiro, a rotina segue com 20 kg", listOf<Pair<Int, String?>>(10 to "50 kg"), values(next, supino))
    }

    // --- Simulação contra o modelo ------------------------------------------------------------------

    @Test
    fun `simulacao de 700 toques sorteados contra o modelo - series em ordem, descanso, corrigir, concluir, desfazer e o ultimo treino`() = runBlocking {
        val routineId = routine()
        exercise(routineId, sets = 2, reps = 10, load = "20 kg", rest = 60, position = 0, name = "A")
        exercise(routineId, sets = 3, reps = 12, load = null, rest = null, position = 1, name = "B")
        exercise(routineId, sets = 1, reps = 8, load = "corporal", rest = 30, position = 2, name = "C")
        val items = db.exerciseItemDao().byRoutine(routineId)
        val model = SetValuesModel(items)
        val random = Random(20261203)
        val loads = listOf(null, "", "  ", " 20 kg ", "12,5 kg", "corporal", "2x10", "21 kg")
        val succeeded = mutableMapOf<String, Int>()
        var sessionId = 0L
        var realTicket: WorkoutRepository.Finish? = null

        fun randomValues(): Pair<Int, String?> = random.nextInt(-2, 1_003) to loads[random.nextInt(loads.size)]

        repeat(700) { step ->
            tick(random.nextLong(1, 41))
            val now = clock.nowMillis()
            val e = items[random.nextInt(items.size)]
            val roll = random.nextInt(100)
            val (name, expected, actual) = when {
                roll < 8 -> {
                    val ok = model.start()
                    val started = workouts.start(routineId)!!
                    if (started.created) sessionId = started.session.id
                    Triple("iniciar", ok, started.created)
                }
                roll < 48 -> {
                    val n = if (random.nextInt(100) < 75) model.next(e) ?: 1 else random.nextInt(1, e.sets + 2)
                    val values = if (random.nextBoolean()) randomValues() else null
                    val ok = model.mark(e, n, values, now)
                    Triple("marcar", ok, workouts.markSet(sessionId, e.id, n, values?.let { SetValues(it.first, it.second) }))
                }
                roll < 58 -> {
                    val n = if (random.nextInt(100) < 70) model.lastDone(e) ?: 1 else random.nextInt(1, e.sets + 1)
                    Triple("desmarcar", model.unmark(e, n), workouts.unmarkSet(sessionId, e.id, n))
                }
                roll < 73 -> {
                    val n = random.nextInt(1, e.sets + 2)
                    val values = randomValues()
                    Triple("corrigir", model.correct(e, n, values), workouts.correctSet(sessionId, e.id, n, SetValues(values.first, values.second)))
                }
                roll < 78 -> Triple("pular", model.skip(now), workouts.skipRest(sessionId))
                roll < 83 -> Triple("mais 30 s", model.extend(now), workouts.extendRest(sessionId))
                roll < 91 -> {
                    val ok = model.finish()
                    val finish = workouts.finish(sessionId)
                    if (finish != null) realTicket = finish
                    Triple("concluir", ok, finish != null)
                }
                roll < 96 -> {
                    val ok = model.undo()
                    val ticket = realTicket
                    val undone = ticket != null && workouts.undoFinish(ticket)
                    if (undone) {
                        sessionId = ticket!!.sessionId
                        realTicket = null
                    }
                    Triple("desfazer o concluir", ok, undone)
                }
                else -> Triple("descartar", model.discard(), workouts.discard(sessionId))
            }
            val context = "passo $step ($name)"
            assertEquals("$context: aceito ou recusado", expected, actual)
            if (actual) succeeded[name] = (succeeded[name] ?: 0) + 1

            val inProgress = db.workoutDao().inProgress()
            assertEquals("$context: há treino em andamento", model.open, inProgress != null)
            if (inProgress != null) {
                assertEquals("$context: o treino em andamento", sessionId, inProgress.id)
                val recorded = db.workoutDao().setsOf(inProgress.id).associate { (it.exerciseId to it.setNumber) to SetRec(it.reps, it.load, it.doneAt) }
                assertEquals("$context: séries", model.sets, recorded)
                assertEquals("$context: fim do descanso", model.restEnd, inProgress.restEndsAt)
                assertEquals("$context: exercício do descanso", model.restExercise, inProgress.restExerciseId)
            }
            val lastSets = workouts.lastFinishedSets(routineId).associate { (it.exerciseId to it.setNumber) to (it.reps to it.load) }
            assertEquals("$context: séries do último treino concluído", model.last.mapValues { it.value.reps to it.value.load }, lastSets)
        }

        val names = listOf("iniciar", "marcar", "desmarcar", "corrigir", "pular", "mais 30 s", "concluir", "desfazer o concluir", "descartar")
        assertEquals("todo tipo de toque foi aceito alguma vez: $succeeded", emptyList<String>(), names.filter { (succeeded[it] ?: 0) == 0 })
        assertEquals("a rotina não mudou", items, db.exerciseItemDao().byRoutine(routineId))
    }
}
