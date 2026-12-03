package com.kalendrys.app.domain.guide

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Geometria do boneco (ADR-0005 13.5): segmentos de comprimento fixo e pontos onde se espera. */
class PoseGeometryTest {

    private val eps = 1e-9

    private fun assertNear(expected: Point, actual: Point, message: String) {
        assertEquals("$message x", expected.x, actual.x, 1e-6)
        assertEquals("$message y", expected.y, actual.y, 1e-6)
    }

    @Test
    fun `cada segmento tem o comprimento do esqueleto em qualquer pose`() {
        val random = Random(1301)
        val limits = PoseLimits.SIDE
        repeat(500) {
            fun angle(range: Range) = range.min + random.nextDouble() * (range.max - range.min)
            fun limbs() = Limbs(
                shoulder = angle(limits.shoulder),
                elbow = angle(limits.elbow),
                hip = angle(limits.hip),
                knee = angle(limits.knee),
                ankle = angle(limits.ankle),
            )
            val pose = Pose(
                hip = Point(random.nextDouble(), random.nextDouble()),
                trunk = angle(limits.trunk),
                neck = angle(limits.neck),
                near = limbs(),
                far = limbs(),
            )
            val p = PoseGeometry.points(pose)
            assertEquals(Skeleton.TRUNK, p.hip.distanceTo(p.shoulder), eps)
            assertEquals(Skeleton.NECK, p.shoulder.distanceTo(p.neckTop), eps)
            assertEquals(Skeleton.HEAD_HALF_HEIGHT, p.neckTop.distanceTo(p.headCenter), eps)
            for (side in Side.entries) {
                val s = p.side(side)
                assertEquals(Skeleton.UPPER_ARM, p.shoulder.distanceTo(s.elbow), eps)
                assertEquals(Skeleton.FOREARM, s.elbow.distanceTo(s.hand), eps)
                assertEquals(Skeleton.THIGH, p.hip.distanceTo(s.knee), eps)
                assertEquals(Skeleton.SHIN, s.knee.distanceTo(s.ankle), eps)
                assertEquals(Skeleton.FOOT, s.ankle.distanceTo(s.toe), eps)
                assertEquals(Skeleton.HEEL, s.ankle.distanceTo(s.heel), eps)
            }
        }
    }

    @Test
    fun `de frente, sem encurtamento - cada segmento tem o comprimento do esqueleto e os lados se espelham`() {
        val random = Random(1401)
        val limits = PoseLimits.FRONT
        repeat(300) {
            fun angle(range: Range) = range.min + random.nextDouble() * (range.max - range.min)
            val limbs = Limbs(
                shoulder = angle(limits.shoulder),
                elbow = angle(limits.elbow),
                hip = angle(limits.hip),
                knee = angle(limits.knee),
                ankle = angle(limits.ankle),
            )
            val pose = Pose(hip = Point(0.7, 0.5), trunk = 0.0, near = limbs, view = View.FRONT)
            val p = PoseGeometry.points(pose)
            assertEquals(Skeleton.TRUNK, p.hip.distanceTo(p.shoulder), eps)
            for (side in Side.entries) {
                val s = p.side(side)
                assertEquals(Skeleton.UPPER_ARM, s.shoulder.distanceTo(s.elbow), eps)
                assertEquals(Skeleton.FOREARM, s.elbow.distanceTo(s.hand), eps)
                assertEquals(Skeleton.THIGH, s.hip.distanceTo(s.knee), eps)
                assertEquals(Skeleton.SHIN, s.knee.distanceTo(s.ankle), eps)
            }
            // Os dois lados iguais na pose dão um desenho espelhado no eixo do corpo.
            for ((a, b) in listOf(p.near.hand to p.far.hand, p.near.ankle to p.far.ankle, p.near.toe to p.far.toe)) {
                assertEquals(0.7 - (a.x - 0.7), b.x, 1e-9)
                assertEquals(a.y, b.y, 1e-9)
            }
        }
    }

