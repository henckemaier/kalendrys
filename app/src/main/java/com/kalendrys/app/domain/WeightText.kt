package com.kalendrys.app.domain

import java.math.BigDecimal

/**
 * O texto do peso de uma série (ADR-0005 14.8, item 1). O peso é texto livre no banco; o menos e mais
 * de 1 só se aplica quando o texto é um número seguido, no máximo, de uma unidade só de letras.
 *
 * - **Numérico:** o texto aparado é um inteiro, ou um número com UMA vírgula ou UM ponto decimal (com
 *   algarismo dos dois lados), seguido de nada ou de uma unidade só de letras ([Char.isLetter], então
 *   letra com acento conta), com ou sem espaço antes: "20", "20kg", "20 kg", "12,5 kg", "45 lb".
 *   Não é numérico: null, vazio, "corporal", "banda", "2x10 kg", "20 kg cada", "20-25 kg", "-5".
 * - **Passo:** a conta é em [BigDecimal] (decimal exato) e o resultado sai no mesmo formato: mesma
 *   unidade, o mesmo espaço entre número e unidade, o mesmo separador e as mesmas casas decimais
 *   ("12,5 kg" + 1 = "13,5 kg"; "20kg" - 1 = "19kg"). Zeros à esquerda não são guardados ("05" + 1 = "6").
 * - **Espaços nas pontas** saem: o texto devolvido é sempre o aparado.
 * - **Limites:** o resultado fica entre 0 e 999; se o passo sairia disso, volta o texto igual (aparado).
 */
object WeightText {

    const val MIN = 0
    const val MAX = 999

    private class Parsed(val value: BigDecimal, val separator: Char?, val suffix: String)

    fun isNumeric(text: String?): Boolean = parse(text) != null

    /** Soma [delta] ao número do texto; `null` quando o texto não é numérico (a tela mostra o editar). */
    fun step(text: String?, delta: Int): String? {
        val parsed = parse(text) ?: return null
        val trimmed = text!!.trim()
        val next = parsed.value.add(BigDecimal(delta))
        if (next < BigDecimal(MIN) || next > BigDecimal(MAX)) return trimmed
        val number = next.setScale(parsed.value.scale()).toPlainString()
        val formatted = if (parsed.separator == null) number else number.replace('.', parsed.separator)
        return formatted + parsed.suffix
    }

    /**
     * O número e a unidade do texto, para a apresentação (a unidade embaixo do número na tabela de séries,
     * ADR-0005 14.12, A2): "12,5 kg" → ("12,5", "kg"); "20kg" → ("20", "kg"); "20" → ("20", ""). `null`
     * quando o texto não é numérico. O texto gravado não muda.
     */
    fun split(text: String?): Pair<String, String>? {
        val parsed = parse(text) ?: return null
        val trimmed = text!!.trim()
        return trimmed.dropLast(parsed.suffix.length) to parsed.suffix.trim()
    }

    private fun parse(text: String?): Parsed? {
        val t = text?.trim().orEmpty()
        var i = 0
        while (i < t.length && t[i].isAsciiDigit()) i++
        if (i == 0) return null
        val intPart = t.substring(0, i)
        var separator: Char? = null
        var fraction = ""
        if (i < t.length && (t[i] == ',' || t[i] == '.')) {
            separator = t[i]
            val start = i + 1
            var j = start
            while (j < t.length && t[j].isAsciiDigit()) j++
            if (j == start) return null
            fraction = t.substring(start, j)
            i = j
        }
        val suffix = t.substring(i)
        val unit = suffix.trimStart()
        if (!unit.all { it.isLetter() }) return null
        val value = BigDecimal(if (separator == null) intPart else "$intPart.$fraction")
        return Parsed(value, separator, suffix)
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'
}
