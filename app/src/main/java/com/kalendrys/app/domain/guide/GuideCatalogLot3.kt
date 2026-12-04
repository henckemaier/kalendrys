package com.kalendrys.app.domain.guide

import kotlin.math.cos
import kotlin.math.sin

/**
 * Lote 3 da B3 (ADR-0005 14.17): supino inclinado com halteres, desenvolvimento sentado com halteres e
 * agachamento goblet com kettlebell. Arquivo próprio (14.18). O motor ganha dois acessórios, cada um com a sua
 * regra e o seu desenho: o banco inclinado ([Prop.InclineBench], com o apoio [Support.SEATED_ON_INCLINE_BENCH]:
 * quadril no assento e costas no encosto) e o kettlebell ([Prop.Kettlebell], junto ao peito, tangente a ele).
 *
 * Critério 4 da 14.17: a função que monta as poses recebe SÓ o que a ficha diz que se move; no goblet, os pés
 * ficam parados no chão e a ficha move tornozelos, joelhos e quadril: a função recebe a inclinação da perna, a da
 * coxa e a do tronco, e tira delas os ângulos.
 */
internal object GuideCatalogLot3 {

    // ---- Bases (antes de [entries]: o objeto inicializa na ordem do arquivo) ----

    /** O tampo do assento do banco inclinado, na altura de um banco reto. */
    private const val SEAT_TOP = 0.25

    /** Supino inclinado: o encosto pouco inclinado ("Deixe o encosto pouco inclinado"), a 30° do chão. */
    private const val INCLINE_TRUNK = -60.0

    /** Desenvolvimento: o encosto quase reto ("Deixe o encosto quase reto"), a 10° da vertical. */
    private const val PRESS_TRUNK = -10.0

    /** Goblet: onde o kettlebell encosta no peito, subindo pelo tronco a partir do quadril. */
    private const val GOBLET_CHEST = 0.20

    private val ARMS = setOf(Segment.UPPER_ARM, Segment.FOREARM)
    private val SHOULDERS = setOf(Segment.UPPER_ARM)
    private val LEGS = setOf(Segment.THIGH)

    val entries: List<GuideEntry> = listOf(inclineBenchPress(), seatedShoulderPress(), gobletSquat())

    private fun up(trunk: Double) = Point(sin(Math.toRadians(trunk)), cos(Math.toRadians(trunk)))

    /**
     * Sentado no banco inclinado com o tronco em [trunk], o quadril em x = [hipX]: o banco (assento até um pouco à
     * frente do quadril, encosto paralelo às costas, [Skeleton.BACK_OFFSET] atrás do tronco, do assento até
     * [backLength] acima do quadril) e as pernas (coxa até o joelho, perna na vertical, pé no chão).
     */
    private class Seated(trunk: Double, hipX: Double, backLength: Double) {
        val hip = Point(hipX, SEAT_TOP + Skeleton.BACK_OFFSET)
        val bench: Prop.InclineBench
        val thigh: Double

        init {
            val u = up(trunk)
            val back = Point(-u.y, u.x)
            val backAtHip = hip + back * Skeleton.BACK_OFFSET
            val backBottom = backAtHip - u * ((backAtHip.y - SEAT_TOP) / u.y)
            bench = Prop.InclineBench(
                seatBack = backBottom.x,
                seatFront = hip.x + 0.12,
                seatTop = SEAT_TOP,
                backTop = hip + u * backLength + back * Skeleton.BACK_OFFSET,
            )
            // Coxa do quadril ao joelho, com a perna na vertical até o tornozelo no chão.
            thigh = Math.toDegrees(kotlin.math.acos((hip.y - Skeleton.ANKLE_HEIGHT - Skeleton.SHIN) / Skeleton.THIGH))
        }

        fun pose(trunk: Double, shoulder: Double, elbow: Double) = Pose(
            hip = hip,
            trunk = trunk,
            near = Limbs(shoulder = shoulder, elbow = elbow, hip = thigh + trunk, knee = thigh, ankle = 0.0),
            supports = setOf(Support.SEATED_ON_INCLINE_BENCH, Support.FEET_ON_FLOOR),
            props = listOf(bench, Prop.Dumbbell(Side.FAR), Prop.Dumbbell(Side.NEAR)),
        )
    }

    // ---- Supino inclinado ----

