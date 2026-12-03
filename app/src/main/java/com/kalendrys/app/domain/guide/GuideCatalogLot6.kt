package com.kalendrys.app.domain.guide

import kotlin.math.cos

/**
 * Lote 6 da B3 (ADR-0005 14.17): crucifixo invertido com halteres e abdutora, os dois de frente, com o encurtamento
 * ([Pose.trunkDepth], [Limbs.thighDepth] e os outros). Arquivo próprio (14.18). O motor ganha a cadeira vista de frente
 * ([Prop.FrontMachineChair], com as almofadas e os apoios dos pés) e os apoios [Support.SEATED_ON_FRONT_MACHINE] e
 * [Support.FEET_ON_FOOTRESTS].
 *
 * Critério 4 da 14.17: a função que monta as poses recebe SÓ o que a ficha diz que se move.
 */
internal object GuideCatalogLot6 {

    // ---- Bases (antes de [entries]: o objeto inicializa na ordem do arquivo) ----

    /** Crucifixo: o tronco inclinado à frente, 60° para quem vê, parado; o pescoço em linha com ele. */
    private const val FLY_TRUNK = 60.0

    /** Crucifixo: joelhos levemente dobrados e quadril para trás: a coxa 20° para quem vê, a perna 10° para longe. */
    private const val FLY_THIGH = 20.0
    private const val FLY_SHIN = -10.0

    /** Crucifixo: a mesma leve dobra dos cotovelos em todos os passos ("Mantenha a mesma dobra nos cotovelos"). */
    private const val FLY_ELBOW = 8.0

    /** Abdutora: o tampo do assento; a bacia nele. */
    private const val ABDUCTOR_SEAT = 0.30

    /** Abdutora: os braços descem ao lado do corpo até as alças, ao lado do assento. */
    private const val ABDUCTOR_ARM = 12.0

    private val SHOULDERS = setOf(Segment.UPPER_ARM)
    private val LEGS = setOf(Segment.THIGH)

    val entries: List<GuideEntry> = listOf(reverseFly(), abductor())

    // ---- Crucifixo invertido ----

    /**
     * Crucifixo invertido com halteres (ficha crucifixo_invertido_halteres), DE FRENTE: em pé, joelhos levemente
     * dobrados e quadril para trás, o tronco inclinado à frente com as costas retas (60° para quem vê: ele aparece
     * encurtado, e a cabeça, em linha com ele, vem na frente do tronco). Os braços pendem na vertical, no plano do
     * desenho; os halteres de ponta (palmas uma para a outra). Só os ombros se movem ([abduction]): os braços abrem
     * para os lados, com a mesma leve dobra dos cotovelos.
     * 1. halteres abaixo dos ombros (5°); 2. braços abertos até a altura dos ombros (90°); 3. de volta abaixo dos ombros.
     *
     * Pontos de postura:
     * 1. "Costas retas": visível; o tronco é uma forma reta, só encurtada.
     * 2. "Tronco parado na mesma inclinação": visível; a mesma profundidade em todos os passos.
     * 3. "Pescoço reto, olhar para o chão": visível; o pescoço em linha com o tronco (0°), a cabeça seguindo a
     * inclinação dele.
     */
    private fun reverseFly(): GuideEntry {
        val legs = Skeleton.THIGH * cos(Math.toRadians(FLY_THIGH)) + Skeleton.SHIN * cos(Math.toRadians(FLY_SHIN))
        fun fly(abduction: Double) = Pose(
            hip = Point(0.70, Skeleton.ANKLE_HEIGHT + legs),
            trunk = 0.0,
            near = Limbs(
                shoulder = abduction,
                elbow = FLY_ELBOW,
                hip = 0.0,
                knee = 0.0,
                ankle = 0.0,
                thighDepth = FLY_THIGH,
                shinDepth = FLY_SHIN,
            ),
            supports = setOf(Support.FEET_ON_FLOOR),
            props = listOf(Prop.Dumbbell(Side.FAR), Prop.Dumbbell(Side.NEAR)),
            view = View.FRONT,
            trunkDepth = FLY_TRUNK,
        )
        val down = fly(abduction = 5.0)
        val open = fly(abduction = 90.0)
        return GuideEntry(
            key = "crucifixo_invertido_halteres",
            name = "Crucifixo invertido com halteres",
            view = View.FRONT,
            bilateral = true,
            steps = listOf(GuideStep(down, SHOULDERS), GuideStep(open, SHOULDERS), GuideStep(down, SHOULDERS)),
        )
    }

    // ---- Abdutora ----

    /**
     * Abdutora (ficha abdutora), DE FRENTE: sentado no aparelho, a bacia no assento, as costas no encosto (atrás do
     * tronco), os pés nos apoios e as almofadas do lado de fora dos joelhos; as mãos nas alças, ao lado do assento.
     * As coxas apontam para quem vê: juntas, aparecem de ponta, como a junta (encurtamento). Movem-se os quadris,
     * abrindo as pernas ([opening], a abertura para o lado): a coxa fica na horizontal, para o lado no plano, e sai
     * dele o que não abriu (90° menos a abertura); a perna desce na vertical até o apoio do pé.
     * 1. pernas juntas; 2. pernas abertas (40°, "até onde for confortável"); 3. de volta, juntas.
     *
     * Pontos de postura:
     * 1. "Costas apoiadas no encosto": visível; o encosto atrás do tronco, até acima dos ombros (apoio
     * SEATED_ON_FRONT_MACHINE).
     * 2. "Quadril no assento": visível; a bacia no tampo do assento (o mesmo apoio).
     * 3. "As duas pernas abrem e fecham juntas": visível; os dois lados iguais (bilateral).
     */
    private fun abductor(): GuideEntry {
        val hip = Point(0.70, ABDUCTOR_SEAT + Skeleton.PELVIS_DROP)
        val shoulder = hip.y + Skeleton.TRUNK
        val chair = Prop.FrontMachineChair(
            center = hip.x,
            seatTop = ABDUCTOR_SEAT,
            backTop = shoulder + 0.06,
            // O pé no apoio: a coxa na horizontal e a perna na vertical, o tornozelo uma perna abaixo do quadril.
            footTop = hip.y - Skeleton.SHIN - Skeleton.ANKLE_HEIGHT,
        )
        fun abduct(opening: Double) = Pose(
            hip = hip,
            trunk = 0.0,
            near = Limbs(
                shoulder = ABDUCTOR_ARM,
                elbow = 0.0,
                hip = 90.0,
                knee = 90.0,
                ankle = 0.0,
                thighDepth = 90.0 - opening,
            ),
            supports = setOf(Support.SEATED_ON_FRONT_MACHINE, Support.FEET_ON_FOOTRESTS),
            props = listOf(chair),
            view = View.FRONT,
        )
        val together = abduct(opening = 0.0)
        val open = abduct(opening = 40.0)
        return GuideEntry(
            key = "abdutora",
            name = "Abdutora",
            view = View.FRONT,
            bilateral = true,
            steps = listOf(GuideStep(together, LEGS), GuideStep(open, LEGS), GuideStep(together, LEGS)),
        )
    }
}
