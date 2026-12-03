package com.kalendrys.app.domain.guide

import kotlin.math.cos
import kotlin.math.sin

/**
 * Lote 6 da B3 (ADR-0005 14.17): crucifixo invertido com halteres, de lado, com os braços saindo do plano (14.32,
 * aprovado na 14.34), e abdutora, de frente, com o encurtamento ([Pose.trunkDepth], [Limbs.thighDepth] e os outros).
 * Arquivo próprio (14.18). O motor ganha a cadeira vista de frente ([Prop.FrontMachineChair], com as almofadas e os
 * apoios dos pés) e os apoios [Support.SEATED_ON_FRONT_MACHINE] e [Support.FEET_ON_FOOTRESTS].
 *
 * Critério 4 da 14.17: a função que monta as poses recebe SÓ o que a ficha diz que se move.
 */
internal object GuideCatalogLot6 {

    // ---- Bases (antes de [entries]: o objeto inicializa na ordem do arquivo) ----

    /**
     * Crucifixo, de lado (14.32, alternativa A): a dobra no quadril do terra romeno embaixo, parada: tronco a 70°,
     * coxa a 27° e joelhos a 15°, com o tornozelo em x = 0,50 e o pé no chão.
     */
    private const val FLY_TRUNK = 70.0
    private const val FLY_THIGH = 27.0
    private const val FLY_KNEE = 15.0

    /**
     * Crucifixo: a mesma leve dobra dos cotovelos em todos os passos ("Mantenha a mesma dobra nos cotovelos"): o
     * antebraço abre 8° menos que o braço.
     */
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
     * Crucifixo invertido com halteres (ficha crucifixo_invertido_halteres), DE LADO (14.32, alternativa A, aprovada
     * na 14.34: a vista de frente não se leu na captura), olhando para a direita: a dobra no quadril do terra romeno, joelhos
     * levemente dobrados, costas retas, pescoço em linha com o tronco. Os braços pendem na vertical; abrir para os
     * lados é sair do plano do desenho: o braço da frente para quem vê, o de trás para longe, com o mesmo número
     * ([opening], a abertura), e cada um aparece encurtado; o braço na horizontal, de ponta, vira a junta. Os
     * halteres de lado (palmas uma para a outra). Só os ombros se movem ([opening]), com a mesma dobra nos cotovelos.
     * 1. braços na vertical, halteres abaixo dos ombros; 2. braços abertos até a altura dos ombros (90°); 3. de volta.
     *
     * Pontos de postura:
     * 1. "Costas retas": visível; o tronco é uma forma reta.
     * 2. "Tronco parado na mesma inclinação": visível; o tronco e as pernas iguais em todos os passos.
     * 3. "Pescoço reto, olhar para o chão": visível; o pescoço em linha com o tronco (0°), o rosto para o chão.
     */
    private fun reverseFly(): GuideEntry {
        val shin = FLY_THIGH - FLY_KNEE
        val hip = Point(
            0.50 - Skeleton.THIGH * sin(Math.toRadians(FLY_THIGH)) - Skeleton.SHIN * sin(Math.toRadians(shin)),
            Skeleton.ANKLE_HEIGHT + Skeleton.THIGH * cos(Math.toRadians(FLY_THIGH)) + Skeleton.SHIN * cos(Math.toRadians(shin)),
        )
        fun fly(opening: Double) = Pose(
            hip = hip,
            trunk = FLY_TRUNK,
            // O braço na vertical no plano (o ombro igual à inclinação do tronco); a abertura é a profundidade.
            near = Limbs(
                shoulder = FLY_TRUNK,
                elbow = 0.0,
                hip = FLY_THIGH + FLY_TRUNK,
                knee = FLY_KNEE,
                ankle = -shin,
                upperArmDepth = opening,
                forearmDepth = opening - FLY_ELBOW,
            ),
            supports = setOf(Support.FEET_ON_FLOOR),
            props = listOf(Prop.Dumbbell(Side.FAR, grip = DumbbellGrip.SIDE_ON), Prop.Dumbbell(Side.NEAR, grip = DumbbellGrip.SIDE_ON)),
        )
        val down = fly(opening = 0.0)
        val open = fly(opening = 90.0)
        return GuideEntry(
            key = "crucifixo_invertido_halteres",
            name = "Crucifixo invertido com halteres",
            view = View.SIDE,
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