    @Test
    fun `de frente - braco aberto a 90 graus fica na altura do ombro, para o lado de quem ve`() {
        val pose = Pose(hip = Point(0.7, 0.53), trunk = 0.0, near = Limbs(90.0, 0.0, 0.0, 0.0, 0.0), view = View.FRONT)
        val p = PoseGeometry.points(pose)
        assertNear(Point(0.7 + Skeleton.SHOULDER_HALF_WIDTH + Skeleton.UPPER_ARM + Skeleton.FOREARM, 0.83), p.near.hand, "mão da direita")
        assertNear(Point(0.7 - Skeleton.SHOULDER_HALF_WIDTH - Skeleton.UPPER_ARM - Skeleton.FOREARM, 0.83), p.far.hand, "mão da esquerda")
        assertNear(Point(0.7 + Skeleton.HIP_HALF_WIDTH, Skeleton.ANKLE_HEIGHT), p.near.ankle, "tornozelo")
    }

    @Test
    fun `centro de massa - de pe e reto fica na vertical do quadril, e o tronco inclinado o leva para a frente`() {
        val hipY = Skeleton.ANKLE_HEIGHT + Skeleton.SHIN + Skeleton.THIGH
        val upright = Pose(hip = Point(0.5, hipY), trunk = 0.0, near = Limbs(0.0, 0.0, 0.0, 0.0, 0.0))
        // O pé (calcanhar à ponta) puxa um pouco para a frente; o resto está na vertical.
        val x = PoseGeometry.centerOfMass(PoseGeometry.points(upright)).x
        assertTrue("x = $x", x > 0.5 && x < 0.51)
        val bent = Limbs(0.0, 0.0, 60.0, 0.0, 0.0)
        val leaning = upright.copy(trunk = 60.0, near = bent, far = bent)
        assertTrue(PoseGeometry.centerOfMass(PoseGeometry.points(leaning)).x > 0.55)
        val masses = Segment.entries.sumOf { Skeleton.mass(it) * if (it in setOf(Segment.HEAD, Segment.NECK, Segment.TRUNK)) 1 else 2 }
        assertEquals("as frações de massa somam 1", 1.0, masses, 1e-9)
    }

    @Test
    fun `de pe e reto - tudo na vertical do quadril, pe para a frente`() {
        val hipY = Skeleton.ANKLE_HEIGHT + Skeleton.SHIN + Skeleton.THIGH
        val pose = Pose(hip = Point(0.5, hipY), trunk = 0.0, near = Limbs(0.0, 0.0, 0.0, 0.0, 0.0))
        val p = PoseGeometry.points(pose)
        assertNear(Point(0.5, hipY + Skeleton.TRUNK), p.shoulder, "ombro")
        assertNear(Point(0.5, hipY + Skeleton.TRUNK + Skeleton.NECK + Skeleton.HEAD_HALF_HEIGHT), p.headCenter, "cabeça")
        assertNear(Point(0.5, hipY + Skeleton.TRUNK - Skeleton.UPPER_ARM - Skeleton.FOREARM), p.near.hand, "mão")
        assertNear(Point(0.5, Skeleton.ANKLE_HEIGHT), p.near.ankle, "tornozelo")
        assertNear(Point(0.5 + Skeleton.FOOT, Skeleton.ANKLE_HEIGHT), p.near.toe, "ponta do pé")
    }

    @Test
    fun `deitado de costas - ombro e cabeca a esquerda, braco a 90 graus aponta para cima`() {
        val pose = Pose(hip = Point(0.8, 0.3), trunk = -90.0, near = Limbs(90.0, 0.0, 0.0, 0.0, 0.0))
        val p = PoseGeometry.points(pose)
        assertNear(Point(0.8 - Skeleton.TRUNK, 0.3), p.shoulder, "ombro")
        assertNear(Point(0.8 - Skeleton.TRUNK, 0.3 + Skeleton.UPPER_ARM + Skeleton.FOREARM), p.near.hand, "mão")
        // Pernas em linha com o tronco: estendidas para a direita.
        assertNear(Point(0.8 + Skeleton.THIGH + Skeleton.SHIN, 0.3), p.near.ankle, "tornozelo")
    }

    @Test
    fun `sentado - coxa a frente e perna para baixo`() {
        val pose = Pose(hip = Point(0.5, 0.5), trunk = 0.0, near = Limbs(0.0, 0.0, 90.0, 90.0, 0.0))
        val p = PoseGeometry.points(pose)
        assertNear(Point(0.5 + Skeleton.THIGH, 0.5), p.near.knee, "joelho")
        assertNear(Point(0.5 + Skeleton.THIGH, 0.5 - Skeleton.SHIN), p.near.ankle, "tornozelo")
    }
}
