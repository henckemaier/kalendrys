package com.kalendrys.app.domain.guide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pose impossível (ADR-0005 13.5): toda pose do catálogo passa; cada tipo de pose que um corpo não faz é
 * pego. Não pega pose errada para o exercício (isso é a ficha).
 */
class PoseCheckTest {

    /** De pé, reto, pés no chão: a base válida que cada teste estraga num ponto. */
    private val standing = Pose(
        hip = Point(0.6, Skeleton.ANKLE_HEIGHT + Skeleton.SHIN + Skeleton.THIGH),
        trunk = 0.0,
        near = Limbs(0.0, 0.0, 0.0, 0.0, 0.0),
        supports = setOf(Support.FEET_ON_FLOOR),
    )

    private fun assertProblem(pose: Pose, fragment: String, bilateral: Boolean = false) {
        val problems = PoseCheck.problems(pose, bilateral)
        assertTrue("esperava '$fragment' em $problems", problems.any { fragment in it })
    }

    @Test
    fun `a base de pe passa`() = assertEquals(emptyList<String>(), PoseCheck.problems(standing, bilateral = true))

    @Test
    fun `toda pose do catalogo passa`() {
        for (entry in GuideCatalog.entries) {
            entry.steps.forEachIndexed { i, step ->
                assertEquals("${entry.key} passo ${i + 1}", emptyList<String>(), PoseCheck.problems(step.pose, entry.bilateral))
            }
        }
    }

    @Test
    fun `articulacao fora da faixa`() {
        assertProblem(standing.copy(near = standing.near.copy(elbow = -10.0)), "cotovelo")
        assertProblem(standing.copy(far = standing.near.copy(knee = 170.0)), "joelho")
        assertProblem(standing.copy(near = standing.near.copy(shoulder = -90.0)), "ombro")
        assertProblem(standing.copy(near = standing.near.copy(hip = 150.0)), "quadril")
        assertProblem(standing.copy(near = standing.near.copy(ankle = 60.0)), "tornozelo")
        assertProblem(standing.copy(neck = 80.0), "pescoço")
        assertProblem(standing.copy(trunk = 140.0), "tronco")
    }

    @Test
    fun `de frente a tabela e outra - abertura do quadril e do ombro e joelho quase reto`() {
        val front = standing.copy(view = View.FRONT)
        assertEquals(emptyList<String>(), PoseCheck.problems(front, bilateral = true))
        // Aberturas que de lado seriam flexões normais, de frente vão além do corpo.
        assertProblem(front.copy(near = front.near.copy(hip = 90.0), far = front.near.copy(hip = 90.0), supports = emptySet()), "quadril")
        assertProblem(front.copy(near = front.near.copy(knee = 60.0), supports = emptySet()), "joelho")
        assertProblem(front.copy(near = front.near.copy(shoulder = -40.0)), "ombro")
        // A geometria de frente não inclina tronco nem pescoço: só zero.
        assertProblem(front.copy(trunk = 10.0), "tronco")
        assertProblem(front.copy(neck = 10.0), "pescoço")
        // De lado as mesmas flexões são aceitas.
        assertTrue(PoseCheck.problems(standing.copy(near = standing.near.copy(hip = 90.0), supports = emptySet())).none { "quadril" in it && "fora de" in it })
    }

    @Test
    fun `ponto abaixo do chao`() {
        assertProblem(standing.copy(hip = Point(0.6, 0.3), supports = emptySet()), "abaixo do chão")
    }

    @Test
    fun `ponto fora do quadro`() {
        assertProblem(standing.copy(hip = Point(Skeleton.FRAME_WIDTH - 0.01, standing.hip.y), supports = emptySet()), "fora do quadro")
        assertProblem(standing.copy(hip = Point(0.6, 0.9), supports = emptySet()), "fora do quadro")
    }

    @Test
    fun `pe declarado no chao fora do chao`() {
        assertProblem(standing.copy(hip = Point(0.6, standing.hip.y + 0.1)), "fora do chão")
        // Ponta do pé levantada (pé apontando para cima) com o tornozelo no chão.
        assertProblem(standing.copy(near = standing.near.copy(ankle = 30.0)), "pé fora do chão")
    }

