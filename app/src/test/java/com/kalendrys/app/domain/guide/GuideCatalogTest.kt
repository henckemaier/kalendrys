package com.kalendrys.app.domain.guide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Catálogo do guia (ADR-0005 13.5): chave única e no formato, 2 a 4 passos, os dois do portão. */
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
    fun `os dois do portao, com o nome exato do app e a vista de lado`() {
        val bench = GuideCatalog.find("supino_reto_halteres")!!
        assertEquals("Supino reto com halteres", bench.name)
        assertEquals(View.SIDE, bench.view)
        assertEquals(3, bench.steps.size)
        val rdl = GuideCatalog.find("levantamento_terra_romeno_halteres")!!
        assertEquals("Levantamento terra romeno com halteres", rdl.name)
        assertEquals(4, rdl.steps.size)
        assertNull(GuideCatalog.find("nao_existe"))
    }

    @Test
    fun `terra romeno - mesma dobra de joelho em todos os passos, quadril para tras e halteres rente as pernas`() {
        val rdl = GuideCatalog.find("levantamento_terra_romeno_halteres")!!
        val knees = rdl.steps.map { it.pose.near.knee }.toSet()
        assertEquals("a ficha pede a mesma leve dobra", 1, knees.size)
        val points = rdl.steps.map { PoseGeometry.points(it.pose) }
        assertTrue("o quadril vai para trás", points[2].hip.x < points[0].hip.x)
        // Embaixo (passo 3, A1 do Esquadro): os halteres PASSARAM dos joelhos, um pouco abaixo deles, e
        // continuam rente às pernas (o disco a menos de 0,05 da perna, que vai do joelho ao tornozelo).
        val bottom = points[2]
        val below = bottom.near.knee.y - bottom.near.hand.y
        assertTrue("halteres não passaram dos joelhos (abaixo = $below)", below > 0.01)
        assertTrue("halteres baixos demais (abaixo = $below)", below < 0.08)
        val gap = bottom.near.hand.x - Skeleton.DUMBBELL_RADIUS - maxOf(bottom.near.knee.x, bottom.near.ankle.x)
        assertTrue("halter longe da perna (folga = $gap)", gap in 0.0..0.05)
    }

    @Test
    fun `supino - embaixo o punho fica acima do cotovelo e em cima os bracos ficam estendidos`() {
        val bench = GuideCatalog.find("supino_reto_halteres")!!
        val down = PoseGeometry.points(bench.steps[1].pose)
        assertEquals("antebraço vertical", down.near.elbow.x, down.near.hand.x, 1e-6)
        assertTrue(down.near.hand.y > down.near.elbow.y)
        assertEquals(0.0, bench.steps[0].pose.near.elbow, 0.0)
        assertEquals(0.0, bench.steps[2].pose.near.elbow, 0.0)
    }
}
