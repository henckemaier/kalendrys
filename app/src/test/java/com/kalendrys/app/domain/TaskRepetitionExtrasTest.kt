package com.kalendrys.app.domain

import com.kalendrys.app.data.local.entity.Task
import com.kalendrys.app.domain.TaskSchedule.Status
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Casos extras da regra das repetidas (v1.11.0, ADR-0002 16.4, 16.5 e 17.5), além do
 * [TaskRepetitionTest]:
 *
 * - a tabela da 16.4 INTEIRA em TODOS os tipos de repetição (não só na semanal), com as
 *   ocorrências achadas por varredura dia a dia, sem usar a ocorrência anterior do domínio;
 * - um modelo independente conferido contra [TaskRepetition.state] e [TaskRepetition.isSatisfied]
 *   com registros sorteados (semente fixa);
 * - só UMA próxima consumida, virada de dia ao milissegundo, fusos (inclusive dia sem meia-noite e
 *   dia de 25 horas), 29/02, mensal do 31 e [TaskRepetition.recordsSince].
 *
 * Não repete o T1 (dois registros no mesmo dia numa semanal) nem o T2 (diária que passa a semanal),
 * que são do desenvolvedor (17.5).
 */
class TaskRepetitionExtrasTest {

    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")

    // Segunda, 02/11/2026.
    private val monday = LocalDate.of(2026, 11, 2)

    private fun task(
        repeat: ReminderRepeat,
        due: LocalDate = monday,
        every: Int = 1,
        unit: RecurrenceUnit? = null,
        byWeekdays: Int = 0,
    ) = Task(
        id = 1, title = "T", createdAt = 0L, dueDate = due.toEpochDay(), repeat = repeat,
        intervalEvery = every, intervalUnit = unit, byWeekdays = byWeekdays,
    )

    private fun at(day: LocalDate, time: LocalTime = LocalTime.NOON, z: ZoneId = zone) =
        day.atTime(time).atZone(z).toInstant().toEpochMilli()

    private fun state(task: Task, today: LocalDate, vararg done: LocalDate) =
        TaskRepetition.state(task, today, done.map { at(it) }, zone)!!

    private fun describe(task: Task) =
        "${task.repeat} a partir de ${TaskSchedule.dueDate(task)} (cada ${task.intervalEvery} ${task.intervalUnit}, dias ${task.byWeekdays.toString(2)})"

    /** Todos os tipos de repetição que ocorrem, a partir de [due]. */
    private fun allKinds(due: LocalDate): List<Task> = buildList {
        add(task(ReminderRepeat.DAILY, due))
        add(task(ReminderRepeat.WEEKDAYS, due))
        add(task(ReminderRepeat.WEEKLY, due))
        add(task(ReminderRepeat.MONTHLY, due))
        for (every in listOf(1, 2, 3, 10)) add(task(ReminderRepeat.CUSTOM, due, every, RecurrenceUnit.DAYS))
        for (every in listOf(1, 2, 5)) add(task(ReminderRepeat.CUSTOM, due, every, RecurrenceUnit.WEEKS))
        for (every in listOf(1, 2, 3, 12, 13)) add(task(ReminderRepeat.CUSTOM, due, every, RecurrenceUnit.MONTHS))
        // Segunda e quinta; só domingo; fim de semana; todos os dias.
        for (mask in listOf(0b0001001, 0b1000000, 0b1100000, 0b1111111)) add(task(ReminderRepeat.CUSTOM, due, byWeekdays = mask))
    }

    /** Segunda comum, 31 de janeiro, 29 de fevereiro e a virada do ano. */
    private val anchors = listOf(monday, LocalDate.of(2026, 1, 31), LocalDate.of(2028, 2, 29), LocalDate.of(2026, 12, 30))

    private val everyTask: List<Task> get() = anchors.flatMap(::allKinds)

    /** As ocorrências por VARREDURA dia a dia: não passa pela ocorrência anterior nem pela próxima do domínio. */
    private fun occurrences(task: Task, days: Long = 1_700): List<LocalDate> {
        val due = TaskSchedule.dueDate(task)!!
        return (0L..days).map(due::plusDays).filter { TaskSchedule.occursOn(task, it) }
    }

    // ---- A tabela da 16.4, em todos os tipos ----

