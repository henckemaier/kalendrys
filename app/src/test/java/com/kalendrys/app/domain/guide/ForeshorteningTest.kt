package com.kalendrys.app.domain.guide

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Encurtamento mínimo, só na vista de frente (ADR-0005 14.17): profundidade opcional no tronco e em cada segmento de
 * braço e de perna; comprimento aparente pelo cosseno, a largura igual; ordem do desenho pela profundidade; limites
 * de frente; equilíbrio e enquadramento com o comprimento aparente.
 */
class ForeshorteningTest {

    /** De pé, de frente, os braços um pouco abertos e a mesma dobra nos cotovelos: a base de cada teste. */
    private val standing = Pose(
        hip = Point(0.70, Skeleton.ANKLE_HEIGHT + Skeleton.SHIN + Skeleton.THIGH),
        trunk = 0.0,
        near = Limbs(shoulder = 15.0, elbow = 8.0, hip = 0.0, knee = 0.0, ankle = 0.0),
        supports = setOf(Support.FEET_ON_FLOOR),
        view = View.FRONT,
    )

    private fun rad(d: Double) = Math.toRadians(d)

    /** A geometria de frente de antes do encurtamento, escrita de novo aqui: a referência dos pontos de hoje. */
    private fun before(pose: Pose): BodyPoints {
        val shoulder = pose.hip + Point(0.0, Skeleton.TRUNK)
        val neckTop = shoulder + Point(0.0, Skeleton.NECK)
        val headCenter = neckTop + Point(0.0, Skeleton.HEAD_HALF_HEIGHT)
        fun side(l: Limbs, sign: Double): SidePoints {
            fun dir(a: Double) = Point(sign * sin(rad(a)), -cos(rad(a)))
            val sj = shoulder + Point(sign * Skeleton.SHOULDER_HALF_WIDTH, 0.0)
            val hj = pose.hip + Point(sign * Skeleton.HIP_HALF_WIDTH, 0.0)
            val elbow = sj + dir(l.shoulder) * Skeleton.UPPER_ARM
            val hand = elbow + dir(l.shoulder - l.elbow) * Skeleton.FOREARM
            val knee = hj + dir(l.hip) * Skeleton.THIGH
            val ankle = knee + dir(l.hip - l.knee) * Skeleton.SHIN
            val toe = ankle + Point(sign * Skeleton.FOOT_FRONT, 0.0)
            val heel = ankle - Point(sign * Skeleton.FOOT_FRONT * 0.4, 0.0)
            return SidePoints(sj, hj, elbow, hand, knee, ankle, toe, heel)
        }
        return BodyPoints(View.FRONT, pose.hip, shoulder, neckTop, headCenter, side(pose.near, 1.0), side(pose.far, -1.0))
    }

    @Test
    fun `com profundidade zero os pontos e a ordem sao identicos aos de hoje`() {
        // As poses de frente sem encurtamento (as do lote 6 o declaram e ficam de fora).
        val front = GuideCatalog.entries.filter { it.view == View.FRONT }.flatMap { e -> e.steps.map { it.pose } }
            .filter { pose -> pose.trunkDepth == 0.0 && Side.entries.none { pose.limbs(it).hasDepth } } + standing
        assertTrue(front.any { it == GuideCatalog.find("elevacao_lateral")!!.steps[1].pose })
        for (pose in front) {
            assertEquals("pontos", before(pose), PoseGeometry.points(pose))
            assertEquals("ordem", PoseGeometry.BodyPart.entries.toList(), PoseGeometry.frontOrder(pose))
        }
    }

    @Test
    fun `comprimento aparente e o comprimento vezes o cosseno, e a largura nao muda`() {
        val pose = standing.copy(
            trunkDepth = 60.0,
            near = standing.near.copy(upperArmDepth = 60.0, thighDepth = 30.0),
        )
        val p = PoseGeometry.points(pose)
        assertEquals("tronco", Skeleton.TRUNK * 0.5, p.shoulder.y - p.hip.y, 1e-12)
        assertEquals("braço", Skeleton.UPPER_ARM * 0.5, p.near.shoulder.distanceTo(p.near.elbow), 1e-12)
        assertEquals("coxa", Skeleton.THIGH * cos(rad(30.0)), p.near.hip.distanceTo(p.near.knee), 1e-12)
        // O outro lado, sem profundidade, não muda.
        assertEquals(Skeleton.UPPER_ARM, p.far.shoulder.distanceTo(p.far.elbow), 1e-12)
        // A largura é a da tabela, qualquer que seja a profundidade; abaixo dela o segmento aparece como a junta.
        val thighEdgeOn = Skeleton.THIGH * cos(rad(85.0))
        assertTrue(PoseGeometry.appearsAsJoint(thighEdgeOn, Segment.THIGH, View.FRONT))
        assertFalse(PoseGeometry.appearsAsJoint(Skeleton.THIGH, Segment.THIGH, View.FRONT))
    }

