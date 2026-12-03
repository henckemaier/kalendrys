package com.kalendrys.app.domain.guide

import kotlin.math.cos
import kotlin.math.sin

/**
 * Os pontos de um lado do corpo, calculados da pose. [shoulder] e [hip] são as articulações DESTE lado: na
 * vista de lado coincidem com o centro do ombro e do quadril; na de frente ficam afastadas para o lado.
 */
data class SidePoints(
    val shoulder: Point,
    val hip: Point,
    val elbow: Point,
    val hand: Point,
    val knee: Point,
    val ankle: Point,
    val toe: Point,
    val heel: Point,
)

/** Os pontos do boneco numa pose (cinemática direta, [PoseGeometry.points]). */
data class BodyPoints(
    val view: View,
    val hip: Point,
    val shoulder: Point,
    val neckTop: Point,
    val headCenter: Point,
    val near: SidePoints,
    val far: SidePoints,
) {
    fun side(side: Side): SidePoints = if (side == Side.NEAR) near else far
}

/**
 * Geometria do boneco (ADR-0005 13.3): função pura que dá a posição de cada ponto a partir da pose.
 *
 * VISTA DE LADO. Cada segmento tem uma direção "a partir de baixo": o ângulo α, em graus, medido da vertical
 * para baixo e crescendo para o lado para onde o boneco olha; a direção é (sen α, −cos α). Os ângulos da
 * pose são relativos ao segmento anterior ([Limbs]) e somam ao longo da cadeia:
 * - tronco: o ombro fica em quadril + TRONCO·(sen t, cos t); o eixo "para baixo" do tronco é α = −t;
 * - braço = eixo do tronco + ombro; antebraço = braço + cotovelo;
 * - coxa = eixo do tronco + quadril; perna = coxa − joelho; pé = perna + 90° + tornozelo.
 *
 * ENCURTAMENTO (14.17), só de frente: cada segmento pode sair do plano ([Pose.trunkDepth], [Limbs.upperArmDepth] e
 * os outros); ele aparece com o comprimento vezes o cosseno desse ângulo, com a mesma largura. O pescoço e a cabeça
 * seguem o tronco. A ordem do desenho de frente sai da profundidade do meio de cada segmento ([frontOrder]).
 *
 * VISTA DE FRENTE (o corpo no plano do desenho, ADR-0005 13.7 sem encurtamento): o tronco é vertical; os
 * ombros e as articulações do quadril ficam afastados para cada lado ([Skeleton.SHOULDER_HALF_WIDTH],
 * [Skeleton.HIP_HALF_WIDTH]); o lado [Side.NEAR] fica à direita de quem vê. Por lado, com σ = +1 (NEAR) ou −1:
 * - ombro: abertura do braço para o lado (0 = junto ao corpo, 90 = na altura do ombro), direção
 *   (σ·sen a, −cos a); cotovelo: o antebraço volta [elbow] graus para baixo (a = abertura − cotovelo);
 * - quadril: abertura da perna para o lado; joelho: a perna volta [knee] graus para dentro;
 * - pé: um toco para fora, do tornozelo ([Skeleton.FOOT_FRONT]); o tornozelo da pose não entra.
 */
object PoseGeometry {

    fun points(pose: Pose): BodyPoints = when (pose.view) {
        View.SIDE -> side(pose)
        View.FRONT -> front(pose)
    }

