package com.kalendrys.app.domain.guide

import java.text.Normalizer
import java.util.Locale

/**
 * O estado do guia ilustrado de um exercício, para o editor (v1.13.0, ADR-0005 14.15). [GuideMatch.state].
 */
sealed interface GuideState {
    /** Chave nula: casou pelo nome com [entry]. */
    data class Automatic(val entry: GuideEntry) : GuideState

    /** Chave nula e nenhuma entrada com o mesmo nome normalizado. */
    data object AutomaticNone : GuideState

    /** A pessoa escolheu [entry] (a chave existe no catálogo), qualquer que seja o nome. */
    data class Chosen(val entry: GuideEntry) : GuideState

    /** A pessoa escolheu "Sem ilustração" ([GuideMatch.NO_ILLUSTRATION]). */
    data object NoIllustration : GuideState

    /**
     * A chave guardada não existe neste catálogo (vinda de um backup de versão mais nova, por exemplo): sem
     * guia, e a chave fica guardada como está; não cai para o nome.
     */
    data class UnknownKey(val key: String) : GuideState
}

/**
 * Regra de casamento entre um exercício (o nome dele e a chave de catálogo guardada, `catalogKey`) e uma
 * entrada do catálogo do guia (ADR-0005 14.15, B4a). Domínio puro: não toca no banco.
 *
 * | `catalogKey`                  | Resultado                                                         |
 * |-------------------------------|-------------------------------------------------------------------|
 * | nulo                          | a entrada de nome normalizado IGUAL ao do exercício; senão nenhuma |
 * | [NO_ILLUSTRATION]             | nenhuma                                                           |
 * | chave que existe no catálogo  | essa entrada, qualquer que seja o nome                            |
 * | qualquer outro valor          | nenhuma, e o valor fica guardado (não cai para o nome)            |
 *
 * Sem apelidos nesta versão: quem usa outro nome escolhe à mão. Nome parecido não casa.
 */
object GuideMatch {

    /** O valor reservado de "sem ilustração". Não cabe no formato da chave ([GuideCatalog.KEY_FORMAT]). */
    const val NO_ILLUSTRATION = "-"

    private val MARKS = Regex("\\p{Mn}+")
    private val SPACES = Regex("\\s+")

    /**
     * O nome para comparar: minúsculas sem depender do idioma do aparelho, sem acento, sem espaço nas pontas,
     * espaços seguidos viram um.
     */
    fun normalize(name: String): String =
        Normalizer.normalize(name, Normalizer.Form.NFD)
            .replace(MARKS, "")
            .lowercase(Locale.ROOT)
            .trim()
            .replace(SPACES, " ")

    /** O tamanho máximo de uma chave lida de fora (backup): ADR-0005 14.15. */
    const val MAX_KEY_LENGTH = 64

    /**
     * A chave como ela pode ser GUARDADA, vinda de fora do app (o backup, 14.15): o reservado
     * [NO_ILLUSTRATION], ou um texto no formato da chave ([GuideCatalog.KEY_FORMAT]) com até [MAX_KEY_LENGTH]
     * caracteres, EXISTA OU NÃO no catálogo (chave desconhecida é preservada). Qualquer outra coisa, vazio
     * inclusive (14.20), vira nulo (automático pelo nome).
     */
    fun storableKey(raw: String?): String? = when {
        raw == null -> null
        raw == NO_ILLUSTRATION -> raw
        raw.length <= MAX_KEY_LENGTH && GuideCatalog.KEY_FORMAT.matches(raw) -> raw
        else -> null
    }

    /** A entrada do guia de um exercício, pela tabela acima; nula quando não há guia. */
    fun resolve(name: String, catalogKey: String?, entries: List<GuideEntry> = GuideCatalog.entries): GuideEntry? =
        when (val s = state(name, catalogKey, entries)) {
            is GuideState.Automatic -> s.entry
            is GuideState.Chosen -> s.entry
            GuideState.AutomaticNone, GuideState.NoIllustration, is GuideState.UnknownKey -> null
        }

    /** O estado do guia para o editor: automático com ou sem entrada, escolhido, sem ilustração, chave desconhecida. */
    fun state(name: String, catalogKey: String?, entries: List<GuideEntry> = GuideCatalog.entries): GuideState =
        when (catalogKey) {
            null -> {
                val target = normalize(name)
                entries.firstOrNull { normalize(it.name) == target }?.let { GuideState.Automatic(it) } ?: GuideState.AutomaticNone
            }
            NO_ILLUSTRATION -> GuideState.NoIllustration
            else -> entries.firstOrNull { it.key == catalogKey }?.let { GuideState.Chosen(it) } ?: GuideState.UnknownKey(catalogKey)
        }
}
