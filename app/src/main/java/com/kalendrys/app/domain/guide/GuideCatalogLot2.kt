package com.kalendrys.app.domain.guide

import kotlin.math.cos
import kotlin.math.sin

/**
 * Lote 2 da B3 (ADR-0005 14.17): remada unilateral no banco, agachamento búlgaro com halteres e elevação de
 * quadril com halter no banco. Arquivo próprio (14.18). O motor ganha os apoios no banco ([Support]): joelho e
 * mão no banco, com um pé só no chão; peito do pé de trás no banco; costas na borda do banco. O desenho não muda
 * (o banco é o reto de sempre).
 *
 * Critério 4 da 14.17: a função que monta as poses recebe SÓ o que a ficha diz que se move. Quando a ficha prende
 * uma ponta (o pé no chão, o pé no banco, as costas na borda) e move o quadril, os ângulos das juntas do meio
 * saem do alcance de dois segmentos ([Reach]): mudam porque o quadril muda, e o que está preso fica no lugar.
 * Exercício de um lado só: o lado que trabalha é o da frente ([Side.NEAR]), à vista; o de trás ([Side.FAR]) é o
 * que apoia, igual em todos os passos.
 */
internal object GuideCatalogLot2 {

    // ---- Bases (antes de [entries]: o objeto inicializa na ordem do arquivo) ----

    /** Remada: banco reto sob o joelho e a mão de trás; o pé do joelho no banco sai da ponta dele. */
    private val ROW_BENCH = Prop.FlatBench(left = 0.49, right = 1.10, top = 0.25)

    /** Remada: tronco quase paralelo ao chão (70° da vertical), parado em todos os passos. */
    private const val ROW_TRUNK = 70.0

    /** Búlgaro: banco reto atrás; o peito do pé de trás em cima dele, perto da ponta: a perna desce na frente dela. */
    private val SPLIT_BENCH = Prop.FlatBench(left = 0.02, right = 0.31, top = 0.25)

    /** Búlgaro: o tornozelo de trás no banco e o da frente no chão, a cerca de um passo largo um do outro. */
    private val REAR_ANKLE = Point(0.30, 0.25 + Skeleton.INSTEP)
    private val FRONT_ANKLE = Point(0.82, Skeleton.ANKLE_HEIGHT)

    /**
     * Búlgaro: o pé de trás, ponta para trás e para baixo, a −62°: com o pé mais deitado, o tornozelo passaria do
     * limite (−50°) em pé; mais em pé, a ponta desceria abaixo da tábua.
     */
    private const val REAR_FOOT = -62.0

    /** Búlgaro: tronco levemente inclinado à frente, parado. */
    private const val SPLIT_TRUNK = 8.0

    /** Elevação de quadril: banco reto visto da ponta, de lado para as costas; a quina da frente é a borda. */
    private val THRUST_BENCH = Prop.FlatBench(left = 0.22, right = 0.40, top = 0.22)

    /** Onde a borda encosta nas costas: a esta distância do quadril, subindo pelo tronco (parte de cima). */
    private const val THRUST_CONTACT = 0.24

    /** Queixo levemente baixo: o pescoço dobrado para a frente, parado. */
    private const val THRUST_NECK = 20.0

    private val ARMS = setOf(Segment.UPPER_ARM)
    private val LEGS = setOf(Segment.THIGH)

    val entries: List<GuideEntry> = listOf(oneArmRow(), bulgarianSplitSquat(), hipThrust())

    private fun trunkUp(trunk: Double) = Point(sin(Math.toRadians(trunk)), cos(Math.toRadians(trunk)))

    /**
     * Ângulos de uma perna cujo pé fica DEITADO NO CHÃO, do [hip] ao tornozelo em [ankle], com o tronco em [trunk]:
     * coxa e perna pelo alcance; o tornozelo dobra o que a perna inclina, para o pé ficar no chão.
     */
    private fun legToFloor(hip: Point, ankle: Point, trunk: Double): Triple<Double, Double, Double> {
        val (thigh, shin) = Reach.twoLink(hip, ankle, Skeleton.THIGH, Skeleton.SHIN)
        return Triple(thigh + trunk, thigh - shin, -shin)
    }

    // ---- Remada unilateral no banco ----

