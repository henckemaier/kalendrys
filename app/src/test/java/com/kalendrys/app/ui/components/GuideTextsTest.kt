package com.kalendrys.app.ui.components

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kalendrys.app.domain.guide.GuideCatalog
import com.kalendrys.app.domain.guide.View
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Textos do guia (ADR-0005 13.2 e 13.5): cada passo, dica e erro do catálogo tem o seu texto, e o texto do app
 * é o da ficha, PALAVRA POR PALAVRA (13.1: quem aprova a ficha aprova o texto).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class GuideTextsTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `todo exercicio do catalogo tem um texto por passo, ate 3 dicas e ate 3 erros, nenhum vazio`() {
        for (entry in GuideCatalog.entries) {
            val texts = GuideTexts.of(entry.key)
            assertNotNull("${entry.key} sem textos", texts)
            texts!!
            assertEquals("${entry.key}: um texto por passo", entry.steps.size, texts.steps.size)
            assertTrue("${entry.key}: dicas", texts.tips.size in 1..3)
            assertTrue("${entry.key}: erros", texts.errors.size in 1..3)
            (texts.steps + texts.tips + texts.errors).forEach { id ->
                assertTrue("${entry.key}: texto vazio", context.getString(id).isNotBlank())
            }
        }
    }

    @Test
    fun `os titulos e o aviso fixo existem`() {
        assertEquals("Passo 1 de 3", context.getString(com.kalendrys.app.R.string.guide_step_title, 1, 3))
        assertEquals("Dicas", context.getString(com.kalendrys.app.R.string.guide_tips_title))
        assertEquals("Erros comuns", context.getString(com.kalendrys.app.R.string.guide_errors_title))
        assertEquals(
            "Ilustração esquemática. Não substitui a orientação de um profissional de educação física.",
            context.getString(com.kalendrys.app.R.string.guide_disclaimer),
        )
    }

    @Test
    fun `o texto do app e o da ficha, palavra por palavra, e o nome e o da ficha`() {
        for (entry in GuideCatalog.entries) {
            val sheet = sheet(entry.key)
            assertEquals("${entry.key}: nome", entry.name, Regex("""^# (.+)$""", RegexOption.MULTILINE).find(sheet)!!.groupValues[1].trim())
            val texts = GuideTexts.of(entry.key)!!
            assertEquals("${entry.key}: passos", section(sheet, "Passos"), texts.steps.map(context::getString))
            assertEquals("${entry.key}: dicas", section(sheet, "Dicas"), texts.tips.map(context::getString))
            assertEquals("${entry.key}: erros", section(sheet, "Erros comuns"), texts.errors.map(context::getString))
        }
    }

    @Test
    fun `a chave, a vista e os acessorios sao os da ficha`() {
        // Cada acessório da ficha e os tipos do motor que o desenham (a cadeira de máquina vista de lado ou de frente).
        val props = mapOf(
            "halter" to setOf("Dumbbell"),
            "banco reto" to setOf("FlatBench"),
            "cadeira de máquina" to setOf("MachineChair", "FrontMachineChair"),
            "banco inclinado" to setOf("InclineBench"),
            "kettlebell" to setOf("Kettlebell"),
            "barra fixa ou espaldar" to setOf("WallBars"),
            "roda abdominal" to setOf("AbWheel"),
            "cabo com barra ou puxador" to setOf("Cable"),
        )
        for (entry in GuideCatalog.entries) {
            val sheet = sheet(entry.key)
            assertEquals("${entry.key}: chave", entry.key, field(sheet, "Chave").trim('`'))
            val view = when (field(sheet, "Vista")) {
                "de lado" -> View.SIDE
                "de frente" -> View.FRONT
                else -> null
            }
            assertEquals("${entry.key}: vista", view, entry.view)
            val expected = field(sheet, "Acessórios").split(",").map { name ->
                props[name.trim()] ?: error("${entry.key}: acessório '${name.trim()}' sem tipo no motor")
            }
            val used = entry.steps.flatMap { step -> step.pose.props.map { it::class.simpleName!! } }.toSet()
            // Cada acessório da ficha aparece, e nada aparece que a ficha não tenha.
            expected.forEach { kinds -> assertTrue("${entry.key}: falta $kinds em $used", kinds.any { it in used }) }
            used.forEach { kind -> assertTrue("${entry.key}: $kind não está na ficha", expected.any { kind in it }) }
        }
    }

    /** O valor de "- **[name]:** valor" na ficha. */
    private fun field(sheet: String, name: String): String =
        Regex("""^- \*\*$name:\*\* (.+)$""", RegexOption.MULTILINE).find(sheet)!!.groupValues[1].trim()

    @Test
    fun `as 24 fichas e as 24 entradas do catalogo sao as mesmas`() {
        val dir = listOf(File("../docs/exercicios"), File("docs/exercicios")).first { it.isDirectory }
        val sheets = dir.listFiles()!!.map { it.name }.filter { it.endsWith(".md") && it != "README.md" }.map { it.removeSuffix(".md") }.toSet()
        assertEquals(24, sheets.size)
        assertEquals(sheets, GuideCatalog.entries.map { it.key }.toSet())
    }

    @Test
    fun `nao ha texto de exercicio fora do catalogo`() {
        // Só a ligação dos exercícios do catálogo: texto sem exercício é texto que ninguém vê.
        GuideCatalog.entries.forEach { assertNotNull(GuideTexts.of(it.key)) }
        assertEquals(null, GuideTexts.of("nao_existe"))
    }

    /** A ficha em docs/exercicios/<chave>.md (os testes rodam a partir da pasta do módulo app). */
    private fun sheet(key: String): String {
        val file = listOf(File("../docs/exercicios/$key.md"), File("docs/exercicios/$key.md")).first { it.exists() }
        return file.readText(Charsets.UTF_8).replace("\r\n", "\n")
    }

    /** Os itens numerados ("1. texto") da seção "## [title]" da ficha. */
    private fun section(sheet: String, title: String): List<String> {
        val body = sheet.substringAfter("## $title\n").substringBefore("\n## ")
        return Regex("""^\d+\.\s+(.+)$""", RegexOption.MULTILINE).findAll(body).map { it.groupValues[1].trim() }.toList()
    }
}
