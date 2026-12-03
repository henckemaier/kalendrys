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