    private fun side(pose: Pose): BodyPoints {
        val t = pose.trunk
        val shoulder = pose.hip + Point(sin(rad(t)), cos(rad(t))) * Skeleton.TRUNK
        val up = t + pose.neck
        val upDir = Point(sin(rad(up)), cos(rad(up)))
        val neckTop = shoulder + upDir * Skeleton.NECK
        val headCenter = neckTop + upDir * Skeleton.HEAD_HALF_HEIGHT
        val trunkDown = -t
        fun side(limbs: Limbs): SidePoints {
            val upperArm = trunkDown + limbs.shoulder
            val forearm = upperArm + limbs.elbow
            // De lado, só os braços podem sair do plano (14.32): o comprimento aparente pelo cosseno, como de frente.
            val elbow = shoulder + down(upperArm) * (Skeleton.UPPER_ARM * cos(rad(limbs.upperArmDepth)))
            val hand = elbow + down(forearm) * (Skeleton.FOREARM * cos(rad(limbs.forearmDepth)))
            val thigh = trunkDown + limbs.hip
            val shin = thigh - limbs.knee
            val foot = shin + 90.0 + limbs.ankle
            val knee = pose.hip + down(thigh) * Skeleton.THIGH
            val ankle = knee + down(shin) * Skeleton.SHIN
            val toe = ankle + down(foot) * Skeleton.FOOT
            val heel = ankle - down(foot) * Skeleton.HEEL
            return SidePoints(shoulder, pose.hip, elbow, hand, knee, ankle, toe, heel)
        }
        return BodyPoints(View.SIDE, pose.hip, shoulder, neckTop, headCenter, side(pose.near), side(pose.far))
    }

    private fun front(pose: Pose): BodyPoints {
        // Comprimento aparente (14.17): o comprimento vezes o cosseno de quanto o segmento sai do plano.
        fun apparent(length: Double, depth: Double) = length * cos(rad(depth))
        val trunkScale = cos(rad(pose.trunkDepth))
        val shoulder = pose.hip + Point(0.0, Skeleton.TRUNK * trunkScale)
        val neckTop = shoulder + Point(0.0, Skeleton.NECK * trunkScale)
        val headCenter = neckTop + Point(0.0, Skeleton.HEAD_HALF_HEIGHT * trunkScale)
        fun side(limbs: Limbs, sign: Double): SidePoints {
            fun dir(angle: Double) = Point(sign * sin(rad(angle)), -cos(rad(angle)))
            val shoulderJoint = shoulder + Point(sign * Skeleton.SHOULDER_HALF_WIDTH, 0.0)
            val hipJoint = pose.hip + Point(sign * Skeleton.HIP_HALF_WIDTH, 0.0)
            val elbow = shoulderJoint + dir(limbs.shoulder) * apparent(Skeleton.UPPER_ARM, limbs.upperArmDepth)
            val hand = elbow + dir(limbs.shoulder - limbs.elbow) * apparent(Skeleton.FOREARM, limbs.forearmDepth)
            val knee = hipJoint + dir(limbs.hip) * apparent(Skeleton.THIGH, limbs.thighDepth)
            val ankle = knee + dir(limbs.hip - limbs.knee) * apparent(Skeleton.SHIN, limbs.shinDepth)
            val toe = ankle + Point(sign * Skeleton.FOOT_FRONT, 0.0)
            val heel = ankle - Point(sign * Skeleton.FOOT_FRONT * 0.4, 0.0)
            return SidePoints(shoulderJoint, hipJoint, elbow, hand, knee, ankle, toe, heel)
        }
        return BodyPoints(View.FRONT, pose.hip, shoulder, neckTop, headCenter, side(pose.near, 1.0), side(pose.far, -1.0))
    }

    /**
     * As partes do desenho de frente, na ordem fixa de hoje (pernas de trás, pernas da frente, tronco e cabeça,
     * braços de trás, braços da frente): é a ordem de desempate de [frontOrder].
     */
    enum class BodyPart(val side: Side?) {
        FAR_FOOT(Side.FAR), FAR_SHIN(Side.FAR), FAR_THIGH(Side.FAR),
        NEAR_FOOT(Side.NEAR), NEAR_SHIN(Side.NEAR), NEAR_THIGH(Side.NEAR),
        TRUNK(null), NECK(null), HEAD(null),
        FAR_UPPER_ARM(Side.FAR), FAR_FOREARM(Side.FAR),
        NEAR_UPPER_ARM(Side.NEAR), NEAR_FOREARM(Side.NEAR),
    }

