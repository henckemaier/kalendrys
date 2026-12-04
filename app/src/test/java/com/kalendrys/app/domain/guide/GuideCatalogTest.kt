package com.kalendrys.app.domain.guide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            GuideCatalog.entries.take(4).map { it.key },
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

    // ---- B3, lote 1 (ADR-0005 14.17) ----

    private val lot1 = listOf(
        "rosca_direta", "rosca_martelo", "rosca_alternada",
        "supino_halteres_pegada_neutra", "triceps_testa_halteres", "triceps_frances_halter",
    )

    private fun entry(key: String) = GuideCatalog.find(key)!!

    @Test
    fun `lote 1 - os seis depois dos quatro, com nome, vista, lados e tres passos`() {
        assertEquals(lot1, GuideCatalog.entries.drop(4).take(6).map { it.key })
        val names = mapOf(
            "rosca_direta" to "Rosca direta",
            "rosca_martelo" to "Rosca martelo",
            "rosca_alternada" to "Rosca alternada",
            "supino_halteres_pegada_neutra" to "Supino com halteres pegada neutra",
            "triceps_testa_halteres" to "Tríceps testa com halteres",
            "triceps_frances_halter" to "Tríceps francês com halter",
        )
        for (key in lot1) {
            val e = entry(key)
            assertEquals(names[key], e.name)
            assertEquals("$key: vista", View.SIDE, e.view)
            assertEquals("$key: passos", 3, e.steps.size)
            assertEquals("$key: um lado só só na alternada", key != "rosca_alternada", e.bilateral)
            // Ida e volta: o último passo é o primeiro.
            assertEquals("$key: volta à posição inicial", e.steps.first().pose, e.steps.last().pose)
        }
    }

    /**
     * Critério 4 da 14.17: só o que a ficha diz que se move muda entre os passos; o resto (quadril, tronco,
     * pescoço, cada ângulo de cada lado, apoios e acessórios) é igual em todos.
     */
    @Test
    fun `lote 1 - so as articulacoes que a ficha move mudam entre os passos`() {
        val moving = mapOf(
            "rosca_direta" to setOf("NEAR elbow", "FAR elbow"),
            "rosca_martelo" to setOf("NEAR elbow", "FAR elbow"),
            // Na alternada o punho da frente vira a palma para cima (14.26 O-e): a pegada do halter muda.
            "rosca_alternada" to setOf("NEAR elbow", "props"),
            "supino_halteres_pegada_neutra" to setOf("NEAR shoulder", "FAR shoulder", "NEAR elbow", "FAR elbow"),
            "triceps_testa_halteres" to setOf("NEAR elbow", "FAR elbow"),
            "triceps_frances_halter" to setOf("NEAR elbow", "FAR elbow"),
        )
        for (key in lot1) {
            val poses = entry(key).steps.map { it.pose }
            fun values(pose: Pose): Map<String, Any> = buildMap {
                put("hip", pose.hip)
                put("trunk", pose.trunk)
                put("neck", pose.neck)
                put("supports", pose.supports)
                put("props", pose.props)
                for (side in Side.entries) {
                    val l = pose.limbs(side)
                    put("$side shoulder", l.shoulder)
                    put("$side elbow", l.elbow)
                    put("$side hip", l.hip)
                    put("$side knee", l.knee)
                    put("$side ankle", l.ankle)
                }
            }
            val all = poses.map(::values)
            val changed = all.first().keys.filter { k -> all.map { it[k] }.toSet().size > 1 }.toSet()
            assertEquals("$key: o que muda", moving.getValue(key), changed)
        }
    }

    @Test
    fun `roscas - cotovelo no mesmo lugar, junto ao tronco, e em cima o halter perto do ombro`() {
        for (key in listOf("rosca_direta", "rosca_martelo", "rosca_alternada")) {
            val points = entry(key).steps.map { PoseGeometry.points(it.pose) }
            // O cotovelo não sai do lugar, e fica embaixo do ombro (junto ao tronco).
            assertEquals("$key: cotovelo parado", 1, points.map { it.near.elbow }.toSet().size)
            assertEquals("$key: cotovelo junto ao tronco", points[0].shoulder.x, points[0].near.elbow.x, 1e-9)
            assertEquals("$key: braços estendidos no início", 0.0, entry(key).steps[0].pose.near.elbow, 0.0)
            val top = points[1]
            assertTrue("$key: halter longe do ombro", top.near.hand.distanceTo(top.shoulder) < 0.15)
            assertTrue("$key: halter na frente do corpo", top.near.hand.x > top.shoulder.x)
            // Tronco reto e vertical.
            entry(key).steps.forEach { assertEquals(0.0, it.pose.trunk, 0.0) }
        }
    }

    @Test
    fun `rosca alternada - lados separados, o de tras estendido e igual em todos os passos`() {
        val e = entry("rosca_alternada")
        assertEquals(false, e.bilateral)
        val far = e.steps.map { it.pose.far }.toSet()
        assertEquals("lado parado igual em todos os passos", 1, far.size)
        assertEquals("o de trás estendido", 0.0, far.single().elbow, 0.0)
        val up = e.steps[1].pose
        assertTrue("um braço de cada vez", up.near != up.far)
        // 14.26 O-f: o braço de trás levemente à frente (até 10°), igual em todos os passos.
        assertTrue("braço de trás fora de 0..10°", far.single().shoulder > 0.0 && far.single().shoulder <= 10.0)
        assertEquals(e.steps[0].pose.near.copy(shoulder = far.single().shoulder), e.steps[0].pose.far)
        // E o halter dele aparece à frente da coxa: a anilha da frente além da forma dela.
        val p = PoseGeometry.points(e.steps[0].pose)
        val farBell = e.steps[0].pose.props.filterIsInstance<Prop.Dumbbell>().single { it.side == Side.FAR }
        val front = PoseGeometry.dumbbellPlates(p, farBell).toList().maxOf { it.x }
        val thighFront = p.hip.x + Skeleton.widths(View.SIDE, Segment.THIGH).start / 2
        assertTrue("halter de trás escondido atrás da coxa", front - Skeleton.DUMBBELL_RADIUS > thighFront)
    }

    // ---- Pegada do halter (ADR-0005 14.26, O-e) ----

    private fun grips(key: String, side: Side) = entry(key).steps.map { step ->
        step.pose.props.filterIsInstance<Prop.Dumbbell>().single { it.side == side }.grip
    }

    @Test
    fun `pegada - de lado na martelo, no supino neutro e no triceps testa, de ponta nos pares deles`() {
        val side = List(3) { DumbbellGrip.SIDE_ON }
        val end = List(3) { DumbbellGrip.END_ON }
        for (s in Side.entries) {
            assertEquals(side, grips("rosca_martelo", s))
            assertEquals(side, grips("supino_halteres_pegada_neutra", s))
            assertEquals(side, grips("triceps_testa_halteres", s))
            assertEquals(end, grips("rosca_direta", s))
            assertEquals(end, grips("supino_reto_halteres", s))
        }
        // Alternada: a mão da frente vira a palma para cima no passo 2; a de trás fica de lado.
        assertEquals(listOf(DumbbellGrip.SIDE_ON, DumbbellGrip.END_ON, DumbbellGrip.SIDE_ON), grips("rosca_alternada", Side.NEAR))
        assertEquals(side, grips("rosca_alternada", Side.FAR))
        // O que já estava aprovado continua de ponta.
        for (key in listOf("levantamento_terra_romeno_halteres", "elevacao_lateral", "triceps_frances_halter")) {
            entry(key).steps.flatMap { it.pose.props.filterIsInstance<Prop.Dumbbell>() }.forEach { assertEquals(key, DumbbellGrip.END_ON, it.grip) }
        }
    }

    @Test
    fun `pegada de lado - a haste atravessada em relacao ao antebraco, uma anilha em cada ponta`() {
        for (step in entry("rosca_martelo").steps + entry("triceps_testa_halteres").steps) {
            val p = PoseGeometry.points(step.pose)
            val bell = step.pose.props.filterIsInstance<Prop.Dumbbell>().single { it.side == Side.NEAR }
            val (a, b) = PoseGeometry.dumbbellPlates(p, bell)
            val forearm = p.near.hand - p.near.elbow
            val handle = b - a
            assertEquals("haste atravessada", 0.0, forearm.x * handle.x + forearm.y * handle.y, 1e-9)
            assertEquals(Skeleton.DUMBBELL_SIDE_HALF, a.distanceTo(p.near.hand), 1e-9)
            assertEquals(Skeleton.DUMBBELL_SIDE_HALF, b.distanceTo(p.near.hand), 1e-9)
        }
    }

    @Test
    fun `nenhum par de exercicios do catalogo tem todos os passos iguais`() {
        val all = GuideCatalog.entries
        for (i in all.indices) for (j in i + 1 until all.size) {
            assertTrue("${all[i].key} e ${all[j].key} iguais", all[i].steps != all[j].steps)
        }
    }

    @Test
    fun `supino pegada neutra - embaixo antebraco vertical, cotovelo acima do tampo e perto do corpo`() {
        val e = entry("supino_halteres_pegada_neutra")
        val down = PoseGeometry.points(e.steps[1].pose)
        assertEquals("antebraço vertical", down.near.elbow.x, down.near.hand.x, 1e-6)
        assertTrue(down.near.hand.y > down.near.elbow.y)
        val top = e.steps[1].pose.props.filterIsInstance<Prop.FlatBench>().single().top
        assertTrue("cotovelo dentro do banco (y = ${down.near.elbow.y})", down.near.elbow.y > top)
        // Perto do corpo: o braço quase na linha do tronco (deitado, o tronco é horizontal).
        assertTrue("cotovelo longe do tronco", kotlin.math.abs(down.near.elbow.y - down.shoulder.y) < 0.03)
        assertEquals(0.0, e.steps[0].pose.near.elbow, 0.0)
        e.steps.forEach { assertTrue(Support.BACK_ON_BENCH in it.pose.supports && Support.FEET_ON_FLOOR in it.pose.supports) }
    }

    @Test
    fun `triceps testa - braco parado apontando para cima e embaixo o halter ao lado da cabeca`() {
        val e = entry("triceps_testa_halteres")
        val points = e.steps.map { PoseGeometry.points(it.pose) }
        assertEquals("cotovelo parado", 1, points.map { it.near.elbow }.toSet().size)
        val p = points[1]
        // O cotovelo aponta para cima: bem acima do ombro, quase na vertical dele.
        assertTrue("cotovelo para cima", p.near.elbow.y - p.shoulder.y > 0.15)
        assertTrue("cotovelo quase na vertical do ombro", kotlin.math.abs(p.near.elbow.x - p.shoulder.x) < 0.03)
        // Halter ao lado da cabeça: perto dela, do lado da cabeça (à esquerda do ombro) e abaixo do cotovelo.
        assertTrue("halter longe da cabeça", p.near.hand.distanceTo(p.headCenter) < 0.15)
        assertTrue("halter do lado da cabeça", p.near.hand.x < p.shoulder.x)
        assertTrue("halter abaixo do cotovelo", p.near.hand.y < p.near.elbow.y)
        // Em cima, acima do peito com os braços estendidos.
        assertEquals(0.0, e.steps[0].pose.near.elbow, 0.0)
        assertTrue(points[0].near.hand.y > points[0].near.elbow.y)
    }

    @Test
    fun `triceps frances - sentado no banco, cotovelos para cima perto da cabeca e o halter atras dela`() {
        val e = entry("triceps_frances_halter")
        e.steps.forEach {
            assertEquals(setOf(Support.SEATED_ON_BENCH, Support.FEET_ON_FLOOR), it.pose.supports)
            // Um halter só, seguro com as duas mãos: os dois braços iguais.
            assertEquals(1, it.pose.props.filterIsInstance<Prop.Dumbbell>().size)
            assertEquals(0.0, it.pose.trunk, 0.0)
            assertEquals(0.0, it.pose.neck, 0.0)
        }
        val points = e.steps.map { PoseGeometry.points(it.pose) }
        assertEquals("cotovelo parado", 1, points.map { it.near.elbow }.toSet().size)
        val up = points[0]
        assertTrue("halter acima da cabeça", up.near.hand.y > up.headCenter.y + Skeleton.HEAD_HALF_HEIGHT)
        val down = points[1]
        // Cotovelo perto da cabeça e acima dela.
        assertTrue("cotovelo longe da cabeça", kotlin.math.abs(down.near.elbow.x - down.headCenter.x) < 0.05)
        assertTrue("cotovelo abaixo da cabeça", down.near.elbow.y > down.headCenter.y)
        // Halter atrás da cabeça, sem cobri-la, na altura dela.
        assertTrue("halter não está atrás da cabeça", down.near.hand.x + Skeleton.DUMBBELL_EXTENT < down.headCenter.x - Skeleton.HEAD_HALF_WIDTH)
        assertTrue("halter fora da altura da cabeça", kotlin.math.abs(down.near.hand.y - down.headCenter.y) < Skeleton.HEAD_HALF_HEIGHT)
        // Os joelhos além da ponta do banco: a perna desce na frente dele até o chão.
        val bench = e.steps[0].pose.props.filterIsInstance<Prop.FlatBench>().single()
        assertTrue("joelho em cima do banco", down.near.knee.x - Skeleton.widths(View.SIDE, Segment.SHIN).start / 2 > bench.right)
    }

    // ---- B3, lote 2 (ADR-0005 14.17) ----

    private val lot2 = listOf("remada_unilateral_banco", "agachamento_bulgaro_halteres", "elevacao_quadril_halter_banco")

    /** O que muda entre os passos de cada pose ([Pose] inteira, campo a campo), para o critério 4. */
    private fun changed(key: String): Set<String> {
        fun values(pose: Pose): Map<String, Any> = buildMap {
            put("hip", pose.hip)
            put("trunk", pose.trunk)
            put("neck", pose.neck)
            put("supports", pose.supports)
            put("props", pose.props)
            put("trunkDepth", pose.trunkDepth)
            for (side in Side.entries) {
                val l = pose.limbs(side)
                put("$side upperArmDepth", l.upperArmDepth)
                put("$side forearmDepth", l.forearmDepth)
                put("$side thighDepth", l.thighDepth)
                put("$side shinDepth", l.shinDepth)
                put("$side shoulder", l.shoulder)
                put("$side elbow", l.elbow)
                put("$side hip", l.hip)
                put("$side knee", l.knee)
                put("$side ankle", l.ankle)
            }
        }
        val all = entry(key).steps.map { values(it.pose) }
        return all.first().keys.filter { k -> all.map { it[k] }.toSet().size > 1 }.toSet()
    }

    @Test
    fun `lote 2 - os tres depois do lote 1, com nome, vista, lados e tres passos`() {
        assertEquals(lot2, GuideCatalog.entries.drop(10).take(3).map { it.key })
        val names = mapOf(
            "remada_unilateral_banco" to "Remada unilateral no banco",
            "agachamento_bulgaro_halteres" to "Agachamento búlgaro com halteres",
            "elevacao_quadril_halter_banco" to "Elevação de quadril com halter no banco",
        )
        for (key in lot2) {
            val e = entry(key)
            assertEquals(names[key], e.name)
            assertEquals("$key: vista", View.SIDE, e.view)
            assertEquals("$key: passos", 3, e.steps.size)
            assertEquals("$key: volta à posição inicial", e.steps.first().pose, e.steps.last().pose)
        }
        // Os de um lado só declaram os lados separados.
        assertEquals(false, entry("remada_unilateral_banco").bilateral)
        assertEquals(false, entry("agachamento_bulgaro_halteres").bilateral)
        assertEquals(true, entry("elevacao_quadril_halter_banco").bilateral)
    }

    /**
     * Critério 4: só o que a ficha move muda. No búlgaro e na elevação de quadril a ficha move o quadril com os pés
     * (e as costas) presos: os ângulos de quadril, joelho e tornozelo mudam porque o quadril muda, e o tornozelo
     * acompanha para o pé continuar deitado onde está.
     */
    @Test
    fun `lote 2 - so o que a ficha move muda entre os passos`() {
        val legs = { side: String -> setOf("$side hip", "$side knee", "$side ankle") }
        assertEquals(setOf("NEAR shoulder", "NEAR elbow"), changed("remada_unilateral_banco"))
        assertEquals(setOf("hip") + legs("NEAR") + legs("FAR"), changed("agachamento_bulgaro_halteres"))
        assertEquals(setOf("hip", "trunk") + legs("NEAR") + legs("FAR"), changed("elevacao_quadril_halter_banco"))
    }

    @Test
    fun `remada - braco de apoio e pernas parados, embaixo o halter sob o ombro, em cima perto da cintura`() {
        val e = entry("remada_unilateral_banco")
        assertEquals("lado de apoio igual em todos os passos", 1, e.steps.map { it.pose.far }.toSet().size)
        val points = e.steps.map { PoseGeometry.points(it.pose) }
        val down = points[0]
        assertEquals("braço na vertical", down.shoulder.x, down.near.hand.x, 1e-9)
        val up = points[1]
        assertTrue("halter longe da cintura", up.near.hand.distanceTo(up.hip) < 0.15)
        assertTrue("cotovelo não foi para trás e para cima", up.near.elbow.y > up.shoulder.y && up.near.elbow.x < up.shoulder.x)
        assertEquals("antebraço na vertical em cima", up.near.elbow.x, up.near.hand.x, 1e-6)
        assertEquals("só o halter da mão da frente", listOf(Prop.Dumbbell(Side.NEAR)), e.steps[0].pose.props.filterIsInstance<Prop.Dumbbell>())
    }

    @Test
    fun `bulgaro - pes parados, embaixo o joelho da frente sobre o pe e o de tras perto do chao sem tocar`() {
        val e = entry("agachamento_bulgaro_halteres")
        val points = e.steps.map { PoseGeometry.points(it.pose) }
        assertEquals("pé da frente parado", 1, points.map { Math.round(it.near.ankle.x * 1e6) to Math.round(it.near.toe.x * 1e6) }.toSet().size)
        assertEquals("pé de trás parado", 1, points.map { Math.round(it.far.ankle.x * 1e6) to Math.round(it.far.ankle.y * 1e6) }.toSet().size)
        assertTrue("em pé, perna da frente quase estendida", e.steps[0].pose.near.knee < 10.0)
        val bottom = points[1]
        val knee = e.steps[1].pose.near.knee
        assertTrue("joelho da frente dobrado: $knee", knee in 80.0..110.0)
        assertTrue("joelho da frente fora do pé", bottom.near.knee.x in bottom.near.heel.x..bottom.near.toe.x)
        val rearKnee = bottom.far.knee.y - Skeleton.widths(View.SIDE, Segment.SHIN).start / 2
        assertTrue("joelho de trás tocando o chão ou longe dele: $rearKnee", rearKnee in 0.01..0.1)
        // Tronco firme e levemente à frente.
        e.steps.forEach { assertEquals(8.0, it.pose.trunk, 0.0) }
    }

    @Test
    fun `elevacao de quadril - sentado no chao, em cima tronco alinhado com as coxas e joelhos a 90`() {
        val e = entry("elevacao_quadril_halter_banco")
        val points = e.steps.map { PoseGeometry.points(it.pose) }
        val seated = points[0]
        val sit = seated.hip.y - Skeleton.widths(View.SIDE, Segment.TRUNK).start / 2
        assertTrue("sentado: o quadril encosta no chão ($sit)", sit in -0.005..0.01)
        val top = e.steps[1].pose
        assertEquals("tronco na horizontal", -90.0, top.trunk, 1e-9)
        assertEquals("tronco alinhado com as coxas", 0.0, top.near.hip, 1e-6)
        assertEquals("joelhos em ângulo reto", 90.0, top.near.knee, 1e-6)
        assertEquals("pés parados", 1, points.map { Math.round(it.near.ankle.x * 1e6) }.toSet().size)
        // A borda nas costas em todos os passos, tangente, na parte de cima.
        val bench = top.props.filterIsInstance<Prop.FlatBench>().single()
        for (step in e.steps) {
            val edge = PoseCheck.backEdge(step.pose, bench)
            assertEquals(0.0, edge.gap, 1e-9)
            assertTrue(edge.fraction > 0.5)
        }
        // O halter sobre o quadril: no mesmo lugar do corpo em todos os passos, do lado da frente do tronco.
        val offsets = points.map { it.near.hand.distanceTo(it.hip) }
        assertEquals(offsets[0], offsets[1], 1e-9)
        assertTrue("halter não está sobre o quadril", points[1].near.hand.y > points[1].hip.y)
        assertEquals(20.0, top.neck, 0.0)
    }

    // ---- B3, lote 3 (ADR-0005 14.17) ----

    private val lot3 = listOf("supino_inclinado_halteres", "desenvolvimento_sentado_halteres", "agachamento_goblet_kettlebell")

    @Test
    fun `lote 3 - os tres depois do lote 2, com nome, vista, os dois lados e tres passos`() {
        assertEquals(lot3, GuideCatalog.entries.drop(13).take(3).map { it.key })
        val names = mapOf(
            "supino_inclinado_halteres" to "Supino inclinado com halteres",
            "desenvolvimento_sentado_halteres" to "Desenvolvimento sentado com halteres",
            "agachamento_goblet_kettlebell" to "Agachamento goblet com kettlebell",
        )
        for (key in lot3) {
            val e = entry(key)
            assertEquals(names[key], e.name)
            assertEquals("$key: vista", View.SIDE, e.view)
            assertEquals("$key: passos", 3, e.steps.size)
            assertEquals("$key: os dois lados", true, e.bilateral)
            assertEquals("$key: volta à posição inicial", e.steps.first().pose, e.steps.last().pose)
        }
    }

    /** Critério 4: só o que a ficha move muda. No goblet os pés ficam presos: os ângulos das pernas mudam com o quadril. */
    @Test
    fun `lote 3 - so o que a ficha move muda entre os passos`() {
        val arms = setOf("NEAR shoulder", "FAR shoulder", "NEAR elbow", "FAR elbow")
        assertEquals(arms, changed("supino_inclinado_halteres"))
        assertEquals(arms, changed("desenvolvimento_sentado_halteres"))
        val legs = setOf("NEAR hip", "FAR hip", "NEAR knee", "FAR knee", "NEAR ankle", "FAR ankle")
        assertEquals(setOf("hip", "trunk") + legs, changed("agachamento_goblet_kettlebell"))
    }

    @Test
    fun `supino inclinado - no banco inclinado, em cima bracos na vertical, embaixo antebraco vertical ao lado do alto do peito`() {
        val e = entry("supino_inclinado_halteres")
        e.steps.forEach {
            assertEquals(setOf(Support.SEATED_ON_INCLINE_BENCH, Support.FEET_ON_FLOOR), it.pose.supports)
            assertEquals(-60.0, it.pose.trunk, 0.0)
        }
        val up = PoseGeometry.points(e.steps[0].pose)
        assertTrue("braços na vertical", kotlin.math.abs(up.near.hand.x - up.shoulder.x) < 0.03)
        assertTrue("sem travar os cotovelos", e.steps[0].pose.near.elbow in 1.0..10.0)
        val down = PoseGeometry.points(e.steps[1].pose)
        assertEquals("antebraço vertical", down.near.elbow.x, down.near.hand.x, 1e-6)
        assertTrue("punho acima do cotovelo", down.near.hand.y > down.near.elbow.y)
        assertTrue("halter longe do alto do peito", down.near.hand.distanceTo(down.shoulder) < 0.2)
        val bench = e.steps[1].pose.props.filterIsInstance<Prop.InclineBench>().single()
        assertTrue("cotovelo dentro do assento", down.near.elbow.y > bench.seatTop)
    }

    @Test
    fun `desenvolvimento - embaixo halteres na altura dos ombros com o cotovelo embaixo, em cima acima da cabeca`() {
        val e = entry("desenvolvimento_sentado_halteres")
        e.steps.forEach { assertTrue(Support.SEATED_ON_INCLINE_BENCH in it.pose.supports) }
        val down = PoseGeometry.points(e.steps[0].pose)
        assertTrue("halter fora da altura do ombro", kotlin.math.abs(down.near.hand.y - down.shoulder.y) < 0.06)
        assertTrue("cotovelo não está abaixo da mão", down.near.elbow.y < down.near.hand.y)
        assertTrue("antebraço longe da vertical", kotlin.math.abs(down.near.hand.x - down.near.elbow.x) < 0.04)
        val up = PoseGeometry.points(e.steps[1].pose)
        assertTrue("halter abaixo do alto da cabeça", up.near.hand.y > up.headCenter.y + Skeleton.HEAD_HALF_HEIGHT)
        assertTrue("sem travar os cotovelos", e.steps[1].pose.near.elbow in 1.0..10.0)
        assertEquals(0.0, e.steps[0].pose.neck, 0.0)
    }

    @Test
    fun `goblet - pes parados, kettlebell junto ao peito em todos os passos e embaixo a coxa quase na horizontal`() {
        val e = entry("agachamento_goblet_kettlebell")
        val points = e.steps.map { PoseGeometry.points(it.pose) }
        assertEquals("pés parados", 1, points.map { Math.round(it.near.ankle.x * 1e6) to Math.round(it.near.toe.x * 1e6) }.toSet().size)
        for (step in e.steps) {
            val contact = PoseCheck.contacts(step.pose).single()
            assertEquals("kettlebell", contact.name)
            assertTrue("kettlebell atrás do peito", contact.inFront)
            assertEquals("kettlebell junto ao peito", 0.0, contact.gap, 0.001)
        }
        val bottom = points[1]
        val drop = bottom.hip.y - bottom.near.knee.y
        assertTrue("coxa longe da horizontal ($drop)", drop in 0.0..0.08)
        assertTrue("joelho não foi à frente", bottom.near.knee.x > bottom.near.ankle.x)
        assertTrue("quadril não foi para trás", bottom.hip.x < points[0].hip.x)
    }

    // ---- B3, lote 4 (ADR-0005 14.17) ----

    private val lot4 = listOf("elevacao_joelhos_pendurado_espaldar", "panturrilha_unilateral_halter", "roda_abdominal")

    @Test
    fun `lote 4 - os tres depois do lote 3, com nome, vista, lados e tres passos`() {
        assertEquals(lot4, GuideCatalog.entries.drop(16).take(3).map { it.key })
        val names = mapOf(
            "elevacao_joelhos_pendurado_espaldar" to "Elevação de joelhos pendurado na espaldar",
            "panturrilha_unilateral_halter" to "Panturrilha unilateral com halter",
            "roda_abdominal" to "Roda abdominal",
        )
        for (key in lot4) {
            val e = entry(key)
            assertEquals(names[key], e.name)
            assertEquals("$key: vista", View.SIDE, e.view)
            assertEquals("$key: passos", 3, e.steps.size)
            assertEquals("$key: volta à posição inicial", e.steps.first().pose, e.steps.last().pose)
        }
        assertEquals(true, entry("elevacao_joelhos_pendurado_espaldar").bilateral)
        assertEquals(false, entry("panturrilha_unilateral_halter").bilateral)
        assertEquals(true, entry("roda_abdominal").bilateral)
    }

    /**
     * Critério 4: só o que a ficha move muda. Na panturrilha a ponta do pé fica presa no chão e só o tornozelo se
     * move: o corpo sobe (o quadril muda de lugar) e o braço de trás acompanha para a mão ficar na barra. Na roda,
     * ombros e quadril se movem com os joelhos presos: o joelho dobra o que a coxa inclina.
     */
    @Test
    fun `lote 4 - so o que a ficha move muda entre os passos`() {
        assertEquals(setOf("NEAR hip", "FAR hip", "NEAR knee", "FAR knee"), changed("elevacao_joelhos_pendurado_espaldar"))
        assertEquals(setOf("hip", "NEAR ankle", "FAR shoulder", "FAR elbow"), changed("panturrilha_unilateral_halter"))
        assertEquals(
            setOf("hip", "trunk", "NEAR shoulder", "FAR shoulder", "NEAR hip", "FAR hip", "NEAR knee", "FAR knee"),
            changed("roda_abdominal"),
        )
    }

    @Test
    fun `elevacao de joelhos - pes no ar, bracos estendidos e em cima coxa na altura do quadril`() {
        val e = entry("elevacao_joelhos_pendurado_espaldar")
        val points = e.steps.map { PoseGeometry.points(it.pose) }
        for (p in points) {
            val sole = PoseGeometry.sole(p.near.ankle, p.near.toe, p.near.toe)
            assertTrue("pé no chão (sola y=${sole.y})", sole.y > 0.02 && p.near.heel.y > 0.02)
        }
        e.steps.forEach { assertEquals(0.0, it.pose.near.elbow, 0.0) }
        val up = points[1]
        assertEquals("coxa na altura do quadril", up.hip.y, up.near.knee.y, 1e-6)
        assertEquals("perna na vertical", up.near.knee.x, up.near.ankle.x, 1e-6)
        assertTrue("joelho para a frente", up.near.knee.x > up.hip.x)
    }

    @Test
    fun `O2 - elevacao de joelhos - pe neutro e a folga da sola ao chao e pelo menos a altura do pe`() {
        val e = entry("elevacao_joelhos_pendurado_espaldar")
        for ((i, step) in e.steps.withIndex()) {
            assertEquals("passo ${i + 1}: tornozelo neutro", 0.0, step.pose.near.ankle, 0.0)
            assertEquals("passo ${i + 1}: tornozelo neutro", 0.0, step.pose.far.ankle, 0.0)
            val p = PoseGeometry.points(step.pose)
            for (side in listOf(p.near, p.far)) {
                val lowest = minOf(
                    PoseGeometry.sole(side.ankle, side.toe, side.toe).y,
                    PoseGeometry.sole(side.ankle, side.toe, side.heel).y,
                    side.toe.y,
                    side.heel.y,
                )
                assertTrue("passo ${i + 1}: folga $lowest < altura do pé ${Skeleton.ANKLE_HEIGHT}", lowest >= Skeleton.ANKLE_HEIGHT)
            }
        }
        assertTrue("PoseCheck sem aviso: ${e.steps.map { PoseCheck.problems(it.pose, e.bilateral) }}", e.steps.all { PoseCheck.problems(it.pose, e.bilateral).isEmpty() })
    }

    @Test
    fun `panturrilha - ponta do pe presa no chao, em cima o calcanhar alto, joelho parado e o corpo sobe`() {
        val e = entry("panturrilha_unilateral_halter")
        val points = e.steps.map { PoseGeometry.points(it.pose) }
        val soles = points.map { PoseGeometry.sole(it.near.ankle, it.near.toe, it.near.toe) }
        soles.forEach { assertEquals("sola da ponta no chão", 0.0, it.y, 1e-9) }
        assertEquals("ponta presa no mesmo lugar", soles[0].x, soles[1].x, 1e-9)
        val heel = PoseGeometry.sole(points[1].near.ankle, points[1].near.toe, points[1].near.heel)
        assertTrue("calcanhar baixo em cima (${heel.y})", heel.y > 0.05)
        val flat = PoseGeometry.sole(points[0].near.ankle, points[0].near.toe, points[0].near.heel)
        assertEquals("embaixo o pé deitado", 0.0, flat.y, 1e-9)
        assertTrue("o corpo não subiu", points[1].hip.y > points[0].hip.y + 0.03)
        e.steps.forEach {
            assertEquals(5.0, it.pose.near.knee, 0.0)
            assertEquals(0.0, it.pose.trunk, 0.0)
        }
    }

    @Test
    fun `roda abdominal - joelhos presos, a roda no chao, embaixo dos ombros no inicio e a frente no fim`() {
        val e = entry("roda_abdominal")
        val points = e.steps.map { PoseGeometry.points(it.pose) }
        assertEquals("joelhos parados", 1, points.map { Math.round(it.near.knee.x * 1e6) to Math.round(it.near.knee.y * 1e6) }.toSet().size)
        points.forEach { assertEquals("roda no chão", Skeleton.WHEEL_RADIUS, it.near.hand.y, 1e-9) }
        assertEquals("roda abaixo dos ombros", points[0].shoulder.x, points[0].near.hand.x, 1e-6)
        assertTrue("roda não foi à frente", points[1].near.hand.x > points[0].near.hand.x + 0.2)
        e.steps.forEach {
            assertEquals(0.0, it.pose.near.elbow, 0.0)
            assertTrue("barriga afundada (quadril ${it.pose.near.hip})", it.pose.near.hip >= 0.0)
        }
    }

    // ---- B3, lote 5 (ADR-0005 14.17) ----

    private val lot5 = listOf("flexora_sentada", "puxada_frontal", "remada_baixa_sentada")

    @Test
    fun `lote 5 - os tres depois do lote 4, com nome, vista, os dois lados e tres passos`() {
        assertEquals(lot5, GuideCatalog.entries.drop(19).take(3).map { it.key })
        val names = mapOf(
            "flexora_sentada" to "Flexora sentada",
            "puxada_frontal" to "Puxada frontal",
            "remada_baixa_sentada" to "Remada baixa sentada",
        )
        for (key in lot5) {
            val e = entry(key)
            assertEquals(names[key], e.name)
            assertEquals("$key: vista", View.SIDE, e.view)
            assertEquals("$key: passos", 3, e.steps.size)
            assertEquals("$key: os dois lados", true, e.bilateral)
            assertEquals("$key: volta à posição inicial", e.steps.first().pose, e.steps.last().pose)
        }
    }

    @Test
    fun `lote 5 - so o que a ficha move muda entre os passos`() {
        assertEquals(setOf("NEAR knee", "FAR knee"), changed("flexora_sentada"))
        val arms = setOf("NEAR shoulder", "FAR shoulder", "NEAR elbow", "FAR elbow")
        assertEquals(arms, changed("puxada_frontal"))
        assertEquals(arms, changed("remada_baixa_sentada"))
    }

    @Test
    fun `flexora - rolo atras da perna (14_19 O2), joelho no eixo e o rolo vai para baixo do assento`() {
        val e = entry("flexora_sentada")
        val chair = e.steps[0].pose.props.filterIsInstance<Prop.MachineChair>().single()
        assertEquals(RollerSide.BACK, chair.pad)
        assertTrue("rolo das coxas", chair.thighPad)
        for (step in e.steps) {
            val p = PoseGeometry.points(step.pose)
            assertTrue("joelho fora do eixo", p.near.knee.distanceTo(chair.pivot!!) < 1e-6)
            val roller = PoseCheck.contacts(step.pose).single { it.name == "rolo" }
            assertFalse("rolo na frente da perna", roller.inFront)
            assertFalse(roller.wantFront)
            assertEquals("rolo tangente", 0.0, roller.gap, 1e-3)
        }
        assertTrue("pernas estendidas no início", e.steps[0].pose.near.knee <= 10.0)
        val bent = PoseGeometry.points(e.steps[1].pose)
        assertTrue("tornozelo não foi para baixo do assento", bent.near.ankle.x < chair.seatFront && bent.near.ankle.y < chair.seatTop)
        // A extensora continua com o rolo na frente.
        val extension = entry("cadeira_extensora").steps[0].pose
        assertEquals(RollerSide.FRONT, extension.props.filterIsInstance<Prop.MachineChair>().single().pad)
        assertTrue(PoseCheck.contacts(extension).single().inFront)
    }

    @Test
    fun `puxada - bracos para cima no inicio, a barra no queixo a frente do rosto, cotovelos para baixo`() {
        val e = entry("puxada_frontal")
        val cable = e.steps[0].pose.props.filterIsInstance<Prop.Cable>().single()
        assertEquals(CableGrip.BAR, cable.grip)
        val up = PoseGeometry.points(e.steps[0].pose)
        assertTrue("barra abaixo da cabeça", up.near.hand.y > up.headCenter.y + Skeleton.HEAD_HALF_HEIGHT)
        assertEquals("o cabo desce reto da polia", cable.pulley.x, up.near.hand.x, 1e-9)
        assertEquals(0.0, e.steps[0].pose.near.elbow, 1e-6)
        val down = PoseGeometry.points(e.steps[1].pose)
        assertTrue("barra fora da altura do queixo", down.near.hand.y < down.headCenter.y && down.near.hand.y > down.shoulder.y)
        assertTrue("barra não está à frente do rosto", down.near.hand.x > down.headCenter.x + Skeleton.HEAD_HALF_WIDTH)
        assertTrue("cotovelo não aponta para baixo", down.near.elbow.y < down.near.hand.y)
        e.steps.forEach { assertEquals(-15.0, it.pose.trunk, 0.0) }
    }

    @Test
    fun `remada baixa - pes na plataforma, joelhos levemente dobrados, puxador na barriga e cotovelos para tras`() {
        val e = entry("remada_baixa_sentada")
        val cable = e.steps[0].pose.props.filterIsInstance<Prop.Cable>().single()
        assertEquals(CableGrip.HANDLE, cable.grip)
        val knee = e.steps[0].pose.near.knee
        assertTrue("joelhos levemente dobrados: $knee", knee in 15.0..30.0)
        val out = PoseGeometry.points(e.steps[0].pose)
        // Estendido: a mão na linha do ombro à polia.
        val a = out.near.hand - out.shoulder
        val b = cable.pulley - out.shoulder
        assertEquals("braço na linha do cabo", 0.0, a.x * b.y - a.y * b.x, 1e-9)
        val pulled = PoseGeometry.points(e.steps[1].pose)
        assertTrue("cotovelo não foi para trás", pulled.near.elbow.x < pulled.shoulder.x)
        val belly = pulled.near.hand.y - pulled.hip.y
        assertTrue("puxador fora da barriga ($belly)", belly in 0.0..0.15)
        e.steps.forEach { assertEquals(0.0, it.pose.trunk, 0.0) }
    }

    // ---- B3, lote 6 (ADR-0005 14.17) ----

    @Test
    fun `as 24 chaves publicadas, presas - chave publicada nao muda`() {
        assertEquals(
            listOf(
                "supino_reto_halteres", "levantamento_terra_romeno_halteres", "elevacao_lateral", "cadeira_extensora",
                "rosca_direta", "rosca_martelo", "rosca_alternada",
                "supino_halteres_pegada_neutra", "triceps_testa_halteres", "triceps_frances_halter",
                "remada_unilateral_banco", "agachamento_bulgaro_halteres", "elevacao_quadril_halter_banco",
                "supino_inclinado_halteres", "desenvolvimento_sentado_halteres", "agachamento_goblet_kettlebell",
                "elevacao_joelhos_pendurado_espaldar", "panturrilha_unilateral_halter", "roda_abdominal",
                "flexora_sentada", "puxada_frontal", "remada_baixa_sentada",
                "crucifixo_invertido_halteres", "abdutora",
            ),
            GuideCatalog.entries.map { it.key },
        )
    }

    @Test
    fun `lote 6 - nome, vista, os dois lados e tres passos`() {
        val names = mapOf("crucifixo_invertido_halteres" to "Crucifixo invertido com halteres", "abdutora" to "Abdutora")
        // 14.32: o crucifixo invertido de lado (alternativa A); a abdutora de frente.
        val views = mapOf("crucifixo_invertido_halteres" to View.SIDE, "abdutora" to View.FRONT)
        for ((key, name) in names) {
            val e = entry(key)
            assertEquals(name, e.name)
            assertEquals("$key: vista", views[key], e.view)
            assertEquals("$key: passos", 3, e.steps.size)
            assertEquals(true, e.bilateral)
            assertEquals("$key: volta à posição inicial", e.steps.first().pose, e.steps.last().pose)
            e.steps.forEach { assertEquals(views[key], it.pose.view) }
        }
        assertEquals(
            setOf("NEAR upperArmDepth", "FAR upperArmDepth", "NEAR forearmDepth", "FAR forearmDepth"),
            changed("crucifixo_invertido_halteres"),
        )
        assertEquals(setOf("NEAR thighDepth", "FAR thighDepth"), changed("abdutora"))
    }

    @Test
    fun `crucifixo invertido de lado - dobra do terra, bracos na vertical e depois abertos de ponta, a mesma dobra (14_32)`() {
        val e = entry("crucifixo_invertido_halteres")
        val rdl = entry("levantamento_terra_romeno_halteres").steps[2].pose
        for (step in e.steps) {
            // A dobra no quadril do terra romeno embaixo: o mesmo quadril, tronco, coxa e joelho.
            assertEquals(rdl.hip, step.pose.hip)
            assertEquals(rdl.trunk, step.pose.trunk, 0.0)
            assertEquals(rdl.near.hip, step.pose.near.hip, 0.0)
            assertEquals(rdl.near.knee, step.pose.near.knee, 0.0)
            assertEquals(0.0, step.pose.neck, 0.0)
            assertEquals("a mesma dobra nos cotovelos", -8.0, step.pose.near.forearmDepth - step.pose.near.upperArmDepth, 0.0)
            assertEquals(0.0, step.pose.trunkDepth, 0.0)
            Side.entries.forEach { assertEquals(0.0, step.pose.limbs(it).thighDepth, 0.0) }
        }
        assertEquals(List(3) { DumbbellGrip.SIDE_ON }, grips("crucifixo_invertido_halteres", Side.NEAR))
        val down = PoseGeometry.points(e.steps[0].pose)
        assertEquals("braço na vertical", down.shoulder.x, down.near.elbow.x, 1e-9)
        assertTrue(down.near.hand.y < down.near.elbow.y)
        // Abertos até a altura dos ombros: o braço de ponta vira a junta, e a mão fica junto do ombro.
        val up = PoseGeometry.points(e.steps[1].pose)
        assertTrue(PoseGeometry.appearsAsJoint(up.near.shoulder.distanceTo(up.near.elbow), Segment.UPPER_ARM, View.SIDE))
        assertTrue("mão longe do ombro", up.near.hand.distanceTo(up.shoulder) < 0.05)
    }

    @Test
    fun `abdutora - coxas de ponta juntas, abertas para os lados, almofadas do lado de fora e pes nos apoios`() {
        val e = entry("abdutora")
        val together = PoseGeometry.points(e.steps[0].pose)
        val open = PoseGeometry.points(e.steps[1].pose)
        val thighTogether = together.near.hip.distanceTo(together.near.knee)
        assertTrue("coxa juntas não aparece de ponta", PoseGeometry.appearsAsJoint(thighTogether, Segment.THIGH, View.FRONT))
        assertTrue("pernas não abriram", open.near.knee.x - open.far.knee.x > together.near.knee.x - together.far.knee.x + 0.2)
        assertEquals("coxa na horizontal", open.near.hip.y, open.near.knee.y, 1e-9)
        for (step in e.steps) {
            val pads = PoseCheck.contacts(step.pose).filter { it.name.startsWith("almofada") }
            assertEquals(2, pads.size)
            pads.forEach {
                assertTrue("$it por dentro", it.inFront)
                assertEquals("$it longe do joelho", 0.0, it.gap, 0.002)
            }
            assertTrue(Support.SEATED_ON_FRONT_MACHINE in step.pose.supports && Support.FEET_ON_FOOTRESTS in step.pose.supports)
        }
        // A abertura de 40 graus, dentro dos limites de abertura do quadril de frente.
        assertEquals(50.0, e.steps[1].pose.near.thighDepth, 0.0)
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
            assertTrue("joelho fora do eixo", p.near.knee.distanceTo(chair.pivot!!) < 1e-6)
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