    @Test
    fun `costas declaradas no banco fora do tampo`() {
        val bench = Prop.FlatBench(left = 0.3, right = 0.9, top = 0.27)
        val lying = Pose(
            hip = Point(0.8, bench.top + Skeleton.BACK_OFFSET),
            trunk = -90.0,
            near = Limbs(90.0, 0.0, -5.0, 85.0, 0.0),
            supports = setOf(Support.BACK_ON_BENCH),
            props = listOf(bench),
        )
        assertEquals(emptyList<String>(), PoseCheck.problems(lying))
        assertProblem(lying.copy(hip = Point(0.8, 0.45)), "fora do tampo")
        assertProblem(lying.copy(props = listOf(bench.copy(left = 0.6))), "fora do comprimento")
        assertProblem(lying.copy(props = emptyList()), "sem banco")
    }

    @Test
    fun `sem equilibrio - so com os pes no chao, o centro de massa sai dos pes`() {
        // Tronco na horizontal com as pernas na vertical: a cabeça e o tronco vão muito além da ponta dos pés.
        val bent = standing.near.copy(shoulder = 90.0, hip = 90.0)
        val leaning = standing.copy(trunk = 90.0, near = bent, far = bent)
        assertProblem(leaning, "sem equilíbrio")
        // Com outro apoio declarado (o banco), o equilíbrio não se aplica (14.1).
        val bench = Prop.FlatBench(left = 0.1, right = 1.3, top = 0.02)
        assertTrue(
            PoseCheck.problems(leaning.copy(supports = setOf(Support.FEET_ON_FLOOR, Support.BACK_ON_BENCH), props = listOf(bench)))
                .none { "equilíbrio" in it },
        )
    }

    @Test
    fun `travessia - tronco no banco alem do contato e pego, braco passando ao lado do banco nao`() {
        val bench = Prop.FlatBench(left = 0.3, right = 0.9, top = 0.27)
        val lying = Pose(
            hip = Point(0.8, bench.top + Skeleton.BACK_OFFSET),
            trunk = -90.0,
            near = Limbs(90.0, 0.0, -5.0, 85.0, 0.0),
            supports = setOf(Support.BACK_ON_BENCH),
            props = listOf(bench),
        )
        // Afundado no banco (dentro da folga do "no tampo", mas a forma do tronco entra nele).
        assertProblem(lying.copy(hip = Point(0.8, bench.top + Skeleton.BACK_OFFSET - 0.02), supports = emptySet()), "tronco atravessa o banco")
        // O cotovelo bem abaixo do tampo: o braço passa ao lado do banco, a camada do desenho resolve.
        val elbowLow = lying.copy(near = lying.near.copy(shoulder = -40.0, elbow = 130.0))
        assertTrue(PoseCheck.problems(elbowLow).none { "atravessa" in it })
        // Perna atravessando o banco.
        assertProblem(
            lying.copy(near = lying.near.copy(hip = -30.0, knee = 0.0), props = listOf(bench.copy(right = 1.2))),
            "coxa atravessa o banco",
        )
    }

    @Test
    fun `sentado no banco - quadril no tampo, dentro do comprimento, com banco`() {
        val seated = GuideCatalog.find("triceps_frances_halter")!!.steps[0].pose
        val bench = seated.props.filterIsInstance<Prop.FlatBench>().single()
        assertEquals(emptyList<String>(), PoseCheck.problems(seated, bilateral = true))
        // Quadril acima do tampo.
        assertProblem(seated.copy(hip = seated.hip + Point(0.0, 0.05)), "sentado: quadril fora do tampo do banco")
        // Afundado no tampo: fora do tampo e atravessando o banco.
        val sunk = seated.copy(hip = seated.hip - Point(0.0, 0.04), supports = setOf(Support.SEATED_ON_BENCH))
        assertProblem(sunk, "sentado: quadril fora do tampo do banco")
        assertProblem(sunk, "atravessa o banco")
        // O banco não chega ao quadril.
        assertProblem(seated.copy(props = listOf(bench.copy(right = seated.hip.x - 0.1))), "sentado: quadril fora do comprimento do banco")
        assertProblem(seated.copy(props = listOf(bench.copy(left = seated.hip.x + 0.01))), "sentado: quadril fora do comprimento do banco")
        assertProblem(seated.copy(props = emptyList()), "sentado no banco sem banco")
        // Sentado não é só com os pés: o equilíbrio não se aplica.
        val leaning = seated.copy(trunk = 30.0)
        assertTrue(PoseCheck.problems(leaning).none { "equilíbrio" in it })
    }