    /**
     * A profundidade (perto de quem vê, positiva) do meio de cada parte, na vista de frente (14.17): a soma dos
     * comprimentos vezes o seno de quanto cada segmento sai do plano, a partir do quadril. O pé fica na profundidade
     * do tornozelo.
     */
    fun frontDepths(pose: Pose): Map<BodyPart, Double> {
        fun out(length: Double, depth: Double) = length * sin(rad(depth))
        val shoulder = out(Skeleton.TRUNK, pose.trunkDepth)
        val neckTop = shoulder + out(Skeleton.NECK, pose.trunkDepth)
        val head = neckTop + out(Skeleton.HEAD_HALF_HEIGHT, pose.trunkDepth)
        return buildMap {
            put(BodyPart.TRUNK, shoulder / 2)
            put(BodyPart.NECK, (shoulder + neckTop) / 2)
            put(BodyPart.HEAD, head)
            for (side in Side.entries) {
                val l = pose.limbs(side)
                val elbow = shoulder + out(Skeleton.UPPER_ARM, l.upperArmDepth)
                val knee = out(Skeleton.THIGH, l.thighDepth)
                val ankle = knee + out(Skeleton.SHIN, l.shinDepth)
                val far = side == Side.FAR
                put(if (far) BodyPart.FAR_UPPER_ARM else BodyPart.NEAR_UPPER_ARM, (shoulder + elbow) / 2)
                put(if (far) BodyPart.FAR_FOREARM else BodyPart.NEAR_FOREARM, elbow + out(Skeleton.FOREARM, l.forearmDepth) / 2)
                put(if (far) BodyPart.FAR_THIGH else BodyPart.NEAR_THIGH, knee / 2)
                put(if (far) BodyPart.FAR_SHIN else BodyPart.NEAR_SHIN, (knee + ankle) / 2)
                put(if (far) BodyPart.FAR_FOOT else BodyPart.NEAR_FOOT, ankle)
            }
        }
    }

    /**
     * A almofada do lado de fora do joelho de [side] (B3, lote 6, abdutora; vista de frente): na altura do joelho,
     * para fora, tangente às formas da coxa e da perna (as duas com a largura de frente). Com a coxa vista de ponta,
     * a junta dela é que encosta.
     */
    fun kneePad(p: BodyPoints, side: Side): Point {
        val s = p.side(side)
        val out = if (side == Side.NEAR) 1.0 else -1.0
        val thigh = Skeleton.widths(View.FRONT, Segment.THIGH)
        val shin = Skeleton.widths(View.FRONT, Segment.SHIN)
        val shapes = listOf(Triple(s.hip, s.knee, thigh), Triple(s.knee, s.ankle, shin))
        fun gap(c: Point): Double = shapes.minOf { (a, b, w) ->
            (0..KNEE_PAD_SAMPLES).minOf { i ->
                val f = i.toDouble() / KNEE_PAD_SAMPLES
                c.distanceTo(a + (b - a) * f) - (w.start + (w.end - w.start) * f) / 2 - Skeleton.KNEE_PAD_RADIUS
            }
        }
        var d = shin.start / 2 + Skeleton.KNEE_PAD_RADIUS
        repeat(20) {
            val g = gap(s.knee + Point(out * d, 0.0))
            if (g >= 0.0) return s.knee + Point(out * d, 0.0)
            d += -g + 1e-6
        }
        return s.knee + Point(out * d, 0.0)
    }

    /**
     * Um segmento encurtado cujo comprimento aparente é menor que a própria largura aparece como a junta (14.17): a
     * coxa vista de ponta, na abdutora. Só para segmento com profundidade: os que estão no plano se desenham como
     * sempre.
     */
    fun appearsAsJoint(apparentLength: Double, segment: Segment, view: View): Boolean =
        apparentLength < Skeleton.widths(view, segment).start

    /**
     * A ordem do desenho de frente (14.17): do mais longe para o mais perto de quem vê, pela profundidade do meio de
     * cada parte; empate mantém a ordem fixa de hoje ([BodyPart]). Sem encurtamento, é exatamente a ordem de hoje.
     */
    fun frontOrder(pose: Pose): List<BodyPart> {
        val depth = frontDepths(pose)
        return BodyPart.entries.sortedBy { depth.getValue(it) }
    }

