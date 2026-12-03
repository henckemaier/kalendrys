package com.kalendrys.app.domain.guide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.Locale

/** Regra de casamento do guia (ADR-0005 14.15, B4a): a tabela, a normalização e o catálogo. */
class GuideMatchTest {

    private val bench = GuideCatalog.find("supino_reto_halteres")!!
    private val rdl = GuideCatalog.find("levantamento_terra_romeno_halteres")!!

    @Test
    fun `chave nula - casa pelo nome normalizado igual, senao nenhuma`() {
        assertSame(bench, GuideMatch.resolve("Supino reto com halteres", null))
        assertEquals(GuideState.Automatic(bench), GuideMatch.state("Supino reto com halteres", null))
        assertNull(GuideMatch.resolve("Meu exercício", null))
        assertEquals(GuideState.AutomaticNone, GuideMatch.state("Meu exercício", null))
        assertEquals(GuideState.AutomaticNone, GuideMatch.state("", null))
    }

    @Test
    fun `chave reservada - nenhuma, mesmo com o nome igual ao de uma entrada`() {
        assertNull(GuideMatch.resolve("Supino reto com halteres", GuideMatch.NO_ILLUSTRATION))
        assertEquals(GuideState.NoIllustration, GuideMatch.state("Supino reto com halteres", GuideMatch.NO_ILLUSTRATION))
    }

    @Test
    fun `chave que existe - essa entrada, qualquer que seja o nome`() {
        assertSame(rdl, GuideMatch.resolve("Supino reto com halteres", rdl.key))
        assertSame(rdl, GuideMatch.resolve("Terra do treino B", rdl.key))
        assertEquals(GuideState.Chosen(rdl), GuideMatch.state("", rdl.key))
    }

    @Test
    fun `outro valor - nenhuma, o valor fica guardado e nao cai para o nome`() {
        assertNull(GuideMatch.resolve("Supino reto com halteres", "agachamento_sumo"))
        assertEquals(GuideState.UnknownKey("agachamento_sumo"), GuideMatch.state("Supino reto com halteres", "agachamento_sumo"))
        // Fora do formato da chave também é "outro valor": guardado como veio.
        assertEquals(GuideState.UnknownKey("Supino"), GuideMatch.state("Supino reto com halteres", "Supino"))
    }

    @Test
    fun `maiusculas, acentos e espacos nao impedem o casamento`() {
        for (name in listOf("SUPINO RETO COM HALTERES", "  supino   reto com\thalteres ", "Súpíno rêto com hâlteres")) {
            assertSame(name, bench, GuideMatch.resolve(name, null))
        }
        assertSame(GuideCatalog.find("elevacao_lateral"), GuideMatch.resolve("elevacao lateral", null))
        assertEquals("elevacao lateral", GuideMatch.normalize("  Elevação   Lateral "))
    }

    @Test
    fun `a normalizacao nao depende do idioma do aparelho`() {
        val before = Locale.getDefault()
        try {
            // Em turco, "I" minúsculo é "ı" (sem ponto): com o idioma do aparelho, "CADEIRA" não casaria.
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals("cadeira extensora", GuideMatch.normalize("CADEIRA EXTENSORA"))
            assertSame(GuideCatalog.find("cadeira_extensora"), GuideMatch.resolve("CADEIRA EXTENSORA", null))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `nome parecido nao casa`() {
        assertNull(GuideMatch.resolve("Supino reto", null))
        assertNull(GuideMatch.resolve("Supino reto com halteres 2", null))
        assertNull(GuideMatch.resolve("Cadeira extensora unilateral", null))
    }

    @Test
    fun `dois nomes do catalogo nunca normalizam para o mesmo texto`() {
        val names = GuideCatalog.entries.map { GuideMatch.normalize(it.name) }
        assertEquals(names.toSet().size, names.size)
        // E cada entrada é achada pelo próprio nome.
        for (entry in GuideCatalog.entries) assertSame(entry, GuideMatch.resolve(entry.name, null))
    }

    @Test
    fun `o valor reservado nao cabe no formato da chave e nenhuma chave do catalogo e ele`() {
        assertFalse(GuideCatalog.KEY_FORMAT.matches(GuideMatch.NO_ILLUSTRATION))
        assertFalse(GuideCatalog.entries.any { it.key == GuideMatch.NO_ILLUSTRATION })
    }
}