    @Test
    fun `tabela da 16_4 - nenhum registro - atrasada do dia seguinte ate a vespera da proxima, em todos os tipos`() {
        for (task in everyTask) {
            val occs = occurrences(task)
            for (i in 0..minOf(3, occs.size - 2)) {
                val (x, y) = occs[i] to occs[i + 1]
                assertEquals(describe(task), State(Status.TODAY, x, null), state(task, x).short())
                for (today in gapDays(x, y)) {
                    assertEquals("${describe(task)} em $today", State(Status.OVERDUE, x, null), state(task, today).short())
                }
                // No dia da próxima a perdida não acumula: a aberta é a de hoje.
                assertEquals(describe(task), State(Status.TODAY, y, null), state(task, y).short())
            }
        }
    }

    @Test
    fun `tabela da 16_4 - um registro - a ocorrencia esta feita e a proxima segue aberta, em todos os tipos`() {
        for (task in everyTask) {
            val occs = occurrences(task)
            for (i in 0..minOf(3, occs.size - 2)) {
                val (x, y) = occs[i] to occs[i + 1]
                assertEquals(describe(task), State(Status.DONE_TODAY, x, null), state(task, x, x).short())
                for (today in gapDays(x, y)) {
                    // Feita no dia dela, ou hoje, com atraso: dá no mesmo.
                    for (record in setOf(x, today)) {
                        assertEquals("${describe(task)} em $today, feita em $record", State(Status.UPCOMING, y, null), state(task, today, record).short())
                    }
                }
                // No dia da próxima, o registro da janela anterior não a conclui.
                assertEquals(describe(task), State(Status.TODAY, y, null), state(task, y, x).short())
                assertEquals(describe(task), State(Status.TODAY, y, null), state(task, y, y.minusDays(1)).short())
            }
        }
    }

    @Test
    fun `tabela da 16_4 - dois ou mais registros - a proxima esta feita adiantada, e so ela, em todos os tipos`() {
        for (task in everyTask) {
            val occs = occurrences(task)
            for (i in 0..minOf(2, occs.size - 4)) {
                val x = occs[i]
                val y = occs[i + 1]
                val z = occs[i + 2]
                val w = occs[i + 3]
                val eve = y.minusDays(1) // último dia da janela de x (é o próprio x na diária)
                val name = "${describe(task)}, janela de $x"

                // No dia dela, concluída duas vezes: a próxima já está consumida.
                assertEquals(name, State(Status.DONE_TODAY, x, y), state(task, x, x, x).short())
                for (today in gapDays(x, y)) {
                    for (records in listOf(listOf(x, today), listOf(today, today), listOf(x, x), listOf(x, x, today), listOf(x, x, x, today, today))) {
                        assertEquals("$name em $today com $records", State(Status.UPCOMING, z, y), state(task, today, *records.toTypedArray()).short())
                    }
                }
                // No dia da consumida ela aparece concluída, sem consumir a seguinte.
                assertEquals(name, State(Status.DONE_TODAY, y, null), state(task, y, x, eve).short())
                // Depois dela e antes da seguinte: nada atrasado, a aberta é a seguinte.
                for (today in gapDays(y, z)) assertEquals("$name em $today", State(Status.UPCOMING, z, null), state(task, today, x, eve).short())
                // SÓ ela: a seguinte está aberta no dia dela e atrasa depois, como qualquer outra.
                assertEquals(name, State(Status.TODAY, z, null), state(task, z, x, eve).short())
                for (today in gapDays(z, w)) assertEquals("$name em $today", State(Status.OVERDUE, z, null), state(task, today, x, eve).short())
                // Muitos registros na mesma janela continuam consumindo uma só.
                assertEquals(name, State(Status.TODAY, z, null), state(task, z, x, x, x, eve, eve).short())

                // A pergunta do lembrete concorda.
                val done = listOf(at(x), at(eve))
                assertTrue(name, TaskRepetition.isSatisfied(task, x, done, zone))
                assertTrue(name, TaskRepetition.isSatisfied(task, y, done, zone))
                assertFalse(name, TaskRepetition.isSatisfied(task, z, done, zone))
                assertFalse(name, TaskRepetition.isSatisfied(task, w, done, zone))
                assertFalse("um registro só não adianta a próxima: $name", TaskRepetition.isSatisfied(task, y, listOf(at(x)), zone))
            }
        }
    }

