package com.kalendrys.app.ui.components

import androidx.compose.ui.unit.dp
import com.kalendrys.app.domain.guide.GuideCatalog
import com.kalendrys.app.domain.guide.GuideViewport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A altura máxima da figura no cartão (ADR-0005 14.28): 160dp vezes a razão entre a altura do quadro do exercício
 * e a do quadro de quem está em pé, nunca menos que 160dp, teto de 210dp.
 */
class GuideFigureHeightTest {

    private fun heightOf(key: String) = figureMaxHeight(GuideViewport.of(GuideCatalog.find(key)!!))

    @Test
    fun `em pe e deitado ficam em 160dp`() {
        assertEquals(160.dp, heightOf("rosca_direta"))
        assertEquals(160.dp, heightOf("supino_reto_halteres"))
        assertEquals(160.dp, heightOf("cadeira_extensora"))
    }

    @Test
    fun `pendurado no espaldar cresce com o quadro, sem passar de 210dp`() {
        val viewport = GuideViewport.of(GuideCatalog.find("elevacao_joelhos_pendurado_espaldar")!!)
        val height = figureMaxHeight(viewport)
        val expected = (160.0 * viewport.height / GuideViewport.STANDING_HEIGHT).coerceIn(160.0, 210.0)
        assertEquals(expected, height.value.toDouble(), 0.01)
        assertTrue("o quadro do espaldar é mais alto que o de quem está em pé: $height", height > 160.dp)
    }

    @Test
    fun `o teto e 210dp e o piso 160dp`() {
        assertEquals(210.dp, figureMaxHeight(GuideViewport(0.0, -0.03, 3.0, 3.0)))
        assertEquals(160.dp, figureMaxHeight(GuideViewport(0.0, -0.03, 1.2, 0.6)))
    }

    @Test
    fun `nenhuma entrada do catalogo fica fora de 160 a 210dp`() {
        for (entry in GuideCatalog.entries) {
            val h = figureMaxHeight(GuideViewport.of(entry))
            assertTrue("${entry.key}: $h", h >= 160.dp && h <= 210.dp)
        }
    }
}