    @Test
    fun `um pe so no chao - so o pe da frente e conferido`() {
        val row = GuideCatalog.find("remada_unilateral_banco")!!.steps[0].pose
        assertEquals(emptyList<String>(), PoseCheck.problems(row))
        assertProblem(row.copy(near = row.near.copy(ankle = 25.0)), "NEAR pé fora do chão")
        assertProblem(row.copy(near = row.near.copy(knee = row.near.knee + 30.0)), "NEAR tornozelo fora do chão")
    }

    @Test
    fun `joelho e mao no banco - joelho, perna e mao no tampo, dentro do comprimento`() {
        val row = GuideCatalog.find("remada_unilateral_banco")!!.steps[0].pose
        val bench = row.props.filterIsInstance<Prop.FlatBench>().single()
        assertProblem(row.copy(far = row.far.copy(elbow = 70.0)), "FAR mão fora do tampo do banco")
        assertProblem(row.copy(props = listOf(bench.copy(right = 0.9), Prop.Dumbbell(Side.NEAR))), "FAR mão fora do comprimento do banco")
        assertProblem(row.copy(far = row.far.copy(knee = 60.0)), "FAR tornozelo fora do tampo do banco")
        assertProblem(row.copy(props = listOf(bench.copy(top = 0.2), Prop.Dumbbell(Side.NEAR))), "FAR joelho fora do tampo do banco")
        assertProblem(row.copy(props = listOf(Prop.Dumbbell(Side.NEAR))), "joelho e mão no banco sem banco")
        // A perna da frente fica ao lado do banco (mais perto de quem vê) só com esse apoio declarado; sem ele, a
        // mesma perna atravessa o banco na projeção.
        assertTrue(PoseCheck.problems(row).none { "atravessa" in it })
        assertProblem(row.copy(supports = setOf(Support.NEAR_FOOT_ON_FLOOR)), "NEAR perna atravessa o banco")
    }

    @Test
    fun `pe no banco - peito do pe no tampo, ponta nao abaixo da tabua, e o pe no banco entra no equilibrio`() {
        val split = GuideCatalog.find("agachamento_bulgaro_halteres")!!.steps[1].pose
        val bench = split.props.filterIsInstance<Prop.FlatBench>().single()
        assertEquals(emptyList<String>(), PoseCheck.problems(split))
        assertProblem(split.copy(props = listOf(bench.copy(top = 0.2))), "FAR peito do pé fora do tampo do banco")
        assertProblem(split.copy(far = split.far.copy(ankle = 10.0)), "FAR ponta do pé abaixo da tábua")
        assertProblem(split.copy(props = listOf(bench.copy(right = 0.25))), "FAR tornozelo fora do comprimento do banco")
        assertProblem(split.copy(props = emptyList()), "pé no banco sem banco")
        // Equilíbrio: com o pé de trás no banco, a base vai dele ao pé da frente; só com o pé da frente, cai.
        assertProblem(split.copy(supports = setOf(Support.NEAR_FOOT_ON_FLOOR)), "sem equilíbrio")
        // Com mão ou joelho no banco não há equilíbrio a conferir.
        val row = GuideCatalog.find("remada_unilateral_banco")!!.steps[0].pose
        assertTrue(PoseCheck.problems(row.copy(trunk = 95.0)).none { "equilíbrio" in it })
    }

