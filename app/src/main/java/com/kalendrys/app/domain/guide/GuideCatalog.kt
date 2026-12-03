package com.kalendrys.app.domain.guide

/** Um passo do guia: a pose desenhada e o que "trabalha" nela (desenhado na cor primária). */
data class GuideStep(val pose: Pose, val highlight: Set<Segment> = emptySet())

/**
 * Um exercício do catálogo (ADR-0005 5 e 13.3): chave estável (nunca muda depois de publicada), o nome
 * EXATAMENTE como no app (P77), a vista e os passos. Os textos (passos, dicas e erros) são recursos do app
 * com o nome `guide_<chave>_step_N`, `_tip_N`, `_error_N` (13.2), ligados na camada de tela; o número de
 * passos de texto é o de [steps].
 */
data class GuideEntry(
    val key: String,
    val name: String,
    val view: View,
    /** Os dois lados fazem o mesmo movimento: a pose de cada passo tem os dois lados iguais. */
    val bilateral: Boolean,
    val steps: List<GuideStep>,
)

/**
 * O catálogo do guia ilustrado. Na G0, só os dois exercícios do portão (ADR-0005 13.4): um deitado no banco e
 * um em pé com a dobra no quadril. As poses seguem as fichas em `docs/exercicios/` (posição inicial, final,
 * pontos de postura e passos).
 */
object GuideCatalog {

    /** Formato da chave: minúsculas sem acento, palavras separadas por sublinhado (ADR-0005 13.1). */
    val KEY_FORMAT = Regex("^[a-z]+(_[a-z]+)*$")

    val entries: List<GuideEntry> = listOf(benchPress(), romanianDeadlift())

    fun find(key: String): GuideEntry? = entries.firstOrNull { it.key == key }

    /**
     * Supino reto com halteres (ficha supino_reto_halteres): deitado de costas no banco, cabeça à esquerda,
     * pés no chão; os dois braços sobrepostos na vista de lado.
     * 1. braços estendidos, halteres acima do peito; 2. cotovelos dobrados, halteres na altura do peito, punhos
     * acima dos cotovelos; 3. braços estendidos de novo.
     */
    private fun benchPress(): GuideEntry {
        val bench = Prop.FlatBench(left = 0.30, right = 0.92, top = 0.27)
        // Quadril e ombro no tampo; coxa quase na horizontal e perna vertical, pé no chão.
        fun lying(shoulder: Double, elbow: Double) = Pose(
            hip = Point(0.78, bench.top + Skeleton.BACK_OFFSET),
            trunk = -90.0,
            near = Limbs(shoulder = shoulder, elbow = elbow, hip = -5.0, knee = 85.0, ankle = 0.0),
            supports = setOf(Support.FEET_ON_FLOOR, Support.BACK_ON_BENCH),
            props = listOf(bench, Prop.Dumbbell(Side.FAR), Prop.Dumbbell(Side.NEAR)),
        )
        // Estendido: braço apontando para cima (ombro 90° em relação ao tronco deitado), cotovelo reto.
        val up = lying(shoulder = 90.0, elbow = 0.0)
        // Embaixo: cotovelo um pouco abaixo da linha do tronco e antebraço na vertical (punho acima do cotovelo).
        val down = lying(shoulder = -15.0, elbow = 105.0)
        val arms = setOf(Segment.UPPER_ARM, Segment.FOREARM)
        return GuideEntry(
            key = "supino_reto_halteres",
            name = "Supino reto com halteres",
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(up, arms), GuideStep(down, arms), GuideStep(up, arms)),
        )
    }

    /**
     * Levantamento terra romeno com halteres (ficha levantamento_terra_romeno_halteres): em pé, olhando para a
     * direita. O tronco é um segmento só: as costas ficam retas por construção, e o pescoço em linha com elas.
     * Os joelhos têm a MESMA leve dobra (15°) em todos os passos; o que muda é o quadril, que vai para trás,
     * e a inclinação do tronco. Os halteres descem rente às pernas.
     * 1. em pé, halteres à frente das coxas; 2. quadril para trás e tronco inclinado, halteres na coxa;
     * 3. halteres um pouco ABAIXO dos joelhos ("pare quando os halteres passarem dos joelhos"), ainda rente
     * às pernas, costas retas; 4. em pé de novo.
     */
    private fun romanianDeadlift(): GuideEntry {
        // A coxa (ângulo [thigh] a partir da vertical) e a perna (thigh − 15) definem onde fica o quadril,
        // com o tornozelo sempre em x = 0,50 e o pé no chão.
        fun hinge(trunk: Double, thigh: Double, shoulder: Double): Pose {
            val knee = 15.0
            val shin = thigh - knee
            val hipX = 0.50 - Skeleton.THIGH * kotlin.math.sin(Math.toRadians(thigh)) -
                Skeleton.SHIN * kotlin.math.sin(Math.toRadians(shin))
            val hipY = Skeleton.ANKLE_HEIGHT + Skeleton.THIGH * kotlin.math.cos(Math.toRadians(thigh)) +
                Skeleton.SHIN * kotlin.math.cos(Math.toRadians(shin))
            return Pose(
                hip = Point(hipX, hipY),
                trunk = trunk,
                near = Limbs(shoulder = shoulder, elbow = 0.0, hip = thigh + trunk, knee = knee, ankle = -shin),
                supports = setOf(Support.FEET_ON_FLOOR),
                props = listOf(Prop.Dumbbell(Side.FAR), Prop.Dumbbell(Side.NEAR)),
            )
        }
        val standing = hinge(trunk = 0.0, thigh = 5.0, shoulder = 8.0)
        val middle = hinge(trunk = 40.0, thigh = 10.0, shoulder = 20.0)
        // A1 do Esquadro na G0: halteres ~0,03 abaixo do joelho e o disco a ~0,03 da perna.
        val bottom = hinge(trunk = 80.0, thigh = 15.0, shoulder = 52.0)
        val legs = setOf(Segment.THIGH)
        return GuideEntry(
            key = "levantamento_terra_romeno_halteres",
            name = "Levantamento terra romeno com halteres",
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(standing, legs), GuideStep(middle, legs), GuideStep(bottom, legs), GuideStep(standing, legs)),
        )
    }
}