    @Test
    fun `ordem - o tronco inclinado para quem ve poe a cabeca na frente do tronco, e o mais perto por ultimo`() {
        val bent = standing.copy(trunkDepth = 60.0)
        val order = PoseGeometry.frontOrder(bent)
        assertTrue("cabeça atrás do tronco: $order", order.indexOf(PoseGeometry.BodyPart.HEAD) > order.indexOf(PoseGeometry.BodyPart.TRUNK))
        // O braço que aponta para quem vê vem depois do tronco e do outro braço.
        val reaching = standing.copy(near = standing.near.copy(upperArmDepth = 60.0, forearmDepth = 60.0))
        val o2 = PoseGeometry.frontOrder(reaching)
        assertEquals(PoseGeometry.BodyPart.NEAR_FOREARM, o2.last())
        assertTrue(o2.indexOf(PoseGeometry.BodyPart.NEAR_UPPER_ARM) > o2.indexOf(PoseGeometry.BodyPart.FAR_FOREARM))
        // Empate mantém a ordem de hoje: as pernas, sem profundidade, continuam no começo e na mesma ordem.
        assertEquals(PoseGeometry.BodyPart.entries.take(6), o2.take(6))
    }

    @Test
    fun `limites de frente - abertura no plano e flexao pela diferenca de profundidade`() {
        fun problems(pose: Pose) = PoseCheck.problems(pose.copy(supports = emptySet()))
        // Flexão do quadril pela profundidade (coxa e tronco): até 130.
        assertTrue(problems(standing.copy(near = standing.near.copy(thighDepth = 100.0, shinDepth = 100.0))).none { "quadril" in it })
        assertTrue(problems(standing.copy(near = standing.near.copy(thighDepth = 140.0, shinDepth = 140.0))).any { "quadril (profundidade)" in it })
        // Cotovelo pela profundidade: o antebraço não pode voltar para trás do braço.
        assertTrue(problems(standing.copy(near = standing.near.copy(upperArmDepth = 30.0, forearmDepth = 10.0))).any { "cotovelo (profundidade)" in it })
        // Joelho pela profundidade: a perna não pode ir mais para perto que a coxa.
        assertTrue(problems(standing.copy(near = standing.near.copy(thighDepth = 10.0, shinDepth = 40.0))).any { "joelho (profundidade)" in it })
        // A abertura que sobra no plano: a coxa para o lado (90 no plano) com 30 de profundidade abre 60, além de 45.
        assertTrue(problems(standing.copy(near = standing.near.copy(hip = 90.0, thighDepth = 30.0, shinDepth = 30.0))).any { "quadril aberto" in it })
        // A mesma coxa com 50 de profundidade abre 40: passa.
        assertTrue(problems(standing.copy(near = standing.near.copy(hip = 90.0, knee = 90.0, thighDepth = 50.0))).none { "quadril aberto" in it })
        // Passado o horizontal no plano, a abertura não volta pelo arco-seno (nota do Lince): o ombro em 181 é 181,
        // fora de 180; em -181, fora de -10; em 170, dentro. A coxa em 135 abre 135, não 45.
        val deep = standing.near.copy(upperArmDepth = 10.0, forearmDepth = 10.0)
        assertTrue(problems(standing.copy(near = deep.copy(shoulder = 181.0, elbow = 0.0))).any { "ombro aberto" in it })
        assertTrue(problems(standing.copy(near = deep.copy(shoulder = -181.0, elbow = 0.0))).any { "ombro aberto" in it })
        assertTrue(problems(standing.copy(near = standing.near.copy(shoulder = 170.0, elbow = 0.0, upperArmDepth = 0.001, forearmDepth = 0.001))).none { "ombro aberto" in it })
        assertTrue(problems(standing.copy(near = standing.near.copy(hip = 135.0, thighDepth = 0.001, shinDepth = 0.001))).any { "quadril aberto" in it })
        // O tronco inclinado para quem vê, pelos limites de lado.
        assertTrue(problems(standing.copy(trunkDepth = 120.0)).any { "tronco (profundidade)" in it })
        assertTrue(problems(standing.copy(trunkDepth = 60.0)).none { "tronco" in it })
    }