    @Test
    fun `costas na borda - tangente, na metade de cima e do lado das costas`() {
        val thrust = GuideCatalog.find("elevacao_quadril_halter_banco")!!.steps[0].pose
        val bench = thrust.props.filterIsInstance<Prop.FlatBench>().single()
        fun withBench(b: Prop.FlatBench) = thrust.copy(props = listOf(b, Prop.Dumbbell(Side.NEAR)))
        assertEquals(emptyList<String>(), PoseCheck.problems(thrust, bilateral = true))
        assertProblem(withBench(bench.copy(right = bench.right + 0.03)), "costas entram na borda")
        assertProblem(withBench(bench.copy(right = bench.right - 0.05)), "costas longe da borda")
        // A borda encostando perto do quadril: na metade de baixo das costas.
        val p = PoseGeometry.points(thrust)
        val up = (p.shoulder - p.hip) * (1.0 / Skeleton.TRUNK)
        val back = Point(-up.y, up.x)
        val low = p.hip + up * 0.06 + back * Skeleton.halfWidth(View.SIDE, Segment.TRUNK, 0.2)
        assertProblem(withBench(bench.copy(right = low.x, top = low.y, left = low.x - 0.18)), "abaixo da metade das costas")
        // A quina na frente do tronco, e não nas costas.
        val front = p.hip + up * 0.24 - back * Skeleton.halfWidth(View.SIDE, Segment.TRUNK, 0.8)
        assertProblem(withBench(bench.copy(right = front.x, top = front.y, left = front.x - 0.18)), "na frente do tronco")
        assertProblem(thrust.copy(props = listOf(Prop.Dumbbell(Side.NEAR))), "costas na borda sem banco")
    }

    @Test
    fun `sentado no banco inclinado - quadril no assento e costas no encosto, sem atravessar`() {
        val seated = GuideCatalog.find("supino_inclinado_halteres")!!.steps[0].pose
        val bench = seated.props.filterIsInstance<Prop.InclineBench>().single()
        assertEquals(emptyList<String>(), PoseCheck.problems(seated, bilateral = true))
        assertProblem(seated.copy(hip = seated.hip + Point(0.0, 0.05)), "quadril fora do assento do banco inclinado")
        assertProblem(seated.copy(trunk = -50.0), "costas fora do encosto do banco inclinado")
        assertProblem(seated.copy(trunk = -75.0), "atravessa o encosto do banco inclinado")
        val others = seated.props.filter { it !is Prop.InclineBench }
        assertProblem(seated.copy(props = others + bench.copy(seatFront = seated.hip.x - 0.01)), "fora do comprimento do assento do banco inclinado")
        assertProblem(seated.copy(props = others), "sentado no banco inclinado sem banco inclinado")
    }

    @Test
    fun `kettlebell junto ao peito - tangente, sem entrar e sem ficar longe`() {
        val bottom = GuideCatalog.find("agachamento_goblet_kettlebell")!!.steps[1].pose
        assertEquals(emptyList<String>(), PoseCheck.problems(bottom, bilateral = true))
        val bell = listOf(Prop.Kettlebell(Side.NEAR))
        // Braço estendido à frente: o kettlebell longe do peito.
        val forward = Limbs(90.0, 0.0, 0.0, 0.0, 0.0)
        assertProblem(standing.copy(near = forward, far = forward, props = bell), "kettlebell longe do peito")
        // Cotovelo todo dobrado junto ao ombro: o kettlebell entra no peito.
        val tucked = Limbs(0.0, 150.0, 0.0, 0.0, 0.0)
        assertProblem(standing.copy(near = tucked, far = tucked, props = bell), "kettlebell entra no peito")
        // O kettlebell no quadro.
        assertProblem(standing.copy(hip = Point(0.6, 0.15), props = bell, supports = emptySet()), "kettlebell abaixo do chão")
    }

    @Test
    fun `pendurado - as duas maos na barra de pendurar e as costas no espaldar, sem atravessar`() {
        val hang = GuideCatalog.find("elevacao_joelhos_pendurado_espaldar")!!.steps[0].pose
        val bars = hang.props.filterIsInstance<Prop.WallBars>().single()
        assertEquals(emptyList<String>(), PoseCheck.problems(hang, bilateral = true))
        assertProblem(hang.copy(near = hang.near.copy(elbow = 20.0)), "NEAR mão fora da barra de pendurar")
        assertProblem(hang.copy(props = emptyList()), "pendurado sem espaldar")
        assertProblem(hang.copy(props = emptyList()), "costas no espaldar sem espaldar")
        // As costas longe das barras, e as barras entrando nas costas.
        assertProblem(hang.copy(props = listOf(bars.copy(face = bars.face - 0.05))), "ombro fora do espaldar")
        assertProblem(hang.copy(props = listOf(bars.copy(face = bars.face + 0.05))), "atravessa o espaldar")
    }

