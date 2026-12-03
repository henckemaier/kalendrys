package com.kalendrys.app.domain.guide

import kotlin.random.Random
import org.junit.Assert.assertEquals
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
        repeat(500) {
            fun angle(range: Range) = range.min + random.nextDouble() * (range.max - range.min)
            fun limbs() = Limbs(
                shoulder = angle(PoseLimits.SHOULDER),
                elbow = angle(PoseLimits.ELBOW),
                hip = angle(PoseLimits.HIP),
                knee = angle(PoseLimits.KNEE),
                ankle = angle(PoseLimits.ANKLE),
            )
            val pose = Pose(
                hip = Point(random.nextDouble(), random.nextDouble()),
                trunk = angle(PoseLimits.TRUNK),
                neck = angle(PoseLimits.NECK),
                near = limbs(),
                far = limbs(),
            )
            val p = PoseGeometry.points(pose)
            assertEquals(Skeleton.TRUNK, p.hip.distanceTo(p.shoulder), eps)
            assertEquals(Skeleton.NECK, p.shoulder.distanceTo(p.neckTop), eps)
            assertEquals(Skeleton.HEAD_RADIUS, p.neckTop.distanceTo(p.headCenter), eps)
            for (side in Side.entries) {
                val s = p.side(side)
                assertEquals(Skeleton.UPPER_ARM, p.shoulder.distanceTo(s.elbow), eps)
                assertEquals(Skeleton.FOREARM, s.elbow.distanceTo(s.hand), eps)
                assertEquals(Skeleton.THIGH, p.hip.distanceTo(s.knee), eps)
                assertEquals(Skeleton.SHIN, s.knee.distanceTo(s.ankle), eps)
                assertEquals(Skeleton.FOOT, s.ankle.distanceTo(s.toe), eps)
            }
        }
    }

    @Test
    fun `de pe e reto - tudo na vertical do quadril, pe para a frente`() {
        val hipY = Skeleton.ANKLE_HEIGHT + Skeleton.SHIN + Skeleton.THIGH
        val pose = Pose(hip = Point(0.5, hipY), trunk = 0.0, near = Limbs(0.0, 0.0, 0.0, 0.0, 0.0))
        val p = PoseGeometry.points(pose)
        assertNear(Point(0.5, hipY + Skeleton.TRUNK), p.shoulder, "ombro")
        assertNear(Point(0.5, hipY + Skeleton.TRUNK + Skeleton.NECK + Skeleton.HEAD_RADIUS), p.headCenter, "cabeça")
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