    @Test
    fun `de lado so os bracos tem profundidade, e so no crucifixo, e a regra pega o resto (14_32)`() {
        for (e in GuideCatalog.entries.filter { it.view == View.SIDE }) {
            for (step in e.steps) {
                assertEquals(e.key, 0.0, step.pose.trunkDepth, 0.0)
                for (s in Side.entries) {
                    val l = step.pose.limbs(s)
                    assertEquals(e.key, 0.0, l.thighDepth, 0.0)
                    assertEquals(e.key, 0.0, l.shinDepth, 0.0)
                    if (e.key != "crucifixo_invertido_halteres") assertFalse(e.key, l.hasDepth)
                }
            }
        }
        val side = standing.copy(view = View.SIDE, trunk = 0.0)
        assertTrue(PoseCheck.problems(side.copy(near = side.near.copy(thighDepth = 10.0))).any { "profundidade de perna na vista de lado" in it })
        assertTrue(PoseCheck.problems(side.copy(trunkDepth = 10.0)).any { "tronco com profundidade na vista de lado" in it })
        // Os braços de lado, contra os limites de abertura de frente.
        val open = side.copy(near = side.near.copy(upperArmDepth = 90.0, forearmDepth = 82.0))
        assertTrue(PoseCheck.problems(open).none { "aberto" in it || "abertura" in it })
        assertTrue(PoseCheck.problems(side.copy(near = side.near.copy(upperArmDepth = -30.0))).any { "braço aberto" in it })
        assertTrue(PoseCheck.problems(side.copy(near = side.near.copy(upperArmDepth = 10.0, forearmDepth = 170.0))).any { "cotovelo (abertura)" in it })
    }

    /** A geometria de lado de antes da 14.32, escrita de novo aqui: a referência dos pontos dos 23 de lado. */
    private fun sideBefore(pose: Pose): BodyPoints {
        val t = pose.trunk
        fun down(a: Double) = Point(sin(rad(a)), -cos(rad(a)))
        val shoulder = pose.hip + Point(sin(rad(t)), cos(rad(t))) * Skeleton.TRUNK
        val up = t + pose.neck
        val upDir = Point(sin(rad(up)), cos(rad(up)))
        val neckTop = shoulder + upDir * Skeleton.NECK
        val headCenter = neckTop + upDir * Skeleton.HEAD_HALF_HEIGHT
        fun side(l: Limbs): SidePoints {
            val upperArm = -t + l.shoulder
            val forearm = upperArm + l.elbow
            val elbow = shoulder + down(upperArm) * Skeleton.UPPER_ARM
            val hand = elbow + down(forearm) * Skeleton.FOREARM
            val thigh = -t + l.hip
            val shin = thigh - l.knee
            val foot = shin + 90.0 + l.ankle
            val knee = pose.hip + down(thigh) * Skeleton.THIGH
            val ankle = knee + down(shin) * Skeleton.SHIN
            return SidePoints(shoulder, pose.hip, elbow, hand, knee, ankle, ankle + down(foot) * Skeleton.FOOT, ankle - down(foot) * Skeleton.HEEL)
        }
        return BodyPoints(View.SIDE, pose.hip, shoulder, neckTop, headCenter, side(pose.near), side(pose.far))
    }

    @Test
    fun `os outros 23 exercicios nao mudam um ponto (14_32)`() {
        val others = GuideCatalog.entries.filter { it.key != "crucifixo_invertido_halteres" }
        assertEquals(23, others.size)
        // Os 21 de lado contra a geometria de lado de antes; os 2 de frente não passam por ela (e o teste de frente,
        // acima, confere os pontos deles).
        val side = others.filter { it.view == View.SIDE }
        assertEquals(21, side.size)
        for (e in side) for (step in e.steps) assertEquals(e.key, sideBefore(step.pose), PoseGeometry.points(step.pose))
    }

    @Test
    fun `equilibrio e enquadramento usam o comprimento aparente`() {
        // O braço aberto para o lado leva o centro de massa para o lado; apontando para quem vê, quase não leva.
        val open = standing.copy(near = standing.near.copy(shoulder = 90.0, elbow = 0.0))
        val reaching = open.copy(near = open.near.copy(upperArmDepth = 80.0, forearmDepth = 80.0))
        val base = PoseGeometry.centerOfMass(PoseGeometry.points(standing)).x
        val shiftOpen = PoseGeometry.centerOfMass(PoseGeometry.points(open)).x - base
        val shiftReaching = PoseGeometry.centerOfMass(PoseGeometry.points(reaching)).x - base
        assertTrue("aberto: $shiftOpen, para quem vê: $shiftReaching", shiftReaching < shiftOpen * 0.5)
        // O quadro de quem inclina o tronco para quem vê é mais baixo: a cabeça desce.
        val tall = GuideViewport.of(listOf(standing))
        val bent = GuideViewport.of(listOf(standing.copy(trunkDepth = 60.0)))
        assertTrue("quadro não desceu: ${bent.top} x ${tall.top}", bent.top < tall.top - 0.1)
        // E a pose inclinada continua de pé: os pés no chão e em equilíbrio.
        assertTrue(PoseCheck.problems(standing.copy(trunkDepth = 60.0), bilateral = false).none { "equilíbrio" in it || "chão" in it })
    }
}