    /**
     * O centro de massa do corpo (só x importa para o equilíbrio), pela massa de cada segmento
     * ([Skeleton.mass]) no meio dele; a cabeça no centro dela. Os halteres não entram: são leves perto do corpo
     * e ficam junto às mãos.
     */
    fun centerOfMass(p: BodyPoints): Point {
        fun mid(a: Point, b: Point) = (a + b) * 0.5
        var sum = p.headCenter * Skeleton.mass(Segment.HEAD) + mid(p.hip, p.shoulder) * Skeleton.mass(Segment.TRUNK)
        var total = Skeleton.mass(Segment.HEAD) + Skeleton.mass(Segment.TRUNK)
        for (side in Side.entries) {
            val s = p.side(side)
            for ((segment, a, b) in listOf(
                Triple(Segment.UPPER_ARM, s.shoulder, s.elbow),
                Triple(Segment.FOREARM, s.elbow, s.hand),
                Triple(Segment.THIGH, s.hip, s.knee),
                Triple(Segment.SHIN, s.knee, s.ankle),
                Triple(Segment.FOOT, s.heel, s.toe),
            )) {
                sum += mid(a, b) * Skeleton.mass(segment)
                total += Skeleton.mass(segment)
            }
        }
        return sum * (1.0 / total)
    }

    /**
     * O centro do rolo da cadeira de máquina ([Prop.MachineChair]): na frente da perna de [Prop.MachineChair.padSide],
     * perto do tornozelo ("o rolo na frente das pernas, perto dos tornozelos"), TANGENTE a ela (14.11): do eixo
     * da perna, a meia-largura dela naquele ponto mais o raio do rolo. Vista de lado.
     */
    fun machinePad(p: BodyPoints, chair: Prop.MachineChair): Point {
        val s = p.side(chair.padSide)
        val along = (s.ankle - s.knee) * (1.0 / s.ankle.distanceTo(s.knee))
        val half = Skeleton.halfWidth(View.SIDE, Segment.SHIN, 1 - PAD_FROM_ANKLE / Skeleton.SHIN)
        // Na frente da perna (extensora) ou atrás dela (flexora, B3 lote 5).
        val side = if (chair.pad == RollerSide.FRONT) 1.0 else -1.0
        return s.ankle - along * PAD_FROM_ANKLE + front(along) * ((half + PAD_RADIUS) * side)
    }

    /**
     * O centro do rolo das coxas ([Prop.MachineChair.thighPad], B3 lote 5): por cima da coxa de
     * [Prop.MachineChair.padSide], a [Skeleton.THIGH_PAD_AT] dela a partir do quadril, tangente a ela.
     */
    fun thighPad(p: BodyPoints, chair: Prop.MachineChair): Point {
        val s = p.side(chair.padSide)
        val along = (s.knee - s.hip) * (1.0 / s.knee.distanceTo(s.hip))
        val half = Skeleton.halfWidth(View.SIDE, Segment.THIGH, Skeleton.THIGH_PAD_AT)
        return s.hip + along * (Skeleton.THIGH * Skeleton.THIGH_PAD_AT) + front(along) * (half + Skeleton.THIGH_PAD_RADIUS)
    }

    /** A coluna que segura a polia do cabo (B3 lote 5): a que o exercício declara (14.28 A1). */
    fun cableColumn(cable: Prop.Cable): Double = cable.column

    /**
     * Onde o rolo das coxas se prende à máquina (14.28 A2: nada nasce no ar nem de articulação): na coluna do cabo,
     * na altura do rolo, quando há cabo; senão, na armação, sob o assento, no ponto mais perto sob o rolo.
     */
    fun thighPadAnchor(p: BodyPoints, chair: Prop.MachineChair, cable: Prop.Cable?): Point {
        val pad = thighPad(p, chair)
        if (cable != null) return Point(cable.column, pad.y)
        return Point(pad.x.coerceIn(chair.seatBack, chair.seatFront), chair.seatTop - Skeleton.BENCH_THICKNESS)
    }

    /**
     * O centro do corpo do kettlebell seguro pela mão de [side] (B3, lote 3): abaixo da mão, ao longo do tronco,
     * a altura da alça mais o raio dele.
     */
    fun kettlebellCenter(p: BodyPoints, side: Side): Point {
        val up = (p.shoulder - p.hip) * (1.0 / p.shoulder.distanceTo(p.hip))
        return p.side(side).hand - up * (Skeleton.KETTLEBELL_HANDLE + Skeleton.KETTLEBELL_RADIUS)
    }