    @Test
    fun `consumida e depois concluida no proprio dia - duas vezes no dia consome a seguinte, uma vez nao`() {
        for (task in everyTask) {
            val occs = occurrences(task)
            if (occs.size < 4) continue
            val (x, y, z) = occs
            val eve = y.minusDays(1)
            val name = describe(task)
            assertEquals(name, State(Status.DONE_TODAY, y, null), state(task, y, x, eve, y).short())
            assertEquals(name, State(Status.DONE_TODAY, y, z), state(task, y, x, eve, y, y).short())
            assertEquals(name, State(Status.TODAY, z, null), state(task, z, x, eve, y).short())
            assertEquals(name, State(Status.DONE_TODAY, z, null), state(task, z, x, eve, y, y).short())
        }
    }

    @Test
    fun `quem ocorre todo dia nunca atrasa, com qualquer registro`() {
        val everyDay = anchors.flatMap { due ->
            listOf(
                task(ReminderRepeat.DAILY, due),
                task(ReminderRepeat.CUSTOM, due, 1, RecurrenceUnit.DAYS),
                task(ReminderRepeat.CUSTOM, due, byWeekdays = 0b1111111),
                // Intervalo zero ou negativo vale como 1 (dado antigo): também é todo dia.
                task(ReminderRepeat.CUSTOM, due, 0, RecurrenceUnit.DAYS),
                task(ReminderRepeat.CUSTOM, due, -4, RecurrenceUnit.DAYS),
            )
        }
        val random = Random(164)
        for (task in everyDay) {
            val due = TaskSchedule.dueDate(task)!!
            for (offset in 0L..40L) {
                val today = due.plusDays(offset)
                val records = List(random.nextInt(0, 5)) { at(due.plusDays(random.nextLong(-3, offset + 3))) }
                val s = TaskRepetition.state(task, today, records, zone)!!
                assertNotEquals("${describe(task)} em $today", Status.OVERDUE, s.status)
                assertEquals(today, s.occurrence)
            }
        }
    }

    // ---- Modelo independente ----

    /**
     * A regra da 17.5 escrita de novo, sobre a lista de ocorrências varrida dia a dia: janela de cada
     * ocorrência do dia dela ao dia da próxima; satisfeita com registro na janela dela ou dois na da
     * anterior.
     */
    private class Model(val occs: List<LocalDate>, val days: List<LocalDate>) {
        private fun count(i: Int): Int {
            if (i < 0) return 0
            val from = occs[i]
            val until = occs.getOrNull(i + 1)
            return days.count { !it.isBefore(from) && (until == null || it.isBefore(until)) }
        }

        fun satisfied(day: LocalDate): Boolean {
            val i = occs.indexOf(day)
            return i >= 0 && (count(i) >= 1 || count(i - 1) >= 2)
        }

        fun state(today: LocalDate): State {
            val i = occs.indexOfLast { !it.isAfter(today) }
            if (i < 0) return State(Status.UPCOMING, occs.firstOrNull { !it.isBefore(today) }, null)
            val current = occs[i]
            val done = count(i) >= 1 || count(i - 1) >= 2
            val consumed = occs[i + 1].takeIf { count(i) >= 2 }
            return when {
                current == today -> State(if (done) Status.DONE_TODAY else Status.TODAY, today, consumed)
                done -> State(Status.UPCOMING, if (consumed != null) occs[i + 2] else occs[i + 1], consumed)
                else -> State(Status.OVERDUE, current, null)
            }
        }
    }

    private data class State(val status: Status, val occurrence: LocalDate?, val consumedAhead: LocalDate?)

    private fun TaskRepetition.State.short() = State(status, occurrence, consumedAhead)

    @Test
    fun `estado e pergunta do lembrete batem com o modelo, em todos os tipos, com registros sorteados`() {
        val random = Random(1640)
        var checked = 0
        for (task in everyTask) {
            val due = TaskSchedule.dueDate(task)!!
            val occs = occurrences(task)
            // Antes da data, em volta dela e bem depois (a "cada 13 meses" só volta 396 dias depois).
            val todays = (-3L..45L).map(due::plusDays) + List(25) { due.plusDays(random.nextLong(46, 430)) }
            for (today in todays) {
                repeat(4) {
                    val days = List(random.nextInt(0, 6)) { today.plusDays(random.nextLong(-70, 35)) }
                    val instants = days.map { at(it, LocalTime.of(random.nextInt(24), random.nextInt(60))) }.shuffled(random)
                    val model = Model(occs, days)
                    val name = "${describe(task)} em $today com registros em ${days.sorted()}"

                    assertEquals(name, model.state(today), TaskRepetition.state(task, today, instants, zone)!!.short())
                    for (offset in listOf(-40L, -8L, -7L, -1L, 0L, 1L, 2L, 7L, 30L)) {
                        val day = today.plusDays(offset)
                        assertEquals("$name: satisfeita em $day?", model.satisfied(day), TaskRepetition.isSatisfied(task, day, instants, zone))
                    }
                    checked++
                }
            }
        }
        assertTrue("o sorteio tem de ter exercitado a regra", checked > 10_000)
    }