    @Test
    fun `ponta de um pe so e mao no espaldar - a sola da ponta no chao, calcanhar nunca abaixo dele`() {
        val calf = GuideCatalog.find("panturrilha_unilateral_halter")!!
        val down = calf.steps[0].pose
        val up = calf.steps[1].pose
        assertEquals(emptyList<String>(), PoseCheck.problems(down))
        assertEquals(emptyList<String>(), PoseCheck.problems(up))
        assertProblem(up.copy(near = up.near.copy(ankle = 20.0)), "NEAR ponta do pé fora do chão")
        assertProblem(down.copy(hip = down.hip - Point(0.0, 0.03)), "NEAR calcanhar abaixo do chão")
        assertProblem(down.copy(far = down.far.copy(elbow = down.far.elbow + 40.0)), "FAR mão fora das barras do espaldar")
        assertProblem(down.copy(props = listOf(Prop.Dumbbell(Side.NEAR))), "mão no espaldar sem espaldar")
    }

    @Test
    fun `joelhos no chao e roda no chao`() {
        val wheel = GuideCatalog.find("roda_abdominal")!!.steps[0].pose
        assertEquals(emptyList<String>(), PoseCheck.problems(wheel, bilateral = true))
        val raised = wheel.copy(hip = wheel.hip + Point(0.0, 0.05))
        assertProblem(raised, "NEAR joelho fora do chão")
        assertProblem(raised, "roda fora do chão")
        val toe = wheel.near.copy(ankle = wheel.near.ankle + 20.0)
        assertProblem(wheel.copy(near = toe, far = toe), "ponta do pé fora do chão")
    }

    @Test
    fun `cabo - nao passa pela cabeca`() {
        val pulled = GuideCatalog.find("puxada_frontal")!!.steps[1].pose
        assertEquals(emptyList<String>(), PoseCheck.problems(pulled, bilateral = true))
        val p = PoseGeometry.points(pulled)
        val behind = pulled.props.map { if (it is Prop.Cable) it.copy(pulley = Point(p.headCenter.x - 0.25, p.headCenter.y)) else it }
        assertProblem(pulled.copy(props = behind), "cabo atravessa cabeça")
    }

    @Test
    fun `coluna do cabo - declarada fora do corpo, e a travessia a confere contra o corpo (14_28 A1)`() {
        for (key in listOf("puxada_frontal", "remada_baixa_sentada")) {
            GuideCatalog.find(key)!!.steps.forEach { step ->
                assertTrue("$key: ${PoseCheck.problems(step.pose)}", PoseCheck.problems(step.pose).none { "coluna" in it })
            }
        }
        // A coluna onde ficava (0,12 à frente da polia) passa pelas coxas da puxada.
        val pull = GuideCatalog.find("puxada_frontal")!!.steps[0].pose
        val old = pull.props.map { if (it is Prop.Cable) it.copy(column = it.pulley.x + 0.12) else it }
        assertProblem(pull.copy(props = old), "coxa atravessa a coluna do cabo")
        // Na remada baixa nada muda: a coluna 0,12 à frente da polia.
        val row = GuideCatalog.find("remada_baixa_sentada")!!.steps[0].pose.props.filterIsInstance<Prop.Cable>().single()
        assertEquals(row.pulley.x + 0.12, row.column, 1e-12)
    }

    @Test
    fun `rolo das coxas - preso a coluna na puxada e a armacao na flexora (14_28 A2)`() {
        val pull = GuideCatalog.find("puxada_frontal")!!.steps[0].pose
        val pullChair = pull.props.filterIsInstance<Prop.MachineChair>().single()
        val cable = pull.props.filterIsInstance<Prop.Cable>().single()
        val anchor = PoseGeometry.thighPadAnchor(PoseGeometry.points(pull), pullChair, cable)
        assertEquals("na coluna", cable.column, anchor.x, 1e-12)
        val curl = GuideCatalog.find("flexora_sentada")!!.steps[0].pose
        val curlChair = curl.props.filterIsInstance<Prop.MachineChair>().single()
        val frame = PoseGeometry.thighPadAnchor(PoseGeometry.points(curl), curlChair, null)
        assertTrue("fora da armação", frame.x in curlChair.seatBack..curlChair.seatFront)
        assertEquals(curlChair.seatTop - Skeleton.BENCH_THICKNESS, frame.y, 1e-12)
    }