    /**
     * Remada unilateral no banco (ficha remada_unilateral_banco), de lado, olhando para a direita. O joelho e a mão
     * de trás ([Side.FAR]) no banco, o pé da frente ([Side.NEAR]) no chão; o halter na mão da frente. Só o ombro e o
     * cotovelo do braço da frente se movem ([nearShoulder], [nearElbow]); tronco (70° da vertical), pernas, braço de
     * apoio e cabeça ficam iguais em todos os passos. Lados separados (bilateral = false).
     * 1. braço estendido para baixo, halter sob o ombro; 2. cotovelo puxado para trás e para cima, antebraço na
     * vertical, halter perto da cintura; 3. braço estendido de novo ("repita do outro lado" é do texto).
     *
     * Pontos de postura:
     * 1. "Costas retas": visível; o tronco é um segmento reto.
     * 2. "Tronco parado, sem girar": visível; o tronco é o mesmo em todos os passos (girar não aparece de lado; está
     * nos erros, "Girar o tronco para subir o peso").
     * 3. "Ombro longe da orelha": o boneco não sobe o ombro (a distância do ombro à cabeça é fixa); dito nos erros
     * ("Subir o ombro em direção à orelha").
     * O destaque (braço) é por segmento: o braço de apoio também fica na cor primária, apagado como o lado de trás.
     */
    private fun oneArmRow(): GuideEntry {
        val bench = ROW_BENCH
        val shinHalf = Skeleton.widths(View.SIDE, Segment.SHIN)
        // A perna de trás: coxa na vertical (quadril = tronco), joelho a 90° e a perna deitada no tampo, para trás;
        // o pé cai da ponta do banco.
        val knee = Point(0.75, bench.top + shinHalf.start / 2)
        val hip = knee + Point(0.0, Skeleton.THIGH)
        val farLeg = Triple(ROW_TRUNK, 90.0, -45.0)
        // O pé da frente no chão, um pouco à frente do quadril.
        val nearLeg = legToFloor(hip, Point(hip.x + 0.03, Skeleton.ANKLE_HEIGHT), ROW_TRUNK)
        // A mão de trás espalmada no tampo, um pouco à frente do ombro.
        val shoulder = hip + trunkUp(ROW_TRUNK) * Skeleton.TRUNK
        val (upper, fore) = Reach.twoLink(
            shoulder, Point(shoulder.x + 0.02, bench.top + Skeleton.HAND_RADIUS), Skeleton.UPPER_ARM, Skeleton.FOREARM, bendForward = false,
        )
        val farArm = (upper + ROW_TRUNK) to (fore - upper)
        fun row(nearShoulder: Double, nearElbow: Double) = Pose(
            hip = hip,
            trunk = ROW_TRUNK,
            near = Limbs(nearShoulder, nearElbow, nearLeg.first, nearLeg.second, nearLeg.third),
            far = Limbs(farArm.first, farArm.second, farLeg.first, farLeg.second, farLeg.third),
            supports = setOf(Support.NEAR_FOOT_ON_FLOOR, Support.FAR_KNEE_AND_HAND_ON_BENCH),
            props = listOf(bench, Prop.Dumbbell(Side.NEAR)),
        )
        // Embaixo: o braço na vertical (ombro = inclinação do tronco). Em cima: o braço para trás e um pouco para
        // cima (a −110° da vertical), o antebraço de volta à vertical.
        val down = row(nearShoulder = ROW_TRUNK, nearElbow = 0.0)
        val up = row(nearShoulder = ROW_PULL + ROW_TRUNK, nearElbow = -ROW_PULL)
        return GuideEntry(
            key = "remada_unilateral_banco",
            name = "Remada unilateral no banco",
            view = View.SIDE,
            bilateral = false,
            steps = listOf(GuideStep(down, ARMS), GuideStep(up, ARMS), GuideStep(down, ARMS)),
        )
    }

    /** Remada, em cima: o ângulo do braço a partir da vertical para baixo (para trás e um pouco para cima). */
    private const val ROW_PULL = -110.0

    // ---- Agachamento búlgaro ----

    /**
     * Agachamento búlgaro com halteres (ficha agachamento_bulgaro_halteres), de lado, olhando para a direita, de
     * costas para o banco: a perna da frente ([Side.NEAR], a que trabalha, à vista) com o pé inteiro no chão; o peito
     * do pé de trás ([Side.FAR]) no banco. Só o quadril se move ([hip]); os joelhos e os quadris dobram pelo alcance
     * até os dois pés, que ficam parados (o tornozelo da frente acompanha a perna para o pé ficar deitado no chão; o
     * de trás, para o pé ficar no banco). Tronco (8° à frente) e braços, com os halteres ao lado do corpo, parados.
     * Lados separados (bilateral = false): cada perna tem o seu papel.
     * 1. em pé, perna da frente quase estendida; 2. embaixo, joelho da frente dobrado (cerca de 90°) e o de trás
     * perto do chão, sem tocá-lo; 3. em pé de novo ("repita do outro lado" é do texto).
     *
     * Pontos de postura:
     * 1. "Joelho da frente na direção dos dedos do pé": de lado, o joelho fica sobre o pé (entre o calcanhar e a
     * ponta), visível; "para dentro" é de frente e está nos erros ("Deixar o joelho da frente cair para dentro").
     * 2. "Pé da frente inteiro apoiado no chão": visível; o apoio NEAR_FOOT_ON_FLOOR (calcanhar e ponta no chão).
     * 3. "Tronco firme, sem girar": visível; o tronco é o mesmo em todos os passos.
     */
    private fun bulgarianSplitSquat(): GuideEntry {
        fun split(hip: Point): Pose {
            val front = legToFloor(hip, FRONT_ANKLE, SPLIT_TRUNK)
            val (thigh, shin) = Reach.twoLink(hip, REAR_ANKLE, Skeleton.THIGH, Skeleton.SHIN)
            return Pose(
                hip = hip,
                trunk = SPLIT_TRUNK,
                near = Limbs(0.0, 0.0, front.first, front.second, front.third),
                far = Limbs(0.0, 0.0, thigh + SPLIT_TRUNK, thigh - shin, REAR_FOOT - shin - 90.0),
                supports = setOf(Support.NEAR_FOOT_ON_FLOOR, Support.FAR_FOOT_ON_BENCH),
                props = listOf(SPLIT_BENCH, Prop.Dumbbell(Side.FAR), Prop.Dumbbell(Side.NEAR)),
            )
        }
        val standing = split(hip = Point(0.56, 0.455))
        val bottom = split(hip = Point(0.60, 0.30))
        return GuideEntry(
            key = "agachamento_bulgaro_halteres",
            name = "Agachamento búlgaro com halteres",
            view = View.SIDE,
            bilateral = false,
            steps = listOf(GuideStep(standing, LEGS), GuideStep(bottom, LEGS), GuideStep(standing, LEGS)),
        )
    }