    @Test
    fun `em qualquer conjunto de registros, concluir adiantado nunca cobre duas ocorrencias seguidas`() {
        // "E só ela": duas ocorrências vizinhas sem registro na própria janela nunca estão as duas satisfeitas.
        val random = Random(175)
        for (task in everyTask) {
            val occs = occurrences(task).take(12)
            val first = occs.first()
            val last = occs.last()
            repeat(40) {
                val span = last.toEpochDay() - first.toEpochDay()
                val days = List(random.nextInt(1, 9)) { first.plusDays(random.nextLong(0, span + 1)) }
                val instants = days.map { at(it) }
                for (i in 1 until occs.size - 1) {
                    val own = { index: Int -> days.count { !it.isBefore(occs[index]) && it.isBefore(occs[index + 1]) } }
                    if (own(i - 1) == 0 && own(i) == 0) {
                        assertFalse(
                            "${describe(task)}: ${occs[i]} não tem registro nem na janela dela nem na anterior (registros $days)",
                            TaskRepetition.isSatisfied(task, occs[i], instants, zone),
                        )
                    }
                }
            }
        }
    }

    // ---- Virada de dia ----

    @Test
    fun `virada ao milissegundo - o ultimo instante da vespera e da janela anterior, o primeiro do dia e da propria, em todos os tipos`() {
        for (task in everyTask) {
            val occs = occurrences(task)
            if (occs.size < 3) continue
            val (x, y) = occs
            val startOfY = y.atStartOfDay(zone).toInstant().toEpochMilli()
            val name = describe(task)

            // 23h59min59,999 da véspera: segundo registro da janela de x, consome y.
            val before = listOf(at(x), startOfY - 1)
            assertTrue(name, TaskRepetition.isSatisfied(task, y, before, zone))
            val onDayAhead = TaskRepetition.state(task, y, before, zone)!!
            assertEquals(name, State(Status.DONE_TODAY, y, null), onDayAhead.short())
            if (!TaskSchedule.occursOn(task, y.minusDays(1))) {
                assertEquals(name, y, TaskRepetition.state(task, y.minusDays(1), before, zone)!!.consumedAhead)
            }

            // 00h00min00,000 do dia: é da janela de y, e a de x fica com um registro só.
            val after = listOf(at(x), startOfY)
            assertEquals(name, State(Status.DONE_TODAY, y, null), TaskRepetition.state(task, y, after, zone)!!.short())
            assertNull(name, TaskRepetition.state(task, y.minusDays(1), after, zone)!!.consumedAhead)
            // Só o registro de 00h00, sem o de x: y está feita por ele mesmo.
            assertTrue(name, TaskRepetition.isSatisfied(task, y, listOf(startOfY), zone))
            assertFalse(name, TaskRepetition.isSatisfied(task, y, listOf(startOfY - 1), zone))
        }
    }

    @Test
    fun `virada do estado - a atrasada deixa de ser atrasada a meia-noite do dia da proxima`() {
        val weekly = task(ReminderRepeat.WEEKLY)
        // O estado depende do dia de hoje, não da hora: domingo inteiro atrasada, segunda inteira "hoje".
        assertEquals(State(Status.OVERDUE, monday, null), state(weekly, monday.plusDays(6)).short())
        assertEquals(State(Status.TODAY, monday.plusDays(7), null), state(weekly, monday.plusDays(7)).short())
        // Concluir a atrasada às 23h59 de domingo: sai de atrasadas e NÃO consome a segunda.
        val lateSunday = listOf(at(monday.plusDays(6), LocalTime.of(23, 59)))
        assertEquals(State(Status.UPCOMING, monday.plusDays(7), null), TaskRepetition.state(weekly, monday.plusDays(6), lateSunday, zone)!!.short())
        assertEquals(State(Status.TODAY, monday.plusDays(7), null), TaskRepetition.state(weekly, monday.plusDays(7), lateSunday, zone)!!.short())
    }

    // ---- Fusos ----

