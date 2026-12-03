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
 * O catálogo do guia ilustrado: os quatro do portão 2 (ADR-0005 14.1: deitado no banco, em pé com a dobra no
 * quadril, em pé de frente e sentado na máquina) e os lotes da B3 (14.17), cada um no seu arquivo. As poses seguem as fichas em
 * `docs/exercicios/` (posição inicial, final, pontos de postura e passos).
 */
object GuideCatalog {

    /** Formato da chave: minúsculas sem acento, palavras separadas por sublinhado (ADR-0005 13.1). */
    val KEY_FORMAT = Regex("^[a-z]+(_[a-z]+)*$")

    /**
     * Os quatro do portão 2, aqui, e os da B3 em um arquivo por lote (ADR-0005 14.18): este objeto só soma as
     * listas, na ordem dos lotes.
     */
    val entries: List<GuideEntry> =
        listOf(benchPress(), romanianDeadlift(), lateralRaise(), legExtension()) + GuideCatalogLot1.entries + GuideCatalogLot2.entries +
            GuideCatalogLot3.entries + GuideCatalogLot4.entries +
            GuideCatalogLot5.entries + GuideCatalogLot6.entries

    fun find(key: String): GuideEntry? = entries.firstOrNull { it.key == key }

    /**
     * Supino reto com halteres (ficha supino_reto_halteres): deitado de costas no banco, cabeça à esquerda,
     * pés no chão; os dois braços sobrepostos na vista de lado.
     * 1. braços estendidos, halteres acima do peito; 2. cotovelos dobrados, halteres na altura do peito, punhos
     * acima dos cotovelos; 3. braços estendidos de novo.
     */
    private fun benchPress(): GuideEntry {
        val bench = Prop.FlatBench(left = 0.30, right = 0.92, top = 0.25)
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
        // Embaixo: cotovelo quase na linha do tronco, ACIMA do tampo (no portão G0 ele descia para dentro do
        // banco), e antebraço na vertical (punho acima do cotovelo).
        val down = lying(shoulder = -5.0, elbow = 95.0)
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
     * e a inclinação do tronco. Os halteres descem rente às pernas: nos passos 2 e 3, as duas anilhas à frente
     * da linha da perna, quase encostadas, e não por cima do joelho (14.11). EQUILÍBRIO (14.1): quanto mais o tronco
     * inclina, mais o quadril vai para trás e as pernas inclinam, para o centro de massa ficar sobre os pés.
     * 1. em pé, halteres à frente das coxas; 2. quadril para trás e tronco inclinado, halteres na coxa;
     * 3. halteres um pouco ABAIXO dos joelhos ("pare quando os halteres passarem dos joelhos"), ainda rente
     * às pernas, costas retas; 4. em pé de novo.
     */
    private fun romanianDeadlift(): GuideEntry {
        // A coxa (ângulo [thigh] a partir da vertical) e a perna (thigh − 15) definem onde fica o quadril,
        // com o tornozelo sempre em x = 0,50 e o pé no chão.
        fun hinge(trunk: Double, thigh: Double, shoulder: Double, alongLegs: Boolean): Pose {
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
                props = listOf(Prop.Dumbbell(Side.FAR, alongLegs), Prop.Dumbbell(Side.NEAR, alongLegs)),
            )
        }
        val standing = hinge(trunk = 0.0, thigh = 5.0, shoulder = 14.0, alongLegs = false)
        // 14.11: o braço um pouco mais à frente (32°, era 25°) tira a anilha de trás de cima da coxa.
        val middle = hinge(trunk = 44.0, thigh = 16.0, shoulder = 32.0, alongLegs = true)
        // A1 do Esquadro na G0: halteres um pouco abaixo do joelho, rente à perna. No portão 2 o tronco inclina
        // menos (70°, e não 80°) e o quadril vai mais para trás: a cabeça passava muito dos pés. Na 14.11 o braço
        // vai a 58° (era 54°): o halter sai de cima do joelho e fica na frente da perna.
        val bottom = hinge(trunk = 70.0, thigh = 27.0, shoulder = 58.0, alongLegs = true)
        val legs = setOf(Segment.THIGH)
        return GuideEntry(
            key = "levantamento_terra_romeno_halteres",
            name = "Levantamento terra romeno com halteres",
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(standing, legs), GuideStep(middle, legs), GuideStep(bottom, legs), GuideStep(standing, legs)),
        )
    }

    /**
     * Elevação lateral (ficha elevacao_lateral), VISTA DE FRENTE, o corpo no plano do desenho (sem
     * encurtamento): em pé, pés na largura do quadril, halteres nas mãos.
     * 1. braços ao lado do corpo, cotovelos levemente dobrados; 2. braços abertos até a altura dos ombros,
     * com a mesma dobra; 3. de volta ao lado do corpo.
     */
    private fun lateralRaise(): GuideEntry {
        fun standing(abduction: Double) = Pose(
            hip = Point(0.70, Skeleton.ANKLE_HEIGHT + Skeleton.SHIN + Skeleton.THIGH),
            trunk = 0.0,
            near = Limbs(shoulder = abduction, elbow = ELBOW_BEND, hip = 0.0, knee = 0.0, ankle = 0.0),
            supports = setOf(Support.FEET_ON_FLOOR),
            props = listOf(Prop.Dumbbell(Side.FAR), Prop.Dumbbell(Side.NEAR)),
            view = View.FRONT,
        )
        // Embaixo, o braço um pouco afastado do corpo, para o halter ficar ao lado da coxa e não sobre ela.
        val down = standing(abduction = 15.0)
        // Em cima, o braço na horizontal: o cotovelo na altura do ombro, a mão um pouco abaixo (a dobra).
        val up = standing(abduction = 90.0)
        val arms = setOf(Segment.UPPER_ARM)
        return GuideEntry(
            key = "elevacao_lateral",
            name = "Elevação lateral",
            view = View.FRONT,
            bilateral = true,
            steps = listOf(GuideStep(down, arms), GuideStep(up, arms), GuideStep(down, arms)),
        )
    }

    /**
     * Cadeira extensora (ficha cadeira_extensora): sentado na cadeira de máquina, de lado, olhando para a
     * direita; costas no encosto, quadril no assento, o joelho no eixo do aparelho e o rolo na frente das
     * pernas, perto dos tornozelos, tangente a elas; as mãos nas alças, ao lado do assento. O eixo do aparelho
     * fica na altura do joelho, sustentado pela armação do assento, e não por uma coluna sob o joelho (14.11).
     * 1. joelhos dobrados (90°); 2. pernas estendidas, sem travar os joelhos (5°); 3. de volta à dobra.
     */
    private fun legExtension(): GuideEntry {
        val seatTop = 0.42
        val trunk = -10.0
        val hip = Point(0.50, seatTop + Skeleton.BACK_OFFSET)
        // O encosto é a linha das costas: paralela ao tronco, BACK_OFFSET atrás dele, do assento até um pouco
        // acima do ombro.
        val up = Point(kotlin.math.sin(Math.toRadians(trunk)), kotlin.math.cos(Math.toRadians(trunk)))
        val back = Point(-up.y, up.x)
        val backAtHip = hip + back * Skeleton.BACK_OFFSET
        val backBottom = backAtHip - up * ((backAtHip.y - seatTop) / up.y)
        val backTop = hip + up * (Skeleton.TRUNK + 0.06) + back * Skeleton.BACK_OFFSET
        // Coxa na horizontal (quadril a 80° do tronco inclinado 10° para trás): o joelho, e o eixo, a uma coxa
        // à frente do quadril.
        val hipAngle = 80.0
        val pivot = hip + PoseGeometry.down(-trunk + hipAngle) * Skeleton.THIGH
        val chair = Prop.MachineChair(
            seatBack = backBottom.x,
            seatFront = 0.70,
            seatTop = seatTop,
            backTop = backTop,
            pivot = pivot,
        )
        fun seated(knee: Double) = Pose(
            hip = hip,
            trunk = trunk,
            near = Limbs(shoulder = -10.0, elbow = 20.0, hip = hipAngle, knee = knee, ankle = 0.0),
            supports = setOf(Support.SEATED_ON_MACHINE),
            props = listOf(chair),
        )
        val bent = seated(knee = 90.0)
        val extended = seated(knee = 5.0)
        val legs = setOf(Segment.THIGH)
        return GuideEntry(
            key = "cadeira_extensora",
            name = "Cadeira extensora",
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(bent, legs), GuideStep(extended, legs), GuideStep(bent, legs)),
        )
    }

    /** A leve dobra dos cotovelos da elevação lateral, a mesma nos passos (ficha: "Mantenha a mesma dobra"). */
    private const val ELBOW_BEND = 8.0
}