    // ---- Elevação de quadril ----

    /**
     * Elevação de quadril com halter no banco (ficha elevacao_quadril_halter_banco), de lado: a parte de cima das
     * costas na borda do banco (à esquerda), pés no chão à direita. Só o quadril se move: com as costas presas na
     * borda e os pés parados no chão, subir o quadril é girar o tronco sobre a borda, então a função recebe a
     * inclinação do tronco ([trunk]) e tira dela o quadril (a borda tangente às costas, [THRUST_CONTACT] acima dele)
     * e as pernas (alcance até o tornozelo parado). O halter fica sobre o quadril, seguro pelas duas mãos: os braços
     * têm os mesmos ângulos em relação ao tronco em todos os passos. Pescoço a 20°, parado.
     * 1. sentado no chão, tronco a −34° (o quadril encosta no chão); 2. quadril em cima, tronco na horizontal,
     * alinhado com as coxas, joelhos a 90°; 3. de volta embaixo.
     *
     * Pontos de postura:
     * 1. "Queixo levemente baixo, olhar para a frente": visível; o pescoço dobrado 20° para a frente.
     * 2. "Pés inteiros no chão": visível; o apoio FEET_ON_FLOOR (calcanhar e ponta no chão nos dois passos).
     * 3. "Costas sem arquear no alto": visível; em cima o tronco é reto e fica em linha com as coxas (quadril a 0°,
     * sem passar).
     */
    private fun hipThrust(): GuideEntry {
        val corner = Point(THRUST_BENCH.right, THRUST_BENCH.top)
        val half = Skeleton.halfWidth(View.SIDE, Segment.TRUNK, THRUST_CONTACT / Skeleton.TRUNK)
        fun hipAt(trunk: Double): Point {
            val up = trunkUp(trunk)
            // As costas: o lado de trás do tronco, o eixo girado para trás.
            val back = Point(-up.y, up.x)
            return corner - back * half - up * THRUST_CONTACT
        }
        // Os pés ficam onde estão em cima: coxa na horizontal e perna na vertical.
        val ankle = hipAt(-90.0) + Point(Skeleton.THIGH, Skeleton.ANKLE_HEIGHT - hipAt(-90.0).y)
        // Os braços, no tronco: a mão sobre o quadril, à frente dele (forma do tronco mais o halter).
        val (upper, fore) = Reach.twoLink(
            Point(0.0, Skeleton.TRUNK), Point(0.115, 0.02), Skeleton.UPPER_ARM, Skeleton.FOREARM, bendForward = false,
        )
        fun bridge(trunk: Double): Pose {
            val hip = hipAt(trunk)
            val leg = legToFloor(hip, ankle, trunk)
            val limbs = Limbs(upper, fore - upper, leg.first, leg.second, leg.third)
            return Pose(
                hip = hip,
                trunk = trunk,
                neck = THRUST_NECK,
                near = limbs,
                supports = setOf(Support.FEET_ON_FLOOR, Support.UPPER_BACK_ON_BENCH_EDGE),
                props = listOf(THRUST_BENCH, Prop.Dumbbell(Side.NEAR)),
            )
        }
        val seated = bridge(trunk = -34.0)
        val up = bridge(trunk = -90.0)
        return GuideEntry(
            key = "elevacao_quadril_halter_banco",
            name = "Elevação de quadril com halter no banco",
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(seated, LEGS), GuideStep(up, LEGS), GuideStep(seated, LEGS)),
        )
    }
}