    @Test
    fun `o mesmo instante cai em dias diferentes em fusos distantes e muda a resposta`() {
        // 10h30 UTC de 09/11/2026: 00h30 de terça 10/11 em Kiritimati (UTC+14), 23h30 de domingo 08/11 em Pago Pago (UTC-11).
        val instant = Instant.parse("2026-11-09T10:30:00Z").toEpochMilli()
        val nextMonday = monday.plusDays(7)
        val weekly = task(ReminderRepeat.WEEKLY, due = nextMonday)
        val kiritimati = ZoneId.of("Pacific/Kiritimati")
        val pagoPago = ZoneId.of("Pacific/Pago_Pago")
        val tuesday = nextMonday.plusDays(1)

        // Em Kiritimati o registro é de terça: a de segunda está feita.
        assertEquals(State(Status.UPCOMING, nextMonday.plusDays(7), null), TaskRepetition.state(weekly, tuesday, listOf(instant), kiritimati)!!.short())
        assertTrue(TaskRepetition.isSatisfied(weekly, nextMonday, listOf(instant), kiritimati))
        // Em Pago Pago é de domingo, antes da primeira ocorrência: não conta (borda 2).
        assertEquals(State(Status.OVERDUE, nextMonday, null), TaskRepetition.state(weekly, tuesday, listOf(instant), pagoPago)!!.short())
        assertFalse(TaskRepetition.isSatisfied(weekly, nextMonday, listOf(instant), pagoPago))
    }

    @Test
    fun `dia sem meia-noite - o primeiro instante do dia ja e dele`() {
        // 04/11/2018 em São Paulo começou à 01h00 (horário de verão): 23h59min59,999 de 03/11 + 1 ms = 01h00 de 04/11.
        val day3 = LocalDate.of(2018, 11, 3)
        val day4 = LocalDate.of(2018, 11, 4)
        val daily = task(ReminderRepeat.DAILY, due = LocalDate.of(2018, 11, 1))
        val firstOf4 = day4.atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(LocalTime.of(1, 0), Instant.ofEpochMilli(firstOf4).atZone(zone).toLocalTime())

        // Dois registros no dia 3 (o segundo no último milissegundo): consomem o dia 4.
        val ahead = TaskRepetition.state(daily, day3, listOf(at(day3), firstOf4 - 1), zone)!!
        assertEquals(State(Status.DONE_TODAY, day3, day4), ahead.short())
        // Um milissegundo depois o segundo registro é do dia 4: o dia 3 tem um só e nada é consumido.
        val split = listOf(at(day3), firstOf4)
        assertEquals(State(Status.DONE_TODAY, day3, null), TaskRepetition.state(daily, day3, split, zone)!!.short())
        assertEquals(State(Status.DONE_TODAY, day4, null), TaskRepetition.state(daily, day4, split, zone)!!.short())
        assertEquals(State(Status.TODAY, day4.plusDays(1), null), TaskRepetition.state(daily, day4.plusDays(1), split, zone)!!.short())
    }

    @Test
    fun `dia de 25 horas - a hora repetida continua sendo o mesmo dia`() {
        // 01/11/2026 em Nova York: 01h30 acontece duas vezes (fim do horário de verão).
        val newYork = ZoneId.of("America/New_York")
        val day = LocalDate.of(2026, 11, 1)
        val firstPass = day.atTime(1, 30).atZone(newYork).withEarlierOffsetAtOverlap().toInstant().toEpochMilli()
        val secondPass = day.atTime(1, 30).atZone(newYork).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
        assertEquals(3_600_000L, secondPass - firstPass)
        val daily = task(ReminderRepeat.DAILY, due = day.minusDays(2))

        val s = TaskRepetition.state(daily, day, listOf(firstPass, secondPass), newYork)!!

        assertEquals(State(Status.DONE_TODAY, day, day.plusDays(1)), s.short())
        // Em UTC os dois instantes também são do dia 1 (05h30 e 06h30): mesma resposta.
        assertEquals(s, TaskRepetition.state(daily, day, listOf(firstPass, secondPass), ZoneId.of("UTC"))!!)
    }

    @Test
    fun `a ordem dos registros e o tipo da colecao nao mudam a resposta`() {
        val weekly = task(ReminderRepeat.WEEKLY)
        val instants = listOf(at(monday), at(monday.plusDays(3)), at(monday.plusDays(9)), at(monday.plusDays(20)))
        val today = monday.plusDays(10)
        val expected = TaskRepetition.state(weekly, today, instants, zone)

        assertEquals(expected, TaskRepetition.state(weekly, today, instants.reversed(), zone))
        assertEquals(expected, TaskRepetition.state(weekly, today, instants.toSet(), zone))
        assertEquals(expected, TaskRepetition.state(weekly, today, ArrayDeque(instants.shuffled(Random(7))), zone))
    }