    /**
     * Supino inclinado com halteres (ficha supino_inclinado_halteres), de lado, cabeça à esquerda: costas, cabeça e
     * quadril no banco inclinado (encosto a 30° do chão), pés no chão. Movem-se os ombros e os cotovelos
     * ([shoulder], [elbow]); o resto é o mesmo em todos os passos.
     * 1. braços estendidos na vertical, sem travar os cotovelos (5°), halteres acima do alto do peito;
     * 2. cotovelos dobrados (120°), o braço na linha do tronco e o antebraço na vertical: halteres ao lado do alto
     * do peito; 3. braços estendidos de novo.
     *
     * Pontos de postura:
     * 1. "Costas e quadril apoiados no banco": visível; o apoio SEATED_ON_INCLINE_BENCH (quadril no assento, costas
     * no encosto).
     * 2. "Pés firmes no chão": visível; o apoio FEET_ON_FLOOR.
     * 3. "Punhos retos, acima dos cotovelos": visível; sem articulação de punho, e embaixo o antebraço na vertical,
     * a mão acima do cotovelo.
     */
    private fun inclineBenchPress(): GuideEntry {
        val seated = Seated(INCLINE_TRUNK, hipX = 0.75, backLength = Skeleton.TRUNK + Skeleton.NECK + 2 * Skeleton.HEAD_HALF_HEIGHT)
        fun press(shoulder: Double, elbow: Double) = seated.pose(INCLINE_TRUNK, shoulder, elbow)
        // Braço na vertical: 90° mais a inclinação do encosto em relação ao chão.
        val up = press(shoulder = 120.0, elbow = 5.0)
        val down = press(shoulder = 0.0, elbow = 120.0)
        return GuideEntry(
            key = "supino_inclinado_halteres",
            name = "Supino inclinado com halteres",
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(up, ARMS), GuideStep(down, ARMS), GuideStep(up, ARMS)),
        )
    }

    // ---- Desenvolvimento sentado ----

    /**
     * Desenvolvimento sentado com halteres (ficha desenvolvimento_sentado_halteres), de lado, olhando para a
     * direita: sentado no banco com o encosto quase reto (10° da vertical), costas no encosto, pés no chão. Movem-se
     * os ombros e os cotovelos ([shoulder], [elbow]). De lado, o braço aberto para o lado não tem comprimento (sem
     * encurtamento na vista de lado): o cotovelo aparece abaixo da mão, um pouco à frente do ombro.
     * 1. halteres na altura dos ombros, cotovelos dobrados (145°) abaixo das mãos; 2. braços estendidos acima da
     * cabeça, sem travar os cotovelos (5°), halteres acima dos ombros; 3. de volta à altura dos ombros.
     *
     * Pontos de postura:
     * 1. "Costas apoiadas no encosto o tempo todo": visível; o apoio SEATED_ON_INCLINE_BENCH em todos os passos.
     * 2. "Punhos retos, acima dos cotovelos": visível; sem articulação de punho, e embaixo a mão acima do cotovelo.
     * 3. "Pescoço reto, olhar para a frente": visível; pescoço em 0°.
     */
    private fun seatedShoulderPress(): GuideEntry {
        val seated = Seated(PRESS_TRUNK, hipX = 0.60, backLength = Skeleton.TRUNK + 0.06)
        fun press(shoulder: Double, elbow: Double) = seated.pose(PRESS_TRUNK, shoulder, elbow)
        val down = press(shoulder = 15.0, elbow = 145.0)
        val up = press(shoulder = 165.0, elbow = 5.0)
        return GuideEntry(
            key = "desenvolvimento_sentado_halteres",
            name = "Desenvolvimento sentado com halteres",
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(down, SHOULDERS), GuideStep(up, SHOULDERS), GuideStep(down, SHOULDERS)),
        )
    }

    // ---- Agachamento goblet ----

    /**
     * Agachamento goblet com kettlebell (ficha agachamento_goblet_kettlebell), de lado, olhando para a direita: pés
     * inteiros no chão, parados; o kettlebell seguro pelas duas mãos junto ao peito, tangente a ele (contato sem
     * sobreposição, 14.11), no mesmo lugar do tronco em todos os passos (os braços têm os mesmos ângulos em relação
     * ao tronco). Movem-se os tornozelos, os joelhos e o quadril: a função recebe a inclinação da perna ([shin]), a
     * da coxa ([thigh]) e a do tronco ([trunk]), todas a partir da vertical, e tira delas os ângulos.
     * 1. em pé; 2. embaixo: quadril para trás e para baixo, coxa quase na horizontal, joelhos à frente (perna a 28°),
     * tronco inclinado 38° e reto, o centro de massa sobre os pés; 3. em pé de novo.
     *
     * Pontos de postura:
     * 1. "Costas retas e peito aberto": visível; o tronco é um segmento reto e o pescoço fica em linha (0°); "peito
     * aberto" também está nos erros ("Arredondar as costas").
     * 2. "Joelhos na direção dos dedos dos pés": de lado, o joelho vai à frente sobre o pé; "para dentro" é de frente
     * e está nos erros ("Deixar os joelhos caírem para dentro").
     * 3. "Calcanhares no chão": visível; o apoio FEET_ON_FLOOR (calcanhar e ponta no chão).
     */
    private fun gobletSquat(): GuideEntry {
        val ankle = Point(0.60, Skeleton.ANKLE_HEIGHT)
        // Os braços, no tronco (tronco na vertical, quadril na origem): a mão na alça, com o corpo do kettlebell
        // logo abaixo e tangente à frente do peito.
        val bellFront = Skeleton.halfWidth(View.SIDE, Segment.TRUNK, GOBLET_CHEST / Skeleton.TRUNK) + Skeleton.KETTLEBELL_RADIUS
        val grip = Point(bellFront, GOBLET_CHEST + Skeleton.KETTLEBELL_RADIUS + Skeleton.KETTLEBELL_HANDLE)
        val (upper, fore) = Reach.twoLink(Point(0.0, Skeleton.TRUNK), grip, Skeleton.UPPER_ARM, Skeleton.FOREARM, bendForward = false)
        fun squat(shin: Double, thigh: Double, trunk: Double): Pose {
            val knee = ankle - PoseGeometry.down(shin) * Skeleton.SHIN
            val hip = knee - PoseGeometry.down(thigh) * Skeleton.THIGH
            return Pose(
                hip = hip,
                trunk = trunk,
                near = Limbs(shoulder = upper, elbow = fore - upper, hip = thigh + trunk, knee = thigh - shin, ankle = -shin),
                supports = setOf(Support.FEET_ON_FLOOR),
                props = listOf(Prop.Kettlebell(Side.NEAR)),
            )
        }
        val standing = squat(shin = 0.0, thigh = 0.0, trunk = 0.0)
        val bottom = squat(shin = -28.0, thigh = 78.0, trunk = 38.0)
        return GuideEntry(
            key = "agachamento_goblet_kettlebell",
            name = "Agachamento goblet com kettlebell",
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(standing, LEGS), GuideStep(bottom, LEGS), GuideStep(standing, LEGS)),
        )
    }
}
