package com.kalendrys.app.domain.guide

import java.text.Normalizer
import java.util.Locale
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A regra de casamento do exercício com o catálogo (v1.13.0, ADR-0005 14.15 e 14.20, B4a) contra um oráculo
 * escrito à parte: para toda entrada do catálogo, o nome escrito de muitos jeitos casa, o nome quase igual
 * não casa, e a chave guardada manda mais que o nome.
 */
class GuideMatchExtrasTest {

    private val entries = GuideCatalog.entries

    private fun isMark(c: Char) = Character.getType(c) == Character.NON_SPACING_MARK.toInt()

    /** Oráculo: sem as marcas de acento (uma a uma, pelo tipo do caractere), minúsculas, palavras com um espaço. */
    private fun plain(name: String): String =
        Normalizer.normalize(name, Normalizer.Form.NFD)
            .filterNot(::isMark)
            .lowercase(Locale.ROOT)
            .split(' ', '\t', '\n', '\r')
            .filter { it.isNotEmpty() }
            .joinToString(" ")

    private fun expected(name: String): GuideEntry? = entries.firstOrNull { plain(it.name) == plain(name) }

    private fun Random.shuffledCase(text: String) = text.map { if (nextBoolean()) it.uppercaseChar() else it.lowercaseChar() }.joinToString("")

    @Test
    fun `normalizar - duas vezes da o mesmo, sem espaco nas pontas nem dobrado, sem maiuscula e sem acento`() {
        val random = Random(1415)
        val alphabet = "aAáÁçÇéÊõÕ  \t\nbBzZ09-_."
        repeat(2_000) {
            val text = String(CharArray(random.nextInt(0, 24)) { alphabet[random.nextInt(alphabet.length)] })
            val once = GuideMatch.normalize(text)

            assertEquals("[$text]", once, GuideMatch.normalize(once))
            assertEquals("[$text] pontas", once, once.trim())
            assertFalse("[$text] espaço dobrado ou outro espaço", once.contains("  ") || once.contains('\t') || once.contains('\n'))
            assertEquals("[$text] minúsculas", once, once.lowercase(Locale.ROOT))
            assertTrue("[$text] sem acento", once.all { it.code < 128 })
            assertEquals("[$text] igual ao oráculo", plain(text), once)
        }
    }

    @Test
    fun `cada nome do catalogo escrito de outros jeitos casa com a propria entrada`() {
        val random = Random(1416)
        for (entry in entries) {
            val name = entry.name
            val stripped = Normalizer.normalize(name, Normalizer.Form.NFD).filterNot(::isMark)
            val variants = listOf(
                name, name.uppercase(Locale.ROOT), name.lowercase(Locale.ROOT), random.shuffledCase(name), random.shuffledCase(stripped),
                "  $name  ", "\t$name\n", name.replace(" ", "   "), name.replace(" ", " \t "),
                // Os acentos escritos como letra mais marca, e sem acento nenhum.
                Normalizer.normalize(name, Normalizer.Form.NFD), Normalizer.normalize(name, Normalizer.Form.NFC), stripped,
                // I maiúsculo com ponto (teclado turco): é I mais uma marca.
                stripped.uppercase(Locale.ROOT).replace('I', 'İ'),
            )
            for (variant in variants) {
                assertSame("${entry.key}: [$variant]", entry, GuideMatch.resolve(variant, null))
                assertEquals("${entry.key}: [$variant]", GuideState.Automatic(entry), GuideMatch.state(variant, null))
            }
        }
    }

    @Test
    fun `nome quase igual ao de uma entrada nao casa - so o igual, pelo oraculo`() {
        var misses = 0
        for (entry in entries) {
            val name = entry.name
            val variants = listOf(
                "$name.", "$name 2", "${name}s", name.dropLast(1), name.drop(1), name.replace(" ", ""), name.replace(" ", "-"),
                name.replace(" ", "_"), name.substringBefore(' '), name.substringAfterLast(' '), "$name $name", "($name)", entry.key,
                name.replace("com ", ""), name.replace("a", "e"),
            )
            for (variant in variants) {
                val want = expected(variant)
                assertSame("${entry.key}: [$variant]", want, GuideMatch.resolve(variant, null))
                assertEquals(if (want == null) GuideState.AutomaticNone else GuideState.Automatic(want), GuideMatch.state(variant, null))
                if (want == null) misses++
            }
        }
        assertTrue("a maioria das variações não casa ($misses)", misses > entries.size * 8)
        for (blank in listOf("", " ", "\t\n")) assertNull(GuideMatch.resolve(blank, null))
    }

    @Test
    fun `a chave guardada manda mais que o nome - escolhida, sem ilustracao e desconhecida`() {
        val names = listOf("", "Outro exercício") + entries.map { it.name }
        for (entry in entries) for (name in names) {
            assertEquals("${entry.key} com [$name]", GuideState.Chosen(entry), GuideMatch.state(name, entry.key))
            assertSame(entry, GuideMatch.resolve(name, entry.key))
        }
        for (name in names) {
            assertEquals("[$name]", GuideState.NoIllustration, GuideMatch.state(name, GuideMatch.NO_ILLUSTRATION))
            assertNull(GuideMatch.resolve(name, GuideMatch.NO_ILLUSTRATION))
        }
        // Qualquer outro valor fica guardado como veio e NÃO cai para o nome, mesmo com o nome igual ao de uma entrada.
        for (entry in entries) {
            val key = entry.key
            val others = listOf(key.uppercase(Locale.ROOT), " $key", "$key ", key.replace('_', ' '), "${key}_x", key.dropLast(1), "", " ", "--", "- ", " -", entry.name)
            for (other in others.filter { o -> entries.none { it.key == o } }) {
                assertEquals("[$other] com o nome ${entry.name}", GuideState.UnknownKey(other), GuideMatch.state(entry.name, other))
                assertNull("[$other]", GuideMatch.resolve(entry.name, other))
            }
        }
    }

    @Test
    fun `resolver e o estado dizem o mesmo, para nomes e chaves sorteados`() {
        val random = Random(1417)
        val keys = listOf(null, GuideMatch.NO_ILLUSTRATION, "", "nao_existe") + entries.map { it.key }
        val names = listOf("", "x") + entries.map { it.name } + entries.map { it.name.uppercase(Locale.ROOT) }
        repeat(1_000) {
            val name = names[random.nextInt(names.size)]
            val key = keys[random.nextInt(keys.size)]
            val want = when (val state = GuideMatch.state(name, key)) {
                is GuideState.Automatic -> state.entry
                is GuideState.Chosen -> state.entry
                else -> null
            }
            assertSame("[$name] [$key]", want, GuideMatch.resolve(name, key))
        }
    }

    @Test
    fun `com outra lista de entradas - vazia nao acha nada, e nome repetido fica com a primeira`() {
        val first = entries[0].copy(key = "primeira", name = "Exercício de teste")
        val second = entries[1].copy(key = "segunda", name = "exercicio  DE teste")

        assertEquals(GuideState.AutomaticNone, GuideMatch.state(entries[0].name, null, emptyList()))
        assertEquals(GuideState.UnknownKey(entries[0].key), GuideMatch.state(entries[0].name, entries[0].key, emptyList()))
        assertSame(first, GuideMatch.resolve("EXERCICIO DE TESTE", null, listOf(first, second)))
        assertSame(second, GuideMatch.resolve("EXERCICIO DE TESTE", "segunda", listOf(first, second)))
        assertNull("o catálogo de verdade não tem esse nome", GuideMatch.resolve("Exercício de teste", null))
    }
}
