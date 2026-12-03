package com.kalendrys.app.data.repository

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.data.local.AppDatabase
import com.kalendrys.app.data.local.entity.ExerciseItem
import com.kalendrys.app.data.local.entity.Routine
import com.kalendrys.app.data.settings.SettingsRepository
import com.kalendrys.app.domain.RoutineKind
import com.kalendrys.app.domain.SetValues
import com.kalendrys.app.testutil.FakeAppClock
import com.kalendrys.app.testutil.FakeRoutineAlarms
import com.kalendrys.app.testutil.FakeRoutineNotifications
import com.kalendrys.app.testutil.InMemoryRoutineCatchUpMark
import com.kalendrys.app.testutil.TEST_CREATED_AT
import java.io.File
import java.time.Duration
import java.time.LocalDateTime
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * O ajuste gravado da série por fazer (v1.13.0, ADR-0005 14.35 e 14.36; tabela workout_set_draft), no
 * repositório: gravar e substituir, a recusa para série feita e treino que não está em andamento, a ordem
 * entre ajustar, marcar e corrigir (nas duas ordens e ao mesmo tempo), desmarcar, descartar, treino novo,
 * concluir e desfazer, backup e restaurar, a rotina que não muda, e uma simulação contra um modelo.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WorkoutDraftExtrasTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var workouts: WorkoutRepository
    private val clock = FakeAppClock.at(LocalDateTime.of(2026, 12, 4, 10, 0))

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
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

    private suspend fun exercise(routineId: Long, sets: Int = 3, position: Int = 0, name: String = "Supino"): Long =
        db.exerciseItemDao().insert(
            ExerciseItem(
                routineId = routineId, name = name, sets = sets, reps = 10, load = "20 kg", restSeconds = 60,
                position = position, createdAt = TEST_CREATED_AT,
            ),
        )

    private suspend fun start(routineId: Long): Long = workouts.start(routineId)!!.session.id

    private fun tick() = clock.advanceBy(Duration.ofMinutes(1))

    /** Quantas linhas a tabela dos ajustes tem, de todos os treinos. */
    private fun draftRows(): Int = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM workout_set_draft").use {
        it.moveToFirst()
        it.getInt(0)
    }

    private suspend fun values(sessionId: Long, exerciseId: Long): List<Pair<Int, String?>> =
        db.workoutDao().setsOf(sessionId).filter { it.exerciseId == exerciseId }.sortedBy { it.setNumber }.map { it.reps to it.load }

    // --- Gravar ---------------------------------------------------------------------------------------

    @Test
    fun `gravar - normaliza, substitui o anterior da mesma serie e guarda textos estranhos como foram escritos`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        val id = start(routineId)

        assertTrue(workouts.saveDraft(id, supino, 1, SetValues(0, "  22,5 kg ")))
        assertTrue(workouts.saveDraft(id, supino, 2, SetValues(5_000, "   ")))
        assertTrue(workouts.saveDraft(id, supino, 3, SetValues(7, "banda | azul; DROP TABLE workout_set_draft; --")))
        assertEquals(
            mapOf(
                (supino to 1) to SetValues(1, "22,5 kg"), (supino to 2) to SetValues(999, null),
                (supino to 3) to SetValues(7, "banda | azul; DROP TABLE workout_set_draft; --"),
            ),
            workouts.drafts(id),
        )

        assertTrue(workouts.saveDraft(id, supino, 1, SetValues(8, "corporal")))
        assertTrue(workouts.saveDraft(id, supino, 1, SetValues(9, null)))
        assertEquals(SetValues(9, null), workouts.drafts(id)[supino to 1])
        assertEquals("uma linha por série", 3, draftRows())
    }

    @Test
    fun `gravar e recusado para serie feita, treino concluido, descartado ou que nao existe`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        val id = start(routineId)
        assertTrue(workouts.markSet(id, supino, 1))

        assertFalse("série já feita", workouts.saveDraft(id, supino, 1, SetValues(5, "1 kg")))
        assertFalse("treino que não existe", workouts.saveDraft(id + 99, supino, 2, SetValues(5, "1 kg")))
        tick()
        assertNotNull(workouts.finish(id))
        assertFalse("treino concluído", workouts.saveDraft(id, supino, 2, SetValues(5, "1 kg")))
        tick()
        val other = start(routineId)
        assertTrue(workouts.discard(other))
        assertFalse("treino descartado", workouts.saveDraft(other, supino, 1, SetValues(5, "1 kg")))

        assertEquals(0, draftRows())
    }

    // --- Ajustar, marcar e corrigir ---------------------------------------------------------------------

    @Test
    fun `marcar apaga o ajuste da serie e so o dela - o que e gravado e o que foi informado ao marcar`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        val rosca = exercise(routineId, position = 1, name = "Rosca")
        val id = start(routineId)
        assertTrue(workouts.saveDraft(id, supino, 1, SetValues(8, "22 kg")))
        assertTrue(workouts.saveDraft(id, supino, 2, SetValues(9, "23 kg")))
        assertTrue(workouts.saveDraft(id, rosca, 1, SetValues(12, "10 kg")))

        assertTrue(workouts.markSet(id, supino, 1, SetValues(8, "22 kg")))

        assertEquals(listOf<Pair<Int, String?>>(8 to "22 kg"), values(id, supino))
        assertEquals(mapOf((supino to 2) to SetValues(9, "23 kg"), (rosca to 1) to SetValues(12, "10 kg")), workouts.drafts(id))
        // Marcação recusada (fora de ordem) não apaga nada.
        assertFalse(workouts.markSet(id, supino, 3, SetValues(1, "1 kg")))
        assertEquals(2, draftRows())
        // Corrigir a feita não mexe nos ajustes das outras.
        assertTrue(workouts.correctSet(id, supino, 1, SetValues(7, "21 kg")))
        assertEquals(2, draftRows())
    }

    @Test
    fun `desmarcar nao traz o ajuste de volta, e a serie desmarcada aceita ajuste de novo`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        val id = start(routineId)
        assertTrue(workouts.saveDraft(id, supino, 1, SetValues(8, "22 kg")))
        assertTrue(workouts.markSet(id, supino, 1, SetValues(8, "22 kg")))

        assertTrue(workouts.unmarkSet(id, supino, 1))
        assertEquals(emptyMap<Pair<Long, Int>, SetValues>(), workouts.drafts(id))
        assertTrue(workouts.saveDraft(id, supino, 1, SetValues(6, "18 kg")))
        assertEquals(mapOf((supino to 1) to SetValues(6, "18 kg")), workouts.drafts(id))
    }

    @Test
    fun `ajustar e marcar ao mesmo tempo - em qualquer ordem a serie fica gravada e nao sobra ajuste dela`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        var draftFirst = 0
        repeat(40) { round ->
            val id = start(routineId)
            assertTrue(workouts.saveDraft(id, supino, 2, SetValues(9, "23 kg")))

            val draft = async(Dispatchers.Default) { workouts.saveDraft(id, supino, 1, SetValues(5, "30 kg")) }
            val mark = async(Dispatchers.Default) { workouts.markSet(id, supino, 1, SetValues(8, "22 kg")) }

            assertTrue("rodada $round: marcar grava", mark.await())
            if (draft.await()) draftFirst++
            assertEquals("rodada $round: o gravado é o do marcar", listOf<Pair<Int, String?>>(8 to "22 kg"), values(id, supino))
            assertEquals("rodada $round: só o ajuste da outra série", mapOf((supino to 2) to SetValues(9, "23 kg")), workouts.drafts(id))
            assertTrue(workouts.discard(id))
            assertEquals(0, draftRows())
        }
        assertTrue("rodadas com o ajuste antes da marcação: $draftFirst", draftFirst in 0..40)
    }

    @Test
    fun `vinte ajustes da mesma serie ao mesmo tempo deixam uma linha so, com um dos valores`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        val id = start(routineId)

        val results = (1..20).map { n -> async(Dispatchers.Default) { workouts.saveDraft(id, supino, 1, SetValues(n, "$n kg")) } }.map { it.await() }

        assertTrue(results.all { it })
        assertEquals(1, draftRows())
        val draft = workouts.drafts(id).getValue(supino to 1)
        assertTrue("$draft", draft.reps in 1..20 && draft.load == "${draft.reps} kg")
    }

    // --- Descartar, treino novo, concluir e desfazer ----------------------------------------------------

    @Test
    fun `descartar apaga os ajustes do treino, e treino novo comeca sem ajuste nenhum`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        val first = start(routineId)
        assertTrue(workouts.saveDraft(first, supino, 1, SetValues(8, "22 kg")))
        assertTrue(workouts.saveDraft(first, supino, 2, SetValues(9, "23 kg")))

        assertTrue(workouts.discard(first))
        assertEquals(0, draftRows())

        val second = start(routineId)
        assertEquals(emptyMap<Pair<Long, Int>, SetValues>(), workouts.drafts(second))
        assertTrue(workouts.markSet(second, supino, 1))
        assertEquals("sem ajuste, a partida é a da rotina", listOf<Pair<Int, String?>>(10 to "20 kg"), values(second, supino))
    }

    @Test
    fun `concluir guarda os ajustes para o desfazer, que os devolve - e o treino seguinte limpa os que sobraram`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        val id = start(routineId)
        assertTrue(workouts.markSet(id, supino, 1))
        assertTrue(workouts.saveDraft(id, supino, 2, SetValues(9, "23 kg")))
        assertTrue(workouts.saveDraft(id, supino, 3, SetValues(6, "corporal")))
        val drafts = workouts.drafts(id)
        tick()

        val ticket = workouts.finish(id)!!
        assertEquals("concluir não apaga", drafts, workouts.drafts(id))
        assertTrue(workouts.undoFinish(ticket))
        assertEquals("desfeito, a tela volta como estava", drafts, workouts.drafts(id))
        assertTrue("e o treino reaberto aceita ajuste", workouts.saveDraft(id, supino, 2, SetValues(4, "25 kg")))
        tick()

        // Concluído de novo, sem desfazer: os ajustes ficam até o próximo treino começar (limite L2 da 14.36).
        assertNotNull(workouts.finish(id))
        assertEquals(2, draftRows())
        tick()
        val next = start(routineId)
        assertEquals(0, draftRows())
        // O peso de partida do treino novo vem do que foi FEITO no anterior, nunca de um ajuste que sobrou.
        assertTrue(workouts.markSet(next, supino, 1))
        assertTrue(workouts.markSet(next, supino, 2))
        assertEquals(listOf<Pair<Int, String?>>(10 to "20 kg", 10 to "20 kg"), values(next, supino))
    }

    @Test
    fun `iniciar com um treino ja em andamento nao limpa os ajustes dele`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        val id = start(routineId)
        assertTrue(workouts.saveDraft(id, supino, 1, SetValues(8, "22 kg")))

        val again = workouts.start(routineId)!!

        assertFalse(again.created)
        assertEquals(mapOf((supino to 1) to SetValues(8, "22 kg")), workouts.drafts(id))
    }

    // --- Backup -----------------------------------------------------------------------------------------

    @Test
    fun `backup e restaurar - o arquivo nao leva os ajustes, restaurar esvazia a tabela, e o treino seguinte parte do que foi feito`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        val id = start(routineId)
        assertTrue(workouts.markSet(id, supino, 1, SetValues(8, "22 kg")))
        assertTrue(workouts.saveDraft(id, supino, 2, SetValues(3, "ajuste-que-nao-vai")))
        val backup = BackupManager(
            db,
            context.contentResolver,
            SettingsRepository(PreferenceDataStoreFactory.create { File(context.cacheDir, "draft-${System.nanoTime()}.preferences_pb") }),
            clock = clock,
        )

        val text = backup.serialize().first
        assertFalse("o ajuste não vai no arquivo", text.contains("ajuste-que-nao-vai"))
        assertFalse("nem a tabela dele", Regex("workout.?set.?draft", RegexOption.IGNORE_CASE).containsMatchIn(text))
        backup.restore(text)

        assertEquals("restaurar esvazia a tabela", 0, draftRows())
        // O treino em andamento do arquivo volta ENCERRADO (regra da v1.12.0: aparelho novo não herda treino aberto),
        // com a série que tinha.
        assertEquals("nenhum treino em andamento depois de restaurar", null, db.workoutDao().inProgress())
        assertEquals(listOf<Pair<Int, String?>>(8 to "22 kg"), values(id, supino))
        assertFalse("treino restaurado está encerrado: não aceita ajuste", workouts.saveDraft(id, supino, 2, SetValues(4, "x")))
        // O treino seguinte parte do que foi FEITO no restaurado; o ajuste que não foi no arquivo não aparece.
        val next = start(routineId)
        assertTrue(workouts.markSet(next, supino, 1))
        assertTrue(workouts.markSet(next, supino, 2))
        assertEquals(listOf<Pair<Int, String?>>(10 to "22 kg", 10 to "22 kg"), values(next, supino))
        assertEquals(0, draftRows())
    }

    // --- A rotina não muda --------------------------------------------------------------------------------

    @Test
    fun `ajustar, marcar com o ajuste, descartar e recomecar nunca alteram os exercicios da rotina`() = runBlocking {
        val routineId = routine()
        val supino = exercise(routineId)
        val before = db.exerciseItemDao().all()

        val first = start(routineId)
        assertTrue(workouts.saveDraft(first, supino, 1, SetValues(3, "99 kg")))
        assertTrue(workouts.markSet(first, supino, 1, SetValues(3, "99 kg")))
        assertTrue(workouts.saveDraft(first, supino, 2, SetValues(4, "corporal")))
        assertTrue(workouts.discard(first))
        val second = start(routineId)
        assertTrue(workouts.saveDraft(second, supino, 1, SetValues(5, "50 kg")))
        tick()

        assertEquals(before, db.exerciseItemDao().all())
    }

    // --- Simulação contra o modelo ------------------------------------------------------------------------

    @Test
    fun `simulacao de 600 toques sorteados contra o modelo - ajustes, series, descartar, treino novo, concluir e desfazer`() = runBlocking {
        val routineId = routine()
        exercise(routineId, sets = 2, position = 0, name = "A")
        exercise(routineId, sets = 3, position = 1, name = "B")
        val items = db.exerciseItemDao().byRoutine(routineId)
        val random = Random(20261204)
        val loads = listOf(null, "", " 20 kg ", "22,5 kg", "corporal")
        // O modelo: treino aberto, séries feitas, ajustes, e o último concluir que ainda pode ser desfeito.
        var open = false
        var sets = setOf<Pair<Long, Int>>()
        var drafts = mapOf<Pair<Long, Int>, SetValues>()
        var ticketSets: Set<Pair<Long, Int>>? = null
        var sessionId = 0L
        var realTicket: WorkoutRepository.Finish? = null
        val accepted = mutableMapOf<String, Int>()

        fun next(e: ExerciseItem) = (1..e.sets).firstOrNull { (e.id to it) !in sets }
        fun last(e: ExerciseItem) = (1..e.sets).lastOrNull { (e.id to it) in sets }
        fun randomValues() = SetValues(random.nextInt(-2, 1_003), loads[random.nextInt(loads.size)])
        fun norm(v: SetValues) = SetValues(v.reps.coerceIn(1, 999), v.load?.trim()?.takeIf { it.isNotEmpty() })

        repeat(600) { step ->
            clock.advanceBy(Duration.ofSeconds(random.nextLong(1, 30)))
            val e = items[random.nextInt(items.size)]
            val roll = random.nextInt(100)
            val (name, expected, actual) = when {
                roll < 8 -> {
                    val ok = !open
                    if (ok) {
                        open = true
                        sets = emptySet()
                        drafts = emptyMap()
                    }
                    val started = workouts.start(routineId)!!
                    if (started.created) sessionId = started.session.id
                    Triple("iniciar", ok, started.created)
                }
                roll < 40 -> {
                    val n = random.nextInt(1, e.sets + 2)
                    val v = randomValues()
                    val ok = open && (e.id to n) !in sets
                    if (ok) drafts = drafts + ((e.id to n) to norm(v))
                    Triple("ajustar", ok, workouts.saveDraft(sessionId, e.id, n, v))
                }
                roll < 65 -> {
                    val n = if (random.nextInt(100) < 75) next(e) ?: 1 else random.nextInt(1, e.sets + 2)
                    val ok = open && next(e) == n
                    if (ok) {
                        sets = sets + (e.id to n)
                        drafts = drafts - (e.id to n)
                    }
                    Triple("marcar", ok, workouts.markSet(sessionId, e.id, n, if (random.nextBoolean()) randomValues() else null))
                }
                roll < 73 -> {
                    val n = if (random.nextInt(100) < 70) last(e) ?: 1 else random.nextInt(1, e.sets + 1)
                    val ok = open && last(e) == n
                    if (ok) sets = sets - (e.id to n)
                    Triple("desmarcar", ok, workouts.unmarkSet(sessionId, e.id, n))
                }
                roll < 80 -> {
                    val n = random.nextInt(1, e.sets + 1)
                    Triple("corrigir", open && (e.id to n) in sets, workouts.correctSet(sessionId, e.id, n, randomValues()))
                }
                roll < 88 -> {
                    val ok = open && sets.isNotEmpty()
                    if (ok) {
                        open = false
                        ticketSets = sets
                    }
                    val finish = workouts.finish(sessionId)
                    if (finish != null) realTicket = finish
                    Triple("concluir", ok, finish != null)
                }
                roll < 94 -> {
                    val restore = ticketSets
                    val ok = !open && restore != null
                    if (ok) {
                        open = true
                        sets = restore!!
                        ticketSets = null
                    }
                    val ticket = realTicket
                    val undone = ticket != null && workouts.undoFinish(ticket)
                    if (undone) {
                        sessionId = ticket!!.sessionId
                        realTicket = null
                    }
                    Triple("desfazer o concluir", ok, undone)
                }
                else -> {
                    val ok = open
                    if (ok) {
                        open = false
                        sets = emptySet()
                        drafts = emptyMap()
                    }
                    Triple("descartar", ok, workouts.discard(sessionId))
                }
            }
            val where = "passo $step ($name)"
            assertEquals("$where: aceito ou recusado", expected, actual)
            if (actual) accepted[name] = (accepted[name] ?: 0) + 1

            val inProgress = db.workoutDao().inProgress()
            assertEquals("$where: há treino em andamento", open, inProgress != null)
            if (inProgress != null) {
                assertEquals("$where: séries", sets, db.workoutDao().setsOf(inProgress.id).map { it.exerciseId to it.setNumber }.toSet())
                assertEquals("$where: ajustes do treino", drafts, workouts.drafts(inProgress.id))
                assertTrue("$where: nenhum ajuste de série feita", drafts.keys.none { it in sets })
            }
            assertEquals("$where: linhas na tabela dos ajustes", drafts.size, draftRows())
        }

        val names = listOf("iniciar", "ajustar", "marcar", "desmarcar", "corrigir", "concluir", "desfazer o concluir", "descartar")
        assertEquals("todo tipo de toque foi aceito alguma vez: $accepted", emptyList<String>(), names.filter { (accepted[it] ?: 0) == 0 })
        assertEquals("a rotina não mudou", items, db.exerciseItemDao().byRoutine(routineId))
    }
}
