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
            // B3, lote 1 (ADR-0005 14.17).
            "rosca_direta" to GuideTexts(
                steps = listOf(
                    R.string.guide_rosca_direta_step_1,
                    R.string.guide_rosca_direta_step_2,
                    R.string.guide_rosca_direta_step_3,
                ),
                tips = listOf(
                    R.string.guide_rosca_direta_tip_1,
                    R.string.guide_rosca_direta_tip_2,
                    R.string.guide_rosca_direta_tip_3,
                ),
                errors = listOf(
                    R.string.guide_rosca_direta_error_1,
                    R.string.guide_rosca_direta_error_2,
                    R.string.guide_rosca_direta_error_3,
                ),
            ),
            "rosca_martelo" to GuideTexts(
                steps = listOf(
                    R.string.guide_rosca_martelo_step_1,
                    R.string.guide_rosca_martelo_step_2,
                    R.string.guide_rosca_martelo_step_3,
                ),
                tips = listOf(
                    R.string.guide_rosca_martelo_tip_1,
                    R.string.guide_rosca_martelo_tip_2,
                    R.string.guide_rosca_martelo_tip_3,
                ),
                errors = listOf(
                    R.string.guide_rosca_martelo_error_1,
                    R.string.guide_rosca_martelo_error_2,
                    R.string.guide_rosca_martelo_error_3,
                ),
            ),
            "rosca_alternada" to GuideTexts(
                steps = listOf(
                    R.string.guide_rosca_alternada_step_1,
                    R.string.guide_rosca_alternada_step_2,
                    R.string.guide_rosca_alternada_step_3,
                ),
                tips = listOf(
                    R.string.guide_rosca_alternada_tip_1,
                    R.string.guide_rosca_alternada_tip_2,
                    R.string.guide_rosca_alternada_tip_3,
                ),
                errors = listOf(
                    R.string.guide_rosca_alternada_error_1,
                    R.string.guide_rosca_alternada_error_2,
                    R.string.guide_rosca_alternada_error_3,
                ),
            ),
            "supino_halteres_pegada_neutra" to GuideTexts(
                steps = listOf(
                    R.string.guide_supino_halteres_pegada_neutra_step_1,
                    R.string.guide_supino_halteres_pegada_neutra_step_2,
                    R.string.guide_supino_halteres_pegada_neutra_step_3,
                ),
                tips = listOf(
                    R.string.guide_supino_halteres_pegada_neutra_tip_1,
                    R.string.guide_supino_halteres_pegada_neutra_tip_2,
                    R.string.guide_supino_halteres_pegada_neutra_tip_3,
                ),
                errors = listOf(
                    R.string.guide_supino_halteres_pegada_neutra_error_1,
                    R.string.guide_supino_halteres_pegada_neutra_error_2,
                    R.string.guide_supino_halteres_pegada_neutra_error_3,
                ),
            ),
            "triceps_testa_halteres" to GuideTexts(
                steps = listOf(
                    R.string.guide_triceps_testa_halteres_step_1,
                    R.string.guide_triceps_testa_halteres_step_2,
                    R.string.guide_triceps_testa_halteres_step_3,
                ),
                tips = listOf(
                    R.string.guide_triceps_testa_halteres_tip_1,
                    R.string.guide_triceps_testa_halteres_tip_2,
                    R.string.guide_triceps_testa_halteres_tip_3,
                ),
                errors = listOf(
                    R.string.guide_triceps_testa_halteres_error_1,
                    R.string.guide_triceps_testa_halteres_error_2,
                    R.string.guide_triceps_testa_halteres_error_3,
                ),
            ),
            "triceps_frances_halter" to GuideTexts(
                steps = listOf(
                    R.string.guide_triceps_frances_halter_step_1,
                    R.string.guide_triceps_frances_halter_step_2,
                    R.string.guide_triceps_frances_halter_step_3,
                ),
                tips = listOf(
                    R.string.guide_triceps_frances_halter_tip_1,
                    R.string.guide_triceps_frances_halter_tip_2,
                    R.string.guide_triceps_frances_halter_tip_3,
                ),
                errors = listOf(
                    R.string.guide_triceps_frances_halter_error_1,
                    R.string.guide_triceps_frances_halter_error_2,
                    R.string.guide_triceps_frances_halter_error_3,
                ),
            ),
            // B3, lote 2 (ADR-0005 14.17).
            "remada_unilateral_banco" to GuideTexts(
                steps = listOf(
                    R.string.guide_remada_unilateral_banco_step_1,
                    R.string.guide_remada_unilateral_banco_step_2,
                    R.string.guide_remada_unilateral_banco_step_3,
                ),
                tips = listOf(
                    R.string.guide_remada_unilateral_banco_tip_1,
                    R.string.guide_remada_unilateral_banco_tip_2,
                    R.string.guide_remada_unilateral_banco_tip_3,
                ),
                errors = listOf(
                    R.string.guide_remada_unilateral_banco_error_1,
                    R.string.guide_remada_unilateral_banco_error_2,
                    R.string.guide_remada_unilateral_banco_error_3,
                ),
            ),
            "agachamento_bulgaro_halteres" to GuideTexts(
                steps = listOf(
                    R.string.guide_agachamento_bulgaro_halteres_step_1,
                    R.string.guide_agachamento_bulgaro_halteres_step_2,
                    R.string.guide_agachamento_bulgaro_halteres_step_3,
                ),
                tips = listOf(
                    R.string.guide_agachamento_bulgaro_halteres_tip_1,
                    R.string.guide_agachamento_bulgaro_halteres_tip_2,
                    R.string.guide_agachamento_bulgaro_halteres_tip_3,
                ),
                errors = listOf(
                    R.string.guide_agachamento_bulgaro_halteres_error_1,
                    R.string.guide_agachamento_bulgaro_halteres_error_2,
                    R.string.guide_agachamento_bulgaro_halteres_error_3,
                ),
            ),
            "elevacao_quadril_halter_banco" to GuideTexts(
                steps = listOf(
                    R.string.guide_elevacao_quadril_halter_banco_step_1,
                    R.string.guide_elevacao_quadril_halter_banco_step_2,
                    R.string.guide_elevacao_quadril_halter_banco_step_3,
                ),
                tips = listOf(
                    R.string.guide_elevacao_quadril_halter_banco_tip_1,
                    R.string.guide_elevacao_quadril_halter_banco_tip_2,
                    R.string.guide_elevacao_quadril_halter_banco_tip_3,
                ),
                errors = listOf(
                    R.string.guide_elevacao_quadril_halter_banco_error_1,
                    R.string.guide_elevacao_quadril_halter_banco_error_2,
                    R.string.guide_elevacao_quadril_halter_banco_error_3,
                ),
            ),
            // B3, lote 3 (ADR-0005 14.17).
            "supino_inclinado_halteres" to GuideTexts(
                steps = listOf(
                    R.string.guide_supino_inclinado_halteres_step_1,
                    R.string.guide_supino_inclinado_halteres_step_2,
                    R.string.guide_supino_inclinado_halteres_step_3,
                ),
                tips = listOf(
                    R.string.guide_supino_inclinado_halteres_tip_1,
                    R.string.guide_supino_inclinado_halteres_tip_2,
                    R.string.guide_supino_inclinado_halteres_tip_3,
                ),
                errors = listOf(
                    R.string.guide_supino_inclinado_halteres_error_1,
                    R.string.guide_supino_inclinado_halteres_error_2,
                    R.string.guide_supino_inclinado_halteres_error_3,
                ),
            ),
            "desenvolvimento_sentado_halteres" to GuideTexts(
                steps = listOf(
                    R.string.guide_desenvolvimento_sentado_halteres_step_1,
                    R.string.guide_desenvolvimento_sentado_halteres_step_2,
                    R.string.guide_desenvolvimento_sentado_halteres_step_3,
                ),
                tips = listOf(
                    R.string.guide_desenvolvimento_sentado_halteres_tip_1,
                    R.string.guide_desenvolvimento_sentado_halteres_tip_2,
                    R.string.guide_desenvolvimento_sentado_halteres_tip_3,
                ),
                errors = listOf(
                    R.string.guide_desenvolvimento_sentado_halteres_error_1,
                    R.string.guide_desenvolvimento_sentado_halteres_error_2,
                    R.string.guide_desenvolvimento_sentado_halteres_error_3,
                ),
            ),
            "agachamento_goblet_kettlebell" to GuideTexts(
                steps = listOf(
                    R.string.guide_agachamento_goblet_kettlebell_step_1,
                    R.string.guide_agachamento_goblet_kettlebell_step_2,
                    R.string.guide_agachamento_goblet_kettlebell_step_3,
                ),
                tips = listOf(
                    R.string.guide_agachamento_goblet_kettlebell_tip_1,
                    R.string.guide_agachamento_goblet_kettlebell_tip_2,
                    R.string.guide_agachamento_goblet_kettlebell_tip_3,
                ),
                errors = listOf(
                    R.string.guide_agachamento_goblet_kettlebell_error_1,
                    R.string.guide_agachamento_goblet_kettlebell_error_2,
                    R.string.guide_agachamento_goblet_kettlebell_error_3,
                ),
            ),
            // B3, lote 4 (ADR-0005 14.17).
            "elevacao_joelhos_pendurado_espaldar" to GuideTexts(
                steps = listOf(
                    R.string.guide_elevacao_joelhos_pendurado_espaldar_step_1,
                    R.string.guide_elevacao_joelhos_pendurado_espaldar_step_2,
                    R.string.guide_elevacao_joelhos_pendurado_espaldar_step_3,
                ),
                tips = listOf(
                    R.string.guide_elevacao_joelhos_pendurado_espaldar_tip_1,
                    R.string.guide_elevacao_joelhos_pendurado_espaldar_tip_2,
                    R.string.guide_elevacao_joelhos_pendurado_espaldar_tip_3,
                ),
                errors = listOf(
                    R.string.guide_elevacao_joelhos_pendurado_espaldar_error_1,
                    R.string.guide_elevacao_joelhos_pendurado_espaldar_error_2,
                    R.string.guide_elevacao_joelhos_pendurado_espaldar_error_3,
                ),
            ),
            "panturrilha_unilateral_halter" to GuideTexts(
                steps = listOf(
                    R.string.guide_panturrilha_unilateral_halter_step_1,
                    R.string.guide_panturrilha_unilateral_halter_step_2,
                    R.string.guide_panturrilha_unilateral_halter_step_3,
                ),
                tips = listOf(
                    R.string.guide_panturrilha_unilateral_halter_tip_1,
                    R.string.guide_panturrilha_unilateral_halter_tip_2,
                    R.string.guide_panturrilha_unilateral_halter_tip_3,
                ),
                errors = listOf(
                    R.string.guide_panturrilha_unilateral_halter_error_1,
                    R.string.guide_panturrilha_unilateral_halter_error_2,
                    R.string.guide_panturrilha_unilateral_halter_error_3,
                ),
            ),
            "roda_abdominal" to GuideTexts(
                steps = listOf(
                    R.string.guide_roda_abdominal_step_1,
                    R.string.guide_roda_abdominal_step_2,
                    R.string.guide_roda_abdominal_step_3,
                ),
                tips = listOf(
                    R.string.guide_roda_abdominal_tip_1,
                    R.string.guide_roda_abdominal_tip_2,
                    R.string.guide_roda_abdominal_tip_3,
                ),
                errors = listOf(
                    R.string.guide_roda_abdominal_error_1,
                    R.string.guide_roda_abdominal_error_2,
                    R.string.guide_roda_abdominal_error_3,
                ),
            ),
            // B3, lote 5 (ADR-0005 14.17).
            "flexora_sentada" to GuideTexts(
                steps = listOf(
                    R.string.guide_flexora_sentada_step_1,
                    R.string.guide_flexora_sentada_step_2,
                    R.string.guide_flexora_sentada_step_3,
                ),
                tips = listOf(
                    R.string.guide_flexora_sentada_tip_1,
                    R.string.guide_flexora_sentada_tip_2,
                    R.string.guide_flexora_sentada_tip_3,
                ),
                errors = listOf(
                    R.string.guide_flexora_sentada_error_1,
                    R.string.guide_flexora_sentada_error_2,
                    R.string.guide_flexora_sentada_error_3,
                ),
            ),
            "puxada_frontal" to GuideTexts(
                steps = listOf(
                    R.string.guide_puxada_frontal_step_1,
                    R.string.guide_puxada_frontal_step_2,
                    R.string.guide_puxada_frontal_step_3,
                ),
                tips = listOf(
                    R.string.guide_puxada_frontal_tip_1,
                    R.string.guide_puxada_frontal_tip_2,
                    R.string.guide_puxada_frontal_tip_3,
                ),
                errors = listOf(
                    R.string.guide_puxada_frontal_error_1,
                    R.string.guide_puxada_frontal_error_2,
                    R.string.guide_puxada_frontal_error_3,
                ),
            ),
            "remada_baixa_sentada" to GuideTexts(
                steps = listOf(
                    R.string.guide_remada_baixa_sentada_step_1,
                    R.string.guide_remada_baixa_sentada_step_2,
                    R.string.guide_remada_baixa_sentada_step_3,
                ),
                tips = listOf(
                    R.string.guide_remada_baixa_sentada_tip_1,
                    R.string.guide_remada_baixa_sentada_tip_2,
                    R.string.guide_remada_baixa_sentada_tip_3,
                ),
                errors = listOf(
                    R.string.guide_remada_baixa_sentada_error_1,
                    R.string.guide_remada_baixa_sentada_error_2,
                    R.string.guide_remada_baixa_sentada_error_3,
                ),
            ),
            // B3, lote 6 (ADR-0005 14.17).
            "crucifixo_invertido_halteres" to GuideTexts(
                steps = listOf(
                    R.string.guide_crucifixo_invertido_halteres_step_1,
                    R.string.guide_crucifixo_invertido_halteres_step_2,
                    R.string.guide_crucifixo_invertido_halteres_step_3,
                ),
                tips = listOf(
                    R.string.guide_crucifixo_invertido_halteres_tip_1,
                    R.string.guide_crucifixo_invertido_halteres_tip_2,
                    R.string.guide_crucifixo_invertido_halteres_tip_3,
                ),
                errors = listOf(
                    R.string.guide_crucifixo_invertido_halteres_error_1,
                    R.string.guide_crucifixo_invertido_halteres_error_2,
                    R.string.guide_crucifixo_invertido_halteres_error_3,
                ),
            ),
            "abdutora" to GuideTexts(
                steps = listOf(
                    R.string.guide_abdutora_step_1,
                    R.string.guide_abdutora_step_2,
                    R.string.guide_abdutora_step_3,
                ),
                tips = listOf(
                    R.string.guide_abdutora_tip_1,
                    R.string.guide_abdutora_tip_2,
                    R.string.guide_abdutora_tip_3,
                ),
                errors = listOf(
                    R.string.guide_abdutora_error_1,
                    R.string.guide_abdutora_error_2,
                    R.string.guide_abdutora_error_3,
                ),
            ),
        )
    }
}