    /** O centro de cada barra do espaldar, vista de ponta: na coluna, de [Prop.WallBars.top] até perto do chão. */
    fun rungs(bars: Prop.WallBars): List<Point> {
        val x = rungX(bars)
        return generateSequence(bars.top) { it - Skeleton.RUNG_SPACING }
            .takeWhile { it > Skeleton.RUNG_SPACING / 2 }
            .map { Point(x, it) }
            .toList()
    }

    /** A linha das barras (a coluna): o raio de uma barra atrás da face, do lado da parede. */
    fun rungX(bars: Prop.WallBars): Double = bars.face + (if (bars.wallOnLeft) -1 else 1) * Skeleton.RUNG_RADIUS

    /**
     * A barra de pendurar: a de cima do espaldar ou, com [Prop.WallBars.hangReach], a que sai do alto da coluna,
     * essa distância para o lado do corpo.
     */
    fun hangBar(bars: Prop.WallBars): Point {
        if (bars.hangReach <= 0.0) return Point(rungX(bars), bars.top)
        return Point(bars.face + (if (bars.wallOnLeft) 1 else -1) * bars.hangReach, bars.top)
    }

    /**
     * O ponto da sola sob [at] (a ponta ou o calcanhar) de um pé que vai de [ankle] a [toe]: na vista de lado, a sola
     * fica [Skeleton.ANKLE_HEIGHT] abaixo da linha do pé, para o lado de baixo dele (o pé deitado no chão tem a sola
     * no chão). É o que encosta no chão quando a ponta apoia e o calcanhar sobe.
     */
    fun sole(ankle: Point, toe: Point, at: Point): Point {
        val f = (toe - ankle) * (1.0 / toe.distanceTo(ankle))
        return at + Point(f.y, -f.x) * Skeleton.ANKLE_HEIGHT
    }

    /**
     * As duas anilhas do halter [dumbbell] na pose [p]: de ponta, na diagonal ([dumbbellPlates] da mão); de lado
     * (14.26), ao longo da haste, atravessada em relação ao antebraço, a [Skeleton.DUMBBELL_SIDE_HALF] da mão para
     * cada lado.
     */
    fun dumbbellPlates(p: BodyPoints, dumbbell: Prop.Dumbbell): Pair<Point, Point> {
        val s = p.side(dumbbell.side)
        if (dumbbell.grip == DumbbellGrip.END_ON) return dumbbellPlates(s.hand)
        val along = (s.hand - s.elbow) * (1.0 / s.hand.distanceTo(s.elbow))
        val across = Point(-along.y, along.x) * Skeleton.DUMBBELL_SIDE_HALF
        return (s.hand - across) to (s.hand + across)
    }

    /** As duas anilhas do halter na mão [hand]: a de trás e a da frente, na diagonal ([Skeleton.DUMBBELL_DIAGONAL]). */
    fun dumbbellPlates(hand: Point): Pair<Point, Point> {
        val d = Skeleton.DUMBBELL_DIAGONAL * Skeleton.DUMBBELL_DEPTH
        return (hand - d) to (hand + d)
    }

    /**
     * A frente de um segmento de direção [along] (unitária, de cima para baixo): o lado para onde o boneco olha
     * quando ele está na vertical, a direção girada 90°.
     */
    fun front(along: Point): Point = Point(-along.y, along.x)

    /** Raio do rolo e distância dele ao tornozelo, subindo pela perna. */
    const val PAD_RADIUS = 0.035
    const val PAD_FROM_ANKLE = 0.045

    private const val KNEE_PAD_SAMPLES = 400

    /** A distância da coluna do cabo à polia, na remada baixa (a coluna junto da plataforma). */
    const val CABLE_COLUMN = 0.12

    /** A direção de um segmento de ângulo [alpha] (graus, a partir da vertical para baixo), vista de lado. */
    fun down(alpha: Double): Point = Point(sin(rad(alpha)), -cos(rad(alpha)))

    private fun rad(degrees: Double) = Math.toRadians(degrees)
}
