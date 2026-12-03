package com.kalendrys.app.domain.guide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Enquadramento por exercício (ADR-0005 14.1): cabe tudo, o chão dentro, proporção de 1:1 a 2:1. */
class GuideViewportTest {

    @Test
    fun `todo exercicio - o quadro contem todos os passos, com o chao, e a proporcao fica entre 1 e 2`() {
        for (entry in GuideCatalog.entries) {
            val v = GuideViewport.of(entry)
            assertTrue("${entry.key}: proporção ${v.aspect}", v.aspect in GuideViewport.MIN_ASPECT - 1e-9..GuideViewport.MAX_ASPECT + 1e-9)
            assertTrue("${entry.key}: chão fora", v.bottom < 0.0)
            for (step in entry.steps) {
                val p = PoseGeometry.points(step.pose)
                val all = listOf(p.hip, p.shoulder, p.neckTop) + Side.entries.flatMap {
                    val s = p.side(it)
                    listOf(s.elbow, s.hand, s.knee, s.ankle, s.toe, s.heel)
                }
                all.forEach { q -> assertTrue("${entry.key}: $q fora de $v", q.x > v.left && q.x < v.right && q.y < v.top) }
                assertTrue("${entry.key}: cabeça cortada", p.headCenter.y + Skeleton.HEAD_HALF_HEIGHT < v.top)
            }
        }
    }

    @Test
    fun `deitado - acaba o espaco vazio acima do boneco`() {
        val entry = GuideCatalog.find("supino_reto_halteres")!!
        val v = GuideViewport.of(entry)
        // O ponto mais alto é o halter com os braços estendidos; acima dele, só a margem.
        val up = PoseGeometry.points(entry.steps[0].pose)
        assertEquals(up.near.hand.y + Skeleton.DUMBBELL_EXTENT + GuideViewport.MARGIN, v.top, 1e-9)
        assertTrue("bem abaixo do quadro fixo antigo", v.top < Skeleton.FRAME_HEIGHT * 0.8)
    }

    @Test
    fun `estreito alarga para os lados e largo cresce para cima`() {
        val standing = Pose(
            hip = Point(0.6, Skeleton.ANKLE_HEIGHT + Skeleton.SHIN + Skeleton.THIGH),
            trunk = 0.0,
            near = Limbs(0.0, 0.0, 0.0, 0.0, 0.0),
        )
        val narrow = GuideViewport.of(listOf(standing))
        assertEquals(1.0, narrow.aspect, 1e-9)
        assertTrue(narrow.left < 0.5 && narrow.right > 0.7)
        val lying = Pose(hip = Point(0.9, 0.1), trunk = -90.0, near = Limbs(0.0, 0.0, 0.0, 0.0, 0.0))
        val wide = GuideViewport.of(listOf(lying))
        assertEquals(2.0, wide.aspect, 1e-9)
    }
}