    // ---- 29/02 e mensal do 31 ----

    @Test
    fun `mensal de 29 de fevereiro - cai no 28 nos anos comuns e volta ao 29 no bissexto`() {
        val monthly = task(ReminderRepeat.MONTHLY, due = LocalDate.of(2028, 2, 29))
        val feb2029 = LocalDate.of(2029, 2, 28)

        assertEquals(State(Status.TODAY, feb2029, null), state(monthly, feb2029).short())
        // 01/03/2029 não é dia dela (o dia 29 de março é): a de 28/02 fica atrasada.
        assertEquals(State(Status.OVERDUE, feb2029, null), state(monthly, LocalDate.of(2029, 3, 1)).short())
        // Concluída duas vezes em fevereiro de 2029 (janela de 29/01): consome 28/02, não 29/03.
        val ahead = state(monthly, LocalDate.of(2029, 2, 10), LocalDate.of(2029, 1, 29), LocalDate.of(2029, 2, 10))
        assertEquals(State(Status.UPCOMING, LocalDate.of(2029, 3, 29), feb2029), ahead.short())
        assertEquals(State(Status.TODAY, LocalDate.of(2032, 2, 29), null), state(monthly, LocalDate.of(2032, 2, 29)).short())
        assertEquals(LocalDate.of(2032, 1, 29), TaskRepetition.recordsSince(monthly, LocalDate.of(2032, 2, 29)))
    }

    @Test
    fun `mensal do 31 em ano bissexto - fevereiro vai ao 29 e a janela dele acaba em 31 de marco`() {
        val monthly = task(ReminderRepeat.MONTHLY, due = LocalDate.of(2028, 1, 31))
        val feb29 = LocalDate.of(2028, 2, 29)
        val mar31 = LocalDate.of(2028, 3, 31)

        assertEquals(State(Status.TODAY, feb29, null), state(monthly, feb29).short())
        assertEquals(State(Status.OVERDUE, feb29, null), state(monthly, LocalDate.of(2028, 3, 30)).short())
        assertEquals(State(Status.TODAY, mar31, null), state(monthly, mar31).short())
        // 30/03 ainda é janela de 29/02: dois registros nela consomem 31/03 e deixam 30/04 aberta.
        val ahead = state(monthly, LocalDate.of(2028, 3, 30), feb29, LocalDate.of(2028, 3, 30))
        assertEquals(State(Status.UPCOMING, LocalDate.of(2028, 4, 30), mar31), ahead.short())
        assertEquals(State(Status.DONE_TODAY, mar31, null), state(monthly, mar31, feb29, LocalDate.of(2028, 3, 30)).short())
        assertEquals(State(Status.TODAY, LocalDate.of(2028, 4, 30), null), state(monthly, LocalDate.of(2028, 4, 30), feb29, LocalDate.of(2028, 3, 30)).short())
    }

    @Test
    fun `personalizada a cada 12 meses a partir de 29 de fevereiro - um ano de janela`() {
        val yearly = task(ReminderRepeat.CUSTOM, due = LocalDate.of(2028, 2, 29), every = 12, unit = RecurrenceUnit.MONTHS)
        val first = LocalDate.of(2028, 2, 29)
        val second = LocalDate.of(2029, 2, 28)
        val third = LocalDate.of(2030, 2, 28)

        // Dez meses depois, sem registro: ainda atrasada, e é a mesma (janela maior que 62 dias).
        assertEquals(State(Status.OVERDUE, first, null), state(yearly, LocalDate.of(2028, 12, 31)).short())
        assertEquals(State(Status.OVERDUE, first, null), state(yearly, second.minusDays(1)).short())
        assertEquals(State(Status.TODAY, second, null), state(yearly, second).short())
        assertEquals(State(Status.UPCOMING, second, null), state(yearly, LocalDate.of(2028, 12, 31), LocalDate.of(2028, 7, 1)).short())
        val ahead = state(yearly, LocalDate.of(2028, 12, 31), LocalDate.of(2028, 3, 1), LocalDate.of(2028, 12, 31))
        assertEquals(State(Status.UPCOMING, third, second), ahead.short())
        assertEquals(first, TaskRepetition.recordsSince(yearly, LocalDate.of(2029, 6, 1)))
        assertEquals(first, TaskRepetition.recordsSince(yearly, LocalDate.of(2028, 12, 31)))
        // E em 2032 volta ao dia 29.
        assertEquals(State(Status.TODAY, LocalDate.of(2032, 2, 29), null), state(yearly, LocalDate.of(2032, 2, 29)).short())
    }