    @Test
    fun `pes na plataforma - as solas na face dela`() {
        val row = GuideCatalog.find("remada_baixa_sentada")!!.steps[0].pose
        assertEquals(emptyList<String>(), PoseCheck.problems(row, bilateral = true))
        val chair = row.props.filterIsInstance<Prop.MachineChair>().single()
        val cable = row.props.filterIsInstance<Prop.Cable>().single()
        assertProblem(row.copy(props = listOf(chair.copy(footPlate = chair.footPlate!! + 0.05), cable)), "sola (ponta) fora da plataforma")
        assertProblem(row.copy(props = listOf(chair.copy(footPlate = null), cable)), "pés na plataforma sem plataforma")
    }

    @Test
    fun `sentado na maquina sem encosto nem eixo - so o quadril no assento`() {
        val pull = GuideCatalog.find("puxada_frontal")!!.steps[0].pose
        assertProblem(pull.copy(hip = pull.hip + Point(0.0, 0.05)), "quadril fora do assento")
        assertTrue(PoseCheck.problems(pull, bilateral = true).none { "encosto" in it || "eixo" in it })
    }

    @Test
    fun `halter de lado - quadro, chao e travessia com o tamanho dele (14_26)`() {
        val side = listOf(Prop.Dumbbell(Side.NEAR, grip = DumbbellGrip.SIDE_ON))
        // Braço para a frente na horizontal: a haste fica na vertical, uma anilha acima e outra abaixo da mão.
        val forward = standing.near.copy(shoulder = 90.0)
        val arm = standing.copy(near = forward, props = side)
        assertTrue(PoseCheck.problems(arm).none { "halter" in it })
        // Braço para cima, perto da beira direita do quadro: de ponta o halter cabe; de lado a haste fica na
        // horizontal e a anilha passa da beira.
        val up = standing.near.copy(shoulder = 180.0)
        val edge = standing.copy(hip = Point(Skeleton.FRAME_WIDTH - 0.07, standing.hip.y), near = up, supports = emptySet())
        assertTrue(PoseCheck.problems(edge.copy(props = listOf(Prop.Dumbbell(Side.NEAR)))).none { "halter" in it })
        assertProblem(edge.copy(props = side), "halter NEAR fora do quadro")
        // Braço caído com o quadril baixo: a anilha passa do chão.
        assertProblem(standing.copy(hip = Point(0.6, 0.07), props = side, supports = emptySet()), "halter NEAR abaixo do chão")
        // Um banco sob a mão: a anilha de baixo entra nele.
        val p = PoseGeometry.points(arm)
        val bench = Prop.FlatBench(left = p.near.hand.x - 0.1, right = p.near.hand.x + 0.1, top = p.near.hand.y - 0.04)
        assertProblem(arm.copy(props = side + bench), "halter NEAR atravessa o banco")
        // De ponta, o mesmo banco não é conferido (o que já estava aprovado não muda).
        assertTrue(PoseCheck.problems(arm.copy(props = listOf(Prop.Dumbbell(Side.NEAR), bench))).none { "halter NEAR atravessa" in it })
    }

    @Test
    fun `cadeira de frente - bacia no assento, encosto atras dos ombros e pes nos apoios`() {
        val seated = GuideCatalog.find("abdutora")!!.steps[1].pose
        val chair = seated.props.filterIsInstance<Prop.FrontMachineChair>().single()
        assertEquals(emptyList<String>(), PoseCheck.problems(seated, bilateral = true))
        assertProblem(seated.copy(hip = seated.hip + Point(0.0, 0.05)), "bacia fora do assento")
        assertProblem(seated.copy(props = listOf(chair.copy(backTop = 0.5))), "encosto abaixo dos ombros")
        assertProblem(seated.copy(props = listOf(chair.copy(footTop = chair.footTop + 0.05))), "NEAR pé fora do apoio")
        assertProblem(seated.copy(props = listOf(chair.copy(center = seated.hip.x + 0.3))), "quadril fora da largura do assento")
        assertProblem(seated.copy(props = emptyList()), "sentado na cadeira de frente sem cadeira")
        // De frente, só os apoios que existem de frente.
        assertProblem(seated.copy(supports = setOf(Support.BACK_ON_BENCH)), "vista de frente: apoio que só existe de lado")
    }

