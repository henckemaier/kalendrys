package com.kalendrys.app.ui.components

import com.kalendrys.app.R

/**
 * Os textos de um exercício do catálogo (ADR-0005 4 e 13.2): passos, dicas e erros comuns, como recursos do
 * app (`res/values/exercise_guides.xml`). A ligação é EXPLÍCITA, chave por chave, e não por nome montado em
 * tempo de execução: o build de release encolhe os recursos e apagaria os que só um nome montado acha.
 */
data class GuideTexts(
    val steps: List<Int>,
    val tips: List<Int>,
    val errors: List<Int>,
) {
    companion object {
        /** Os textos da chave [key], ou `null` se o exercício não tem texto no app. */
        fun of(key: String): GuideTexts? = BY_KEY[key]

        private val BY_KEY: Map<String, GuideTexts> = mapOf(
            "supino_reto_halteres" to GuideTexts(
                steps = listOf(
                    R.string.guide_supino_reto_halteres_step_1,
                    R.string.guide_supino_reto_halteres_step_2,
                    R.string.guide_supino_reto_halteres_step_3,
                ),
                tips = listOf(
                    R.string.guide_supino_reto_halteres_tip_1,
                    R.string.guide_supino_reto_halteres_tip_2,
                    R.string.guide_supino_reto_halteres_tip_3,
                ),
                errors = listOf(
                    R.string.guide_supino_reto_halteres_error_1,
                    R.string.guide_supino_reto_halteres_error_2,
                    R.string.guide_supino_reto_halteres_error_3,
                ),
            ),
            "levantamento_terra_romeno_halteres" to GuideTexts(
                steps = listOf(
                    R.string.guide_levantamento_terra_romeno_halteres_step_1,
                    R.string.guide_levantamento_terra_romeno_halteres_step_2,
                    R.string.guide_levantamento_terra_romeno_halteres_step_3,
                    R.string.guide_levantamento_terra_romeno_halteres_step_4,
                ),
                tips = listOf(
                    R.string.guide_levantamento_terra_romeno_halteres_tip_1,
                    R.string.guide_levantamento_terra_romeno_halteres_tip_2,
                    R.string.guide_levantamento_terra_romeno_halteres_tip_3,
                ),
                errors = listOf(
                    R.string.guide_levantamento_terra_romeno_halteres_error_1,
                    R.string.guide_levantamento_terra_romeno_halteres_error_2,
                    R.string.guide_levantamento_terra_romeno_halteres_error_3,
                ),
            ),
            "elevacao_lateral" to GuideTexts(
                steps = listOf(
                    R.string.guide_elevacao_lateral_step_1,
                    R.string.guide_elevacao_lateral_step_2,
                    R.string.guide_elevacao_lateral_step_3,
                ),
                tips = listOf(
                    R.string.guide_elevacao_lateral_tip_1,
                    R.string.guide_elevacao_lateral_tip_2,
                    R.string.guide_elevacao_lateral_tip_3,
                ),
                errors = listOf(
                    R.string.guide_elevacao_lateral_error_1,
                    R.string.guide_elevacao_lateral_error_2,
                    R.string.guide_elevacao_lateral_error_3,
                ),
            ),
            "cadeira_extensora" to GuideTexts(
                steps = listOf(
                    R.string.guide_cadeira_extensora_step_1,
                    R.string.guide_cadeira_extensora_step_2,
                    R.string.guide_cadeira_extensora_step_3,
                ),
                tips = listOf(
                    R.string.guide_cadeira_extensora_tip_1,
                    R.string.guide_cadeira_extensora_tip_2,
                    R.string.guide_cadeira_extensora_tip_3,
                ),
                errors = listOf(
                    R.string.guide_cadeira_extensora_error_1,
                    R.string.guide_cadeira_extensora_error_2,
                    R.string.guide_cadeira_extensora_error_3,
                ),
            ),
        )
    }
}
