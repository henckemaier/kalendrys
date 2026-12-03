package com.kalendrys.app.domain.guide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Catálogo do guia (ADR-0005 13.5 e 14.1): chave única e no formato, 2 a 4 passos, os quatro do portão 2. */
class GuideCatalogTest {

    @Test
    fun `as chaves sao unicas e no formato`() {
        val keys = GuideCatalog.entries.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        keys.forEach { assertTrue("chave '$it' fora do formato", GuideCatalog.KEY_FORMAT.matches(it)) }
    }

    @Test
    fun `o formato da chave recusa acento, maiuscula, espaco e numero`() {
        listOf("Supino", "supino reto", "agachamento_búlgaro", "supino__reto", "_supino", "supino_", "rosca2").forEach {
            assertTrue("'$it' devia ser recusada", !GuideCatalog.KEY_FORMAT.matches(it))
        }
    }

    @Test
    fun `cada exercicio tem de 2 a 4 passos`() {
        GuideCatalog.entries.forEach { assertTrue("${it.key}: ${it.steps.size} passos", it.steps.size in 2..4) }
    }

    @Test
    fun `os quatro do portao 2, com o nome exato do app e a vista`() {
        assertEquals(
            listOf("supino_reto_halteres", "levantamento_terra_romeno_halteres", "elevacao_lateral", "cadeira_extensora"),
            GuideCatalog.entries.map { it.key },
        )
        GuideCatalog.entries.forEach { e -> e.steps.forEach { assertEquals("${e.key}: vista do passo", e.view, it.pose.view) } }
        val bench = GuideCatalog.find("supino_reto_halteres")!!
        assertEquals("Supino reto com halteres", bench.name)
        assertEquals(View.SIDE, bench.view)
        assertEquals(3, bench.steps.size)
        val rdl = GuideCatalog.find("levantamento_terra_romeno_halteres")!!
        assertEquals("Levantamento terra romeno com halteres", rdl.name)
        assertEquals(4, rdl.steps.size)
        val raise = GuideCatalog.find("elevacao_lateral")!!
        assertEquals("Elevação lateral", raise.name)
        assertEquals(View.FRONT, raise.view)
        val machine = GuideCatalog.find("cadeira_extensora")!!
        assertEquals("Cadeira extensora", machine.name)
        assertEquals(View.SIDE, machine.view)
        assertNull(GuideCatalog.find("nao_existe"))
    }

    @Test
    fun `terra romeno - mesma dobra de joelho em todos os passos, quadril para tras e halteres rente as pernas`() {
        val rdl = GuideCatalog.find("levantamento_terra_romeno_halteres")!!
        val knees = rdl.steps.map { it.pose.near.knee }.toSet()
        assertEquals("a ficha pede a mesma leve dobra", 1, knees.size)
        val points = rdl.steps.map { PoseGeometry.points(it.pose) }
        assertTrue("o quadril vai para trás", points[2].hip.x < points[1].hip.x && points[1].hip.x < points[0].hip.x)
        // Embaixo (passo 3, A1 do Esquadro): os halteres PASSARAM dos joelhos, um pouco abaixo deles, e
        // continuam rente às pernas (o halter a menos de 0,05 da perna, medida na altura da mão).
        val bottom = points[2]
        val below = bottom.near.knee.y - bottom.near.hand.y
        assertTrue("halteres não passaram dos joelhos (abaixo = $below)", below > 0.01)
        assertTrue("halteres baixos demais (abaixo = $below)", below < 0.08)
        val k = bottom.near.knee
        val a = bottom.near.ankle
        val legX = k.x + (a.x - k.x) * (k.y - bottom.near.hand.y) / (k.y - a.y)
        val gap = bottom.near.hand.x - Skeleton.DUMBBELL_EXTENT - legX
        assertTrue("halter longe da perna ou dentro dela (folga = $gap)", gap in 0.0..0.05)
        // Portão 2: a cabeça passa bem menos dos pés (no G0 passava 0,29 da ponta); o equilíbrio é do PoseCheck.
        val beyond = bottom.headCenter.x + Skeleton.HEAD_HALF_WIDTH - bottom.near.toe.x
        assertTrue("cabeça além dos pés = $beyond", beyond < 0.2)
    }

    @Test
    fun `supino - embaixo o punho fica acima do cotovelo, o cotovelo acima do tampo, e em cima os bracos estendidos`() {
        val bench = GuideCatalog.find("supino_reto_halteres")!!
        val down = PoseGeometry.points(bench.steps[1].pose)
        assertEquals("antebraço vertical", down.near.elbow.x, down.near.hand.x, 1e-6)
        assertTrue(down.near.hand.y > down.near.elbow.y)
        // O defeito do portão G0: o cotovelo descia para dentro do banco. Agora fica acima do tampo.
        val top = bench.steps[1].pose.props.filterIsInstance<Prop.FlatBench>().single().top
        assertTrue("cotovelo dentro do banco (y = ${down.near.elbow.y})", down.near.elbow.y > top)
        assertEquals(0.0, bench.steps[0].pose.near.elbow, 0.0)
        assertEquals(0.0, bench.steps[2].pose.near.elbow, 0.0)
    }

