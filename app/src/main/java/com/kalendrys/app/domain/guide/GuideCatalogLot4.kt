package com.kalendrys.app.domain.guide

import kotlin.math.asin

/**
 * Lote 4 da B3 (ADR-0005 14.17): elevação de joelhos pendurado no espaldar, panturrilha unilateral com halter e
 * roda abdominal. Arquivo próprio (14.18). O motor ganha o espaldar ([Prop.WallBars], com a barra de pendurar) e a
 * roda ([Prop.AbWheel]), cada um com regra e desenho na camada do aparelho, e os apoios pendurado pelas mãos,
 * costas no espaldar, ponta de um pé só no chão, mão no espaldar e joelhos no chão ([Support]).
 *
 * Critério 4 da 14.17: a função que monta as poses recebe SÓ o que a ficha diz que se move. Onde a ficha prende
 * uma ponta (a mão na barra, a ponta do pé no chão, os joelhos no chão) e move outra junta, o resto sai do alcance
 * ([Reach]) ou da conta da ponta presa: muda porque a junta que se move mudou.
 */
internal object GuideCatalogLot4 {

    // ---- Bases (antes de [entries]: o objeto inicializa na ordem do arquivo) ----

    /**
     * Elevação de joelhos: o tornozelo neutro (0°), parado. O2 (14.37): o pé neutro em todos os passos, e a sola
     * fica acima do chão pelo menos a altura do próprio pé ([Skeleton.ANKLE_HEIGHT]).
     */
    private const val HANG_ANKLE = 0.0

    /** Elevação de joelhos: a altura da barra de pendurar: os pés pendurados ficam no ar. */
    private const val HANG_BAR = 1.28

    /** Panturrilha: o joelho estendido, sem travar. */
    private const val CALF_KNEE = 5.0

    /** Panturrilha: onde a ponta do pé apoia no chão (a sola sob a ponta). */
    private val CALF_TOE = Point(0.55, 0.0)

    /** Panturrilha: o espaldar à frente, a mão de trás numa barra um pouco abaixo do ombro. */
    private val CALF_BARS = Prop.WallBars(face = 0.78, top = 1.0, wallOnLeft = false)

    /** Roda: o joelho no chão e a perna subindo para trás até o tornozelo, com os dedos dobrados apoiados. */
    private val WHEEL_KNEE = Point(0.35, Skeleton.widths(View.SIDE, Segment.SHIN).start / 2)
    private const val WHEEL_SHIN = -104.0
    private const val WHEEL_FOOT = -30.0

    private val CORE = setOf(Segment.TRUNK)
    private val CALF = setOf(Segment.SHIN)

    val entries: List<GuideEntry> = listOf(hangingKneeRaise(), singleLegCalfRaise(), abWheelRollout())

    // ---- Elevação de joelhos pendurado ----