    @Test
    fun `sentado na maquina - quadril no assento, costas no encosto e joelho no eixo`() {
        val seated = GuideCatalog.find("cadeira_extensora")!!.steps[0].pose
        val chair = seated.props.filterIsInstance<Prop.MachineChair>().single()
        assertEquals(emptyList<String>(), PoseCheck.problems(seated, bilateral = true))
        assertProblem(seated.copy(hip = seated.hip + Point(0.0, 0.05)), "fora do assento")
        assertProblem(seated.copy(trunk = 10.0), "fora do encosto")
        assertProblem(seated.copy(props = listOf(chair.copy(pivot = chair.pivot!! + Point(0.08, 0.0)))), "fora do eixo")
        assertProblem(seated.copy(props = emptyList()), "sem máquina")
        // O tronco para trás atravessa o encosto.
        assertProblem(seated.copy(trunk = -30.0), "atravessa o encosto")
    }

    @Test
    fun `contato sem sobreposicao - rolo e halter rente ficam a frente da perna, tangentes, sem entrar (14_11)`() {
        // No catálogo: o rolo da extensora nos 3 passos e o halter do terra nos passos 2 e 3.
        val declared = GuideCatalog.entries.flatMap { e -> e.steps.flatMap { PoseCheck.contacts(it.pose) } }
        // Mais o kettlebell junto ao peito nos 3 passos do goblet (B3, lote 3), e no lote 5 o rolo da flexora (atrás
        // da perna, 14.19 O2) e o rolo das coxas da flexora e da puxada, em 3 passos cada.
        // Mais as duas almofadas da abdutora nos 3 passos (B3, lote 6).
        assertEquals("rolos, halteres rentes, kettlebell, rolos das coxas e almofadas", 3 + 2 * 2 + 3 + 3 + 3 + 3 + 2 * 3, declared.size)
        for (c in declared) {
            assertTrue("$c do lado errado", c.inFront == c.wantFront)
            assertTrue("$c fora do contato", c.gap >= -PoseCheck.CONTACT_OVERLAP && c.gap <= PoseCheck.CONTACT_GAP)
        }
        // O rolo é tangente exato: a meia-largura da perna naquele ponto mais o raio dele.
        for (c in declared.filter { it.name == "rolo" }) assertEquals(0.0, c.gap, 1e-3)

        val bottom = GuideCatalog.find("levantamento_terra_romeno_halteres")!!.steps[2].pose
        // O halter por cima do joelho, como no portão 2 (ombro a 54°): pego.
        assertProblem(bottom.copy(near = bottom.near.copy(shoulder = 54.0), far = bottom.far.copy(shoulder = 54.0)), "halter NEAR entra na perna")
        // Longe da perna: deixa de ser "rente".
        assertProblem(bottom.copy(near = bottom.near.copy(shoulder = 66.0), far = bottom.far.copy(shoulder = 66.0)), "halter NEAR longe da perna")
        // Sem a declaração de "rente", a mesma pose não tem contato a conferir.
        val free = bottom.copy(props = listOf(Prop.Dumbbell(Side.FAR), Prop.Dumbbell(Side.NEAR)))
        assertEquals(emptyList<PoseCheck.Contact>(), PoseCheck.contacts(free))
    }

    @Test
    fun `travessia - o rolo contra a perna (14_11)`() {
        val seated = GuideCatalog.find("cadeira_extensora")!!.steps[0].pose
        // Um lado só: a perna de trás menos dobrada passa por dentro do rolo, preso à perna da frente.
        val crossing = seated.copy(far = seated.near.copy(knee = 70.0))
        assertProblem(crossing, "FAR perna atravessa o rolo")
        assertTrue(PoseCheck.problems(seated, bilateral = true).none { "rolo" in it })
    }

    @Test
    fun `exercicio dos dois lados com lados diferentes`() {
        val different = standing.copy(far = standing.near.copy(shoulder = 30.0))
        assertProblem(different, "lados diferentes", bilateral = true)
        // Um lado só (unilateral) pode ter lados diferentes.
        assertTrue(PoseCheck.problems(different, bilateral = false).none { "lados diferentes" in it })
    }

    @Test
    fun `halter fora do quadro`() {
        val arm = standing.copy(near = standing.near.copy(shoulder = 180.0), props = listOf(Prop.Dumbbell(Side.NEAR)))
        assertProblem(arm.copy(hip = Point(0.6, 0.6), supports = emptySet()), "fora do quadro")
    }
}