    // ---- Primeira ocorrência ----

    @Test
    fun `personalizada por dias da semana com a data fora dos dias escolhidos - a primeira ocorrencia e a que vale`() {
        // Data na segunda 02/11, mas só quinta está escolhida: a primeira ocorrência é quinta 05/11.
        val thursdays = task(ReminderRepeat.CUSTOM, byWeekdays = 0b0001000)
        val thursday = monday.plusDays(3)

        assertEquals(State(Status.UPCOMING, thursday, null), state(thursdays, monday).short())
        // Registros entre a data e a primeira ocorrência não contam (borda 2): nada atrasado, nada consumido.
        assertEquals(State(Status.UPCOMING, thursday, null), state(thursdays, monday.plusDays(2), monday, monday.plusDays(1)).short())
        assertEquals(State(Status.TODAY, thursday, null), state(thursdays, thursday, monday, monday.plusDays(1)).short())
        assertFalse(TaskRepetition.isSatisfied(thursdays, thursday, listOf(at(monday), at(monday.plusDays(1))), zone))
        assertEquals(State(Status.OVERDUE, thursday, null), state(thursdays, thursday.plusDays(1)).short())
        assertEquals(thursday, TaskRepetition.recordsSince(thursdays, thursday.plusDays(1)))
        assertEquals(monday.plusDays(2), TaskRepetition.recordsSince(thursdays, monday.plusDays(2)))
    }

    @Test
    fun `a primeira ocorrencia, sem anterior, atrasa e e concluida como as outras`() {
        for (task in everyTask) {
            val occs = occurrences(task)
            val (first, second) = occs
            val name = describe(task)
            // Registro da véspera da primeira não vale por ela, em nenhum tipo.
            assertEquals(name, State(Status.TODAY, first, null), state(task, first, first.minusDays(1), first.minusDays(1)).short())
            assertFalse(name, TaskRepetition.isSatisfied(task, first, listOf(at(first.minusDays(1)), at(first.minusDays(2))), zone))
            assertEquals(name, State(Status.DONE_TODAY, first, null), state(task, first, first.minusDays(1), first).short())
            assertEquals(name, State(Status.DONE_TODAY, first, second), state(task, first, first, first).short())
        }
    }

    // ---- applies ----

    @Test
    fun `a regra vale so para quem tem data e repete, qualquer que seja a configuracao`() {
        for (repeat in ReminderRepeat.entries) {
            val withDate = task(repeat, unit = RecurrenceUnit.DAYS)
            val noDate = withDate.copy(dueDate = null)
            assertEquals("$repeat com data", repeat != ReminderRepeat.NONE, TaskRepetition.applies(withDate))
            assertFalse("$repeat sem data", TaskRepetition.applies(noDate))
            assertNull(TaskRepetition.state(noDate, monday, listOf(at(monday)), zone))
            assertFalse(TaskRepetition.isSatisfied(noDate, monday, listOf(at(monday)), zone))
        }
        // Tarefa que DEIXOU de repetir, com os registros de quando repetia: fora da regra (borda 3).
        val stopped = task(ReminderRepeat.NONE)
        assertNull(TaskRepetition.state(stopped, monday.plusDays(3), listOf(at(monday), at(monday.plusDays(1))), zone))
        assertFalse(TaskRepetition.isSatisfied(stopped, monday, listOf(at(monday), at(monday)), zone))
    }

    // ---- recordsSince ----

