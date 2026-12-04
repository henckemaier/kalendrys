package com.kalendrys.app.domain.guide

import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/**
 * Lote 5 da B3 (ADR-0005 14.17): flexora sentada, puxada frontal e remada baixa sentada. Arquivo próprio (14.18).
 * O motor ganha: a cadeira de máquina com o lado do rolo declarado ([RollerSide], 14.19 O2: na flexora o rolo fica
 * ATRÁS da perna, e o contato confere o lado declarado), o rolo das coxas, a plataforma dos pés (com o apoio
 * [Support.FEET_ON_PLATE]) e o cabo com barra ou puxador ([Prop.Cable]: o cabo não passa pela cabeça nem pelo
 * tronco). A extensora continua com o rolo na frente, sem mudança.
 *
 * Critério 4 da 14.17: a função que monta as poses recebe SÓ o que a ficha diz que se move; onde a mão vai a um
 * ponto (a barra no queixo, o puxador na barriga) os ângulos saem do alcance ([Reach]).
 */
internal object GuideCatalogLot5 {

    // ---- Bases (antes de [entries]: o objeto inicializa na ordem do arquivo) ----

    /** Flexora: o mesmo assento e o mesmo tronco da extensora (assento alto, encosto 10° para trás). */
    private const val CURL_SEAT = 0.42
    private const val CURL_TRUNK = -10.0

    /** Puxada: tronco levemente inclinado para trás, parado. */
    private const val PULLDOWN_TRUNK = -15.0

    /** Puxada: o braço estendido para cima, um pouco à frente da vertical (a barra à frente do rosto). */
    private const val PULLDOWN_ARM = 172.0

    /** Puxada: a coluna do cabo, à frente da pessoa, além das pontas dos pés (14.28 A1). */
    private const val PULLDOWN_COLUMN = 1.0

    /** Assento na altura de um banco, para a puxada; baixo, para a remada. */
    private const val PULLDOWN_SEAT = 0.25
    private const val ROW_SEAT = 0.12

    private val LEGS = setOf(Segment.THIGH)
    private val ARMS = setOf(Segment.UPPER_ARM)

    val entries: List<GuideEntry> = listOf(seatedLegCurl(), latPulldown(), seatedCableRow())

    private fun up(trunk: Double) = Point(sin(Math.toRadians(trunk)), cos(Math.toRadians(trunk)))

    /** A frente do tronco inclinado [trunk]: o eixo dele girado para a frente. */
    private fun front(trunk: Double) = Point(cos(Math.toRadians(trunk)), -sin(Math.toRadians(trunk)))

    // ---- Flexora sentada ----