    @Test
    fun `terra romeno - nos passos 2 e 3 as duas anilhas ficam a frente da perna e nao por cima do joelho (14_11)`() {
        val rdl = GuideCatalog.find("levantamento_terra_romeno_halteres")!!
        for (i in listOf(1, 2)) {
            val pose = rdl.steps[i].pose
            assertTrue(pose.props.filterIsInstance<Prop.Dumbbell>().all { it.alongLegs })
            val p = PoseGeometry.points(pose)
            val (back, front) = PoseGeometry.dumbbellPlates(p.near.hand)
            // As duas anilhas à frente do joelho: longe dele mais que a meia-largura ali e o raio.
            for (plate in listOf(back, front)) {
                val clearance = plate.distanceTo(p.near.knee) - Skeleton.widths(View.SIDE, Segment.SHIN).start / 2 - Skeleton.DUMBBELL_RADIUS
                assertTrue("passo ${i + 1}: anilha em cima do joelho ($clearance)", clearance >= -PoseCheck.CONTACT_OVERLAP)
                assertTrue("passo ${i + 1}: anilha atrás do joelho", plate.x > p.near.knee.x)
            }
        }
        // Os passos 1 e 4 (em pé) não mudaram.
        assertTrue(rdl.steps.first().pose.props.filterIsInstance<Prop.Dumbbell>().none { it.alongLegs })
    }

    @Test
    fun `o halter tem as duas anilhas na diagonal, a de tras acima e a da frente abaixo da mao`() {
        val hand = Point(0.5, 0.5)
        val (back, front) = PoseGeometry.dumbbellPlates(hand)
        assertEquals(Point(0.5 - 0.024, 0.5 + 0.018).x, back.x, 1e-12)
        assertEquals(0.5 + 0.018, back.y, 1e-12)
        assertEquals(0.5 + 0.024, front.x, 1e-12)
        assertEquals(0.5 - 0.018, front.y, 1e-12)
    }

    @Test
    fun `elevacao lateral - em cima o cotovelo na altura do ombro, embaixo o halter ao lado da coxa, mesma dobra`() {
        val raise = GuideCatalog.find("elevacao_lateral")!!
        assertEquals(1, raise.steps.map { it.pose.near.elbow }.toSet().size)
        val down = PoseGeometry.points(raise.steps[0].pose)
        val up = PoseGeometry.points(raise.steps[1].pose)
        assertEquals("cotovelo na altura do ombro", up.near.shoulder.y, up.near.elbow.y, 1e-6)
        assertTrue("mão acima do ombro", up.near.hand.y <= up.near.shoulder.y)
        val thighEdge = down.near.hip.x + Skeleton.widths(View.FRONT, Segment.THIGH).start / 2
        assertTrue("halter sobre a coxa", down.near.hand.x - Skeleton.DUMBBELL_EXTENT >= thighEdge)
    }

    @Test
    fun `cadeira extensora - joelho no eixo em todos os passos, estende sem travar e o rolo perto do tornozelo`() {
        val machine = GuideCatalog.find("cadeira_extensora")!!
        for (step in machine.steps) {
            val chair = step.pose.props.filterIsInstance<Prop.MachineChair>().single()
            val p = PoseGeometry.points(step.pose)
            assertTrue("joelho fora do eixo", p.near.knee.distanceTo(chair.pivot) < 1e-6)
            val pad = PoseGeometry.machinePad(p, chair)
            assertTrue("rolo longe do tornozelo", pad.distanceTo(p.near.ankle) < 0.1)
            // 14.11: tangente à frente da perna, do eixo dela a meia-largura ali mais o raio do rolo.
            val along = (p.near.ankle - p.near.knee) * (1.0 / Skeleton.SHIN)
            val foot = p.near.ankle - along * PoseGeometry.PAD_FROM_ANKLE
            val expected = Skeleton.halfWidth(View.SIDE, Segment.SHIN, 1 - PoseGeometry.PAD_FROM_ANKLE / Skeleton.SHIN) + PoseGeometry.PAD_RADIUS
            assertEquals(expected, pad.distanceTo(foot), 1e-9)
            assertTrue("rolo atrás da perna", (pad - foot).let { it.x * -along.y + it.y * along.x } > 0)
        }
        assertEquals(90.0, machine.steps[0].pose.near.knee, 0.0)
        val extended = machine.steps[1].pose.near.knee
        assertTrue("estendida sem travar: $extended", extended > 0.0 && extended <= 10.0)
    }
}