    /**
     * Elevação de joelhos pendurado na espaldar (ficha elevacao_joelhos_pendurado_espaldar), de lado, olhando para
     * a direita, de costas para o espaldar: as mãos na barra de pendurar, que sai do alto da coluna para o lado do
     * corpo, braços estendidos na vertical; as costas encostadas nas barras (o quadril e o ombro à meia-largura do
     * tronco da face; o tronco fica 2° à frente da vertical porque os ombros são mais largos que a cintura). Movem-se
     * o quadril e os joelhos ([hip], [knee]); braços, tronco e tornozelos parados.
     * 1. pernas estendidas para baixo, pés no ar; 2. coxas na altura do quadril (quadril a 90°) e joelhos a 90°;
     * 3. pernas estendidas de novo.
     *
     * Pontos de postura:
     * 1. "Costas encostadas na espaldar": visível; o apoio BACK_ON_WALL_BARS em todos os passos.
     * 2. "Braços estendidos": visível; cotovelo a 0°.
     * 3. "Subir e descer sem balançar o corpo": visível; o tronco e o quadril ficam no mesmo lugar em todos os
     * passos; o balanço está também nos erros ("Balançar o corpo para subir").
     * O destaque é o tronco: é o abdômen que trabalha, e o tronco é o segmento dele.
     */
    private fun hangingKneeRaise(): GuideEntry {
        val face = 0.40
        val trunkWidths = Skeleton.widths(View.SIDE, Segment.TRUNK)
        // As costas tangentes à face: o eixo do tronco a meia-largura dela, no quadril e no ombro.
        val trunk = Math.toDegrees(asin((trunkWidths.end - trunkWidths.start) / 2 / Skeleton.TRUNK))
        val shoulder = Point(face + trunkWidths.end / 2, HANG_BAR - Skeleton.UPPER_ARM - Skeleton.FOREARM)
        val hip = shoulder - Point(kotlin.math.sin(Math.toRadians(trunk)), kotlin.math.cos(Math.toRadians(trunk))) * Skeleton.TRUNK
        // O braço para cima no limite do ombro (180° do eixo do tronco): com o tronco 2° à frente, ele sobe 2° à
        // frente da vertical; a barra de pendurar fica onde a mão fica.
        val armUp = 180.0
        val hand = shoulder + PoseGeometry.down(armUp - trunk) * (Skeleton.UPPER_ARM + Skeleton.FOREARM)
        val bars = Prop.WallBars(face = face, top = hand.y, wallOnLeft = true, hangReach = hand.x - face)
        fun raise(hipFlexion: Double, knee: Double) = Pose(
            hip = hip,
            trunk = trunk,
            near = Limbs(shoulder = armUp, elbow = 0.0, hip = hipFlexion, knee = knee, ankle = HANG_ANKLE),
            supports = setOf(Support.HANGING_BY_HANDS, Support.BACK_ON_WALL_BARS),
            props = listOf(bars),
        )
        val down = raise(hipFlexion = 0.0, knee = 0.0)
        // Coxa na horizontal: 90° do eixo do tronco mais a inclinação dele; perna na vertical, para baixo.
        val up = raise(hipFlexion = 90.0 + trunk, knee = 90.0)
        return GuideEntry(
            key = "elevacao_joelhos_pendurado_espaldar",
            name = "Elevação de joelhos pendurado na espaldar",
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(down, CORE), GuideStep(up, CORE), GuideStep(down, CORE)),
        )
    }

    // ---- Panturrilha unilateral ----

    /**
     * Panturrilha unilateral com halter (ficha panturrilha_unilateral_halter), de lado, olhando para a direita, de
     * frente para o espaldar: em pé só sobre o pé da frente ([Side.NEAR], o que trabalha, à vista), o halter na mão
     * da frente ao lado do corpo; o pé de trás dobrado para trás (joelho a 90°); a mão de trás numa barra do
     * espaldar, só para o equilíbrio. Só o tornozelo da frente se move ([ankle]): com a ponta do pé presa no chão,
     * subir o calcanhar levanta o corpo todo, reto; a mão de trás fica na mesma barra, e o braço acompanha (alcance).
     * Joelho (5°, sem travar), quadril e tronco parados. Lados separados (bilateral = false).
     * 1. pé deitado no chão; 2. calcanhar levantado, na ponta do pé (tornozelo a −40°); 3. de volta ao chão ("repita
     * do outro lado" é do texto).
     *
     * Pontos de postura:
     * 1. "Corpo reto": visível; tronco e quadril em linha (0°), iguais em todos os passos.
     * 2. "Joelho da perna de apoio estendido, sem travar": visível; joelho a 5°, parado.
     * 3. "Tornozelo subindo reto, sem tombar para os lados": tombar é de frente e não aparece de lado; está nos erros
     * ("Tombar o tornozelo para fora").
     */
    private fun singleLegCalfRaise(): GuideEntry {
        val grip = PoseGeometry.rungs(CALF_BARS).first { it.y < 0.80 }
        fun calf(ankle: Double): Pose {
            // A perna da frente de cima para baixo: coxa na vertical (quadril 0°), perna 5° para trás (o joelho).
            val shin = -CALF_KNEE
            val foot = PoseGeometry.down(shin + 90.0 + ankle)
            // A ponta presa: a sola sob ela no chão.
            val toe = CALF_TOE - Point(foot.y, -foot.x) * Skeleton.ANKLE_HEIGHT
            val ankleAt = toe - foot * Skeleton.FOOT
            val knee = ankleAt - PoseGeometry.down(shin) * Skeleton.SHIN
            val hip = knee + Point(0.0, Skeleton.THIGH)
            val shoulder = hip + Point(0.0, Skeleton.TRUNK)
            val (upper, fore) = Reach.twoLink(shoulder, grip, Skeleton.UPPER_ARM, Skeleton.FOREARM, bendForward = false)
            return Pose(
                hip = hip,
                trunk = 0.0,
                near = Limbs(shoulder = 0.0, elbow = 0.0, hip = 0.0, knee = CALF_KNEE, ankle = ankle),
                far = Limbs(shoulder = upper, elbow = fore - upper, hip = 0.0, knee = 90.0, ankle = 0.0),
                supports = setOf(Support.NEAR_TOES_ON_FLOOR, Support.FAR_HAND_ON_WALL_BARS),
                props = listOf(CALF_BARS, Prop.Dumbbell(Side.NEAR)),
            )
        }
        // Embaixo, o pé deitado: o tornozelo dobra o que a perna inclina.
        val down = calf(ankle = CALF_KNEE)
        val up = calf(ankle = -40.0)
        return GuideEntry(
            key = "panturrilha_unilateral_halter",
            name = "Panturrilha unilateral com halter",
            view = View.SIDE,
            bilateral = false,
            steps = listOf(GuideStep(down, CALF), GuideStep(up, CALF), GuideStep(down, CALF)),
        )
    }

    // ---- Roda abdominal ----

    /**
     * Roda abdominal (ficha roda_abdominal), de lado, olhando para a direita: ajoelhado, os joelhos no chão e as
     * pontas dos pés atrás, com os dedos dobrados; as mãos no eixo da roda, que fica no chão; braços estendidos e
     * costas retas. Movem-se os ombros e o quadril: a função recebe quanto a coxa inclina à frente sobre o joelho
     * ([thighLean]) e a inclinação do tronco ([trunk]); o ombro vai aonde o braço estendido alcança a roda no chão.
     * Joelhos, pernas e pés parados.
     * 1. coxa na vertical, a roda logo abaixo dos ombros (braço na vertical); 2. roda à frente, coxa 45° à frente,
     * tronco quase deitado (80°), o corpo alongado; 3. de volta, a roda perto dos joelhos.
     *
     * Pontos de postura:
     * 1. "Costas retas, sem afundar a barriga": visível; o tronco é reto e o quadril nunca passa da linha do tronco
     * (quadril em flexão em todos os passos).
     * 2. "Braços estendidos": visível; cotovelo a 0°.
     * 3. "Joelhos apoiados no chão": visível; o apoio KNEES_ON_FLOOR.
     * O destaque é o tronco: é o abdômen que trabalha.
     */
    private fun abWheelRollout(): GuideEntry {
        fun rollout(thighLean: Double, trunk: Double): Pose {
            val thigh = -thighLean
            val hip = WHEEL_KNEE - PoseGeometry.down(thigh) * Skeleton.THIGH
            val shoulder = hip + Point(kotlin.math.sin(Math.toRadians(trunk)), kotlin.math.cos(Math.toRadians(trunk))) * Skeleton.TRUNK
            // O braço estendido até o eixo da roda, no chão, à frente.
            val drop = shoulder.y - Skeleton.WHEEL_RADIUS
            val arm = Skeleton.UPPER_ARM + Skeleton.FOREARM
            val wheel = Point(shoulder.x + kotlin.math.sqrt((arm * arm - drop * drop).coerceAtLeast(0.0)), Skeleton.WHEEL_RADIUS)
            val armAlpha = Reach.alpha(shoulder, wheel)
            val legs = Limbs(
                shoulder = armAlpha + trunk,
                elbow = 0.0,
                hip = thigh + trunk,
                knee = thigh - WHEEL_SHIN,
                ankle = WHEEL_FOOT - WHEEL_SHIN - 90.0,
            )
            return Pose(
                hip = hip,
                trunk = trunk,
                near = legs,
                supports = setOf(Support.KNEES_ON_FLOOR),
                props = listOf(Prop.AbWheel(Side.NEAR)),
            )
        }
        // Em cima: o tronco inclinado o bastante para o ombro ficar a um braço estendido acima da roda.
        val start = run {
            val hipY = WHEEL_KNEE.y + Skeleton.THIGH
            val rise = Skeleton.WHEEL_RADIUS + Skeleton.UPPER_ARM + Skeleton.FOREARM - hipY
            rollout(thighLean = 0.0, trunk = Math.toDegrees(kotlin.math.acos(rise / Skeleton.TRUNK)))
        }
        val out = rollout(thighLean = 45.0, trunk = 80.0)
        return GuideEntry(
            key = "roda_abdominal",
            name = "Roda abdominal",
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(start, CORE), GuideStep(out, CORE), GuideStep(start, CORE)),
        )
    }
}