    @Test
    fun `recordsSince - a ocorrencia anterior a mais recente, em cada tipo`() {
        fun since(task: Task, today: LocalDate) = TaskRepetition.recordsSince(task, today)

        // Diária: ontem. No primeiro dia, o próprio dia.
        assertEquals(monday.plusDays(4), since(task(ReminderRepeat.DAILY), monday.plusDays(5)))
        assertEquals(monday, since(task(ReminderRepeat.DAILY), monday))
        // Dias úteis, no domingo: a mais recente é sexta, a anterior é quinta. Na segunda: sexta.
        assertEquals(monday.plusDays(3), since(task(ReminderRepeat.WEEKDAYS), monday.plusDays(6)))
        assertEquals(monday.plusDays(4), since(task(ReminderRepeat.WEEKDAYS), monday.plusDays(7)))
        // Mensal do 31, em 15/03: a mais recente é 28/02, a anterior é 31/01.
        val monthly31 = task(ReminderRepeat.MONTHLY, due = LocalDate.of(2026, 1, 31))
        assertEquals(LocalDate.of(2026, 1, 31), since(monthly31, LocalDate.of(2026, 3, 15)))
        assertEquals(LocalDate.of(2026, 2, 28), since(monthly31, LocalDate.of(2026, 3, 31)))
        // A cada 3 dias, no quinto dia: a mais recente é o dia 3, a anterior é a data.
        assertEquals(monday, since(task(ReminderRepeat.CUSTOM, every = 3, unit = RecurrenceUnit.DAYS), monday.plusDays(5)))
        // A cada 2 semanas, 20 dias depois: a mais recente é o dia 14, a anterior é a data.
        assertEquals(monday, since(task(ReminderRepeat.CUSTOM, every = 2, unit = RecurrenceUnit.WEEKS), monday.plusDays(20)))
        // Segunda e quinta, no sábado: a mais recente é quinta, a anterior é segunda.
        assertEquals(monday, since(task(ReminderRepeat.CUSTOM, byWeekdays = 0b0001001), monday.plusDays(5)))
        // Antes da data, e a personalizada que nunca ocorre: hoje (não há o que ler).
        assertEquals(monday.minusDays(9), since(task(ReminderRepeat.MONTHLY), monday.minusDays(9)))
        assertEquals(monday.plusDays(40), since(task(ReminderRepeat.CUSTOM), monday.plusDays(40)))
    }

    @Test
    fun `recordsSince basta - cortar os registros anteriores nao muda o estado nem a pergunta do lembrete, em todos os tipos`() {
        val random = Random(176)
        for (task in everyTask) {
            val due = TaskSchedule.dueDate(task)!!
            val occs = occurrences(task)
            val todays = (-2L..40L).map(due::plusDays) + List(15) { due.plusDays(random.nextLong(41, 430)) }
            for (today in todays) {
                val since = TaskRepetition.recordsSince(task, today)
                assertFalse("a consulta nunca começa depois de hoje", since.isAfter(today))
                repeat(3) {
                    val all = List(random.nextInt(0, 7)) { at(today.plusDays(random.nextLong(-450, 3)), LocalTime.of(random.nextInt(24), 0)) }
                    val cut = all.filter { !Instant.ofEpochMilli(it).atZone(zone).toLocalDate().isBefore(since) }
                    val name = "${describe(task)} em $today, a partir de $since"

                    assertEquals(name, TaskRepetition.state(task, today, all, zone), TaskRepetition.state(task, today, cut, zone))
                    // A pergunta do lembrete sobre a ocorrência mais recente e sobre a próxima (borda 6).
                    val current = occs.lastOrNull { !it.isAfter(today) }
                    val next = occs.firstOrNull { it.isAfter(today) }
                    for (occurrence in listOfNotNull(current, next)) {
                        assertEquals(
                            "$name: satisfeita em $occurrence?",
                            TaskRepetition.isSatisfied(task, occurrence, all, zone),
                            TaskRepetition.isSatisfied(task, occurrence, cut, zone),
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `recordsSince e a ocorrencia anterior a mais recente por varredura, em todos os tipos`() {
        for (task in everyTask) {
            val due = TaskSchedule.dueDate(task)!!
            val occs = occurrences(task)
            for (offset in (-2L..120L) + listOf(200L, 365L, 366L, 397L, 430L)) {
                val today = due.plusDays(offset)
                val i = occs.indexOfLast { !it.isAfter(today) }
                val expected = when {
                    i < 0 -> today
                    i == 0 -> occs[0]
                    else -> occs[i - 1]
                }
                assertEquals("${describe(task)} em $today", expected, TaskRepetition.recordsSince(task, today))
            }
        }
    }

    /** Os dias entre duas ocorrências vizinhas que não são dia da tarefa: o primeiro, o do meio e o último. */
    private fun gapDays(from: LocalDate, until: LocalDate): Set<LocalDate> {
        val gap = until.toEpochDay() - from.toEpochDay()
        if (gap <= 1) return emptySet()
        return setOf(from.plusDays(1), from.plusDays(gap / 2), until.minusDays(1)).filter { it.isAfter(from) && it.isBefore(until) }.toSet()
    }
}