    /**
     * Flexora sentada (ficha flexora_sentada), de lado, olhando para a direita, como a extensora: costas no encosto,
     * quadril no assento, coxas na horizontal presas pelo rolo de cima, os joelhos no eixo do aparelho; o rolo de
     * baixo ATRÁS das pernas, perto dos calcanhares, tangente a elas (14.19 O2); as mãos nas alças. Só os joelhos se
     * movem ([knee]).
     * 1. pernas estendidas (5°), o rolo sob os calcanhares; 2. joelhos dobrados (110°), o rolo levado para baixo e para
     * trás, sob o assento; 3. pernas estendidas de novo.
     *
     * Pontos de postura:
     * 1. "Joelhos alinhados com o ponto em que o aparelho gira": visível; o joelho no eixo (apoio SEATED_ON_MACHINE).
     * 2. "Costas apoiadas no encosto": visível; o mesmo apoio.
     * 3. "Quadril no assento, sem levantar": visível; o mesmo apoio, e o quadril parado.
     */
    private fun seatedLegCurl(): GuideEntry {
        val hip = Point(0.50, CURL_SEAT + Skeleton.BACK_OFFSET)
        val u = up(CURL_TRUNK)
        val back = Point(-u.y, u.x)
        val backAtHip = hip + back * Skeleton.BACK_OFFSET
        val backBottom = backAtHip - u * ((backAtHip.y - CURL_SEAT) / u.y)
        val hipAngle = 90.0 + CURL_TRUNK
        val pivot = hip + PoseGeometry.down(-CURL_TRUNK + hipAngle) * Skeleton.THIGH
        val chair = Prop.MachineChair(
            seatBack = backBottom.x,
            seatFront = 0.70,
            seatTop = CURL_SEAT,
            backTop = hip + u * (Skeleton.TRUNK + 0.06) + back * Skeleton.BACK_OFFSET,
            pivot = pivot,
            pad = RollerSide.BACK,
            thighPad = true,
        )
        fun curl(knee: Double) = Pose(
            hip = hip,
            trunk = CURL_TRUNK,
            near = Limbs(shoulder = -10.0, elbow = 20.0, hip = hipAngle, knee = knee, ankle = 0.0),
            supports = setOf(Support.SEATED_ON_MACHINE),
            props = listOf(chair),
        )
        val extended = curl(knee = 5.0)
        val bent = curl(knee = 110.0)
        return GuideEntry(
            key = "flexora_sentada",
            name = "Flexora sentada",
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(extended, LEGS), GuideStep(bent, LEGS), GuideStep(extended, LEGS)),
        )
    }

    // ---- Puxada frontal ----

    /**
     * Puxada frontal (ficha puxada_frontal), de lado, olhando para a direita: sentado no aparelho (sem encosto), as
     * coxas presas sob o rolo, os pés no chão, o tronco 15° para trás e parado. A barra na ponta do cabo, que desce
     * reto da polia, acima e à frente da cabeça. Movem-se os ombros e os cotovelos: a função recebe para onde vai a
     * mão ([hand]); os ângulos saem do alcance, com o cotovelo para baixo.
     * 1. braços estendidos para cima, um pouco à frente da vertical; 2. a barra na altura do queixo, à frente do rosto,
     * cotovelos dobrados apontando para baixo; 3. braços estendidos de novo.
     *
     * Pontos de postura:
     * 1. "Tronco firme, sem balançar": visível; o tronco é o mesmo em todos os passos.
     * 2. "Ombros baixos, longe das orelhas": por construção; o boneco não sobe o ombro (a distância do ombro à cabeça
     * é fixa). A ficha não diz isto nos textos: fica só na pose.
     * 3. "Barra sempre à frente do rosto, nunca atrás da cabeça": visível, com regra: o cabo não passa pela cabeça
     * ([PoseCheck]); e nos erros ("Puxar a barra atrás da cabeça").
     */
    private fun latPulldown(): GuideEntry {
        val hip = Point(0.55, PULLDOWN_SEAT + Skeleton.BACK_OFFSET)
        val thigh = Math.toDegrees(acos((hip.y - Skeleton.ANKLE_HEIGHT - Skeleton.SHIN) / Skeleton.THIGH))
        val shoulder = hip + up(PULLDOWN_TRUNK) * Skeleton.TRUNK
        val top = shoulder + PoseGeometry.down(PULLDOWN_ARM) * (Skeleton.UPPER_ARM + Skeleton.FOREARM)
        // A barra no queixo: abaixo do centro da cabeça e à frente do rosto, com a mão inteira à frente dele.
        val head = shoulder + up(PULLDOWN_TRUNK) * (Skeleton.NECK + Skeleton.HEAD_HALF_HEIGHT)
        val chin = head - up(PULLDOWN_TRUNK) * 0.045 + front(PULLDOWN_TRUNK) * (Skeleton.HEAD_HALF_WIDTH + Skeleton.HAND_RADIUS + 0.02)
        // A coluna à frente, além das pontas dos pés (14.28 A1), e o braço dela até a polia, acima da cabeça.
        val cable = Prop.Cable(pulley = top + Point(0.0, 0.10), grip = CableGrip.BAR, column = PULLDOWN_COLUMN)
        val chair = Prop.MachineChair(
            seatBack = hip.x - 0.12,
            seatFront = hip.x + 0.12,
            seatTop = PULLDOWN_SEAT,
            thighPad = true,
            handles = false,
        )
        fun pull(hand: Point): Pose {
            val (upper, fore) = Reach.twoLink(shoulder, hand, Skeleton.UPPER_ARM, Skeleton.FOREARM, bendForward = false)
            return Pose(
                hip = hip,
                trunk = PULLDOWN_TRUNK,
                near = Limbs(shoulder = upper + PULLDOWN_TRUNK, elbow = fore - upper, hip = thigh + PULLDOWN_TRUNK, knee = thigh, ankle = 0.0),
                supports = setOf(Support.SEATED_ON_MACHINE, Support.FEET_ON_FLOOR),
                props = listOf(chair, cable),
            )
        }
        val extended = pull(top)
        val pulled = pull(chin)
        return GuideEntry(
            key = "puxada_frontal",
            name = "Puxada frontal",
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(extended, ARMS), GuideStep(pulled, ARMS), GuideStep(extended, ARMS)),
        )
    }

    // ---- Remada baixa sentada ----

    /**
     * Remada baixa sentada (ficha remada_baixa_sentada), de lado, olhando para a direita: sentado no assento baixo,
     * tronco reto (na vertical), os pés apoiados na plataforma à frente (as solas nela), joelhos levemente dobrados
     * (23°); o puxador na ponta do cabo, que vem da polia baixa, junto da plataforma. Movem-se os ombros e os
     * cotovelos: a função recebe para onde vai a mão ([hand]); os ângulos saem do alcance, com o cotovelo para trás.
     * 1. braços estendidos, na linha do cabo; 2. o puxador na barriga, cotovelos dobrados para trás junto ao corpo;
     * 3. braços estendidos de novo.
     *
     * Pontos de postura:
     * 1. "Tronco reto, sem ir e voltar": visível; o tronco é reto e o mesmo em todos os passos.
     * 2. "Peito aberto": visível; o tronco reto e o pescoço em linha (0°).
     * 3. "Ombros baixos, longe das orelhas": por construção (o ombro não sobe) e nos erros ("Encolher os ombros").
     */
    private fun seatedCableRow(): GuideEntry {
        val hip = Point(0.30, ROW_SEAT + Skeleton.BACK_OFFSET)
        // O pé de pé na plataforma: o tornozelo à distância que deixa os joelhos levemente dobrados.
        val ankle = hip + Point(0.473, -0.08)
        val plate = ankle.x + Skeleton.ANKLE_HEIGHT
        val (thigh, shin) = Reach.twoLink(hip, ankle, Skeleton.THIGH, Skeleton.SHIN)
        val shoulder = hip + Point(0.0, Skeleton.TRUNK)
        val pulley = Point(plate - 0.05, 0.30)
        val cable = Prop.Cable(pulley = pulley, grip = CableGrip.HANDLE, column = pulley.x + PoseGeometry.CABLE_COLUMN)
        val chair = Prop.MachineChair(
            seatBack = hip.x - 0.12,
            seatFront = hip.x + 0.12,
            seatTop = ROW_SEAT,
            footPlate = plate,
            handles = false,
        )
        // Estendido: a mão na linha do ombro à polia, a um braço do ombro.
        val reach = shoulder + (pulley - shoulder) * ((Skeleton.UPPER_ARM + Skeleton.FOREARM) / pulley.distanceTo(shoulder))
        // Na barriga: à frente do tronco, um pouco acima do quadril, a mão fora da forma dele.
        val belly = hip + Point(Skeleton.halfWidth(View.SIDE, Segment.TRUNK, 0.3) + Skeleton.HAND_RADIUS + 0.005, 0.09)
        fun row(hand: Point): Pose {
            val (upper, fore) = Reach.twoLink(shoulder, hand, Skeleton.UPPER_ARM, Skeleton.FOREARM, bendForward = false)
            // O pé de pé: a ponta para cima, a sola na plataforma.
            val legs = Limbs(shoulder = upper, elbow = fore - upper, hip = thigh, knee = thigh - shin, ankle = 180.0 - shin - 90.0)
            return Pose(
                hip = hip,
                trunk = 0.0,
                near = legs,
                supports = setOf(Support.SEATED_ON_MACHINE, Support.FEET_ON_PLATE),
                props = listOf(chair, cable),
            )
        }
        val extended = row(reach)
        val pulled = row(belly)
        return GuideEntry(
            key = "remada_baixa_sentada",
            name = "Remada baixa sentada",
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(extended, ARMS), GuideStep(pulled, ARMS), GuideStep(extended, ARMS)),
        )
    }
}
