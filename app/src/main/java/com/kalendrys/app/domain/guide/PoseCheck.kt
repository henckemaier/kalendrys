package com.kalendrys.app.domain.guide

import kotlin.math.abs

/** Faixa aceita de um ângulo, em graus. */
data class Range(val min: Double, val max: Double) {
    operator fun contains(value: Double) = value in min..max
}

/** As faixas de cada ângulo da pose numa vista. */
data class JointLimits(
    val trunk: Range,
    val neck: Range,
    val shoulder: Range,
    val elbow: Range,
    val hip: Range,
    val knee: Range,
    val ankle: Range,
)

/**
 * Limites humanos de cada articulação, num lugar só (ADR-0005 13.3), UMA TABELA POR VISTA (revisão da B1):
 * o mesmo número quer dizer movimentos diferentes em cada vista ([PoseGeometry]). Faixas largas de
 * propósito: pegam a pose que um corpo não faz, não a pose errada para o exercício (essa é a ficha, 3.3).
 */
object PoseLimits {
    /** De lado: flexão e extensão no plano do desenho. */
    val SIDE = JointLimits(
        trunk = Range(-100.0, 100.0),
        neck = Range(-30.0, 45.0),
        shoulder = Range(-60.0, 180.0),
        elbow = Range(0.0, 150.0),
        hip = Range(-30.0, 130.0),
        knee = Range(0.0, 150.0),
        ankle = Range(-50.0, 30.0),
    )

    /**
     * De frente, sem encurtamento: ombro e quadril são ABERTURA lateral (abdução; negativo = cruzar para
     * dentro, pouco); o cotovelo dobra o antebraço de volta para baixo no plano; o joelho de frente quase não
     * dobra no plano (o que dobra vai para quem vê, e isso é encurtamento, B2). Tronco e pescoço de frente
     * ficam retos: a geometria de frente não os inclina, então só aceita zero.
     */
    val FRONT = JointLimits(
        trunk = Range(0.0, 0.0),
        neck = Range(0.0, 0.0),
        shoulder = Range(-10.0, 180.0),
        elbow = Range(0.0, 150.0),
        hip = Range(-10.0, 45.0),
        knee = Range(0.0, 15.0),
        ankle = Range(-50.0, 30.0),
    )

    fun of(view: View): JointLimits = when (view) {
        View.SIDE -> SIDE
        View.FRONT -> FRONT
    }
}

/**
 * Confere se uma pose é possível (ADR-0005 13.5). Devolve a lista de problemas, vazia se a pose passa:
 * - cada articulação dentro da faixa da vista ([PoseLimits.of]);
 * - nenhum ponto abaixo do chão nem fora do quadro (cabeça e halter com o raio);
 * - pé declarado no chão está no chão; costas declaradas no banco estão no tampo; sentado na máquina tem o
 *   quadril no assento, as costas no encosto e o joelho no eixo do aparelho; sentado no banco tem o quadril
 *   no tampo, dentro do comprimento dele; sentado no banco inclinado tem o quadril no assento e as costas no
 *   encosto; os apoios do lote 2 (um pé só no chão, joelho e mão no banco, peito
 *   do pé no banco, costas na borda do banco) conferem cada um o seu contato;
 * - EQUILÍBRIO (14.1): em pose cujo ÚNICO apoio são os pés, o centro de massa cai entre o calcanhar e a
 *   ponta (de frente, entre os pés); não vale para deitado, sentado, pendurado ou com a mão apoiada. Pé no
 *   banco também é pé: no búlgaro a base vai do pé de trás, no banco, à ponta do pé da frente;
 * - TRAVESSIA (14.1): tronco, cabeça e pernas não atravessam o aparelho além do contato declarado (na remada, a
 *   perna da frente fica ao lado do banco, [Support.FAR_KNEE_AND_HAND_ON_BENCH]), e o rolo
 *   da máquina não entra nas pernas (14.11); os braços podem passar na frente do aparelho na projeção (a
 *   ordem das camadas do desenho resolve);
 * - CONTATO SEM SOBREPOSIÇÃO (14.11): o que encosta no corpo ou passa rente a ele ([contacts]: o rolo na
 *   perna, o halter rente às pernas, o kettlebell no peito) fica à frente da forma do corpo e tangente a ela: a distância é a soma
 *   das meias-larguras, com no máximo [CONTACT_GAP] de folga e sem entrar;
 * - exercício dos dois lados ([bilateral]) tem os dois lados iguais.
 */
object PoseCheck {

    /** Folga, em fração da altura do corpo, para "no chão", "no banco" e "no eixo". */
    const val TOLERANCE = 0.02

    /** A folga máxima de um contato "rente" (14.11: tangente ou com folga pequena). */
    const val CONTACT_GAP = 0.01

    /** Quanto um contato pode entrar na forma do corpo: só o erro da amostragem, nada que se veja. */
    const val CONTACT_OVERLAP = 0.002

    /**
     * Um contato declarado pela pose: [gap] é a distância da borda do objeto à borda da forma do corpo mais
     * próxima (negativa se entra nela) e [inFront] diz se o objeto está à frente dela.
     */
    data class Contact(
        val name: String,
        val gap: Double,
        val inFront: Boolean,
        /** Contra o que, nas mensagens: "da perna" / "na perna", "do peito" / "no peito". */
        val of: String = "da perna",
        val into: String = "na perna",
        /** De que lado da forma ele tem de estar: na frente (o comum) ou atrás (o rolo da flexora, 14.19 O2). */
        val wantFront: Boolean = true,
    )

    fun problems(pose: Pose, bilateral: Boolean = false): List<String> = buildList {
        val limits = PoseLimits.of(pose.view)
        if (pose.trunk !in limits.trunk) add("tronco ${pose.trunk} fora de ${limits.trunk}")
        if (pose.neck !in limits.neck) add("pescoço ${pose.neck} fora de ${limits.neck}")
        for (side in Side.entries) {
            val l = pose.limbs(side)
            if (pose.view == View.FRONT && l.hasDepth) {
                // Encurtamento (14.17): a abertura para o lado é o que sobra no plano (o ângulo no plano vezes o
                // cosseno da profundidade), contra os limites de abertura de frente; a flexão sai da diferença de
                // profundidade e é conferida pelos limites de lado, abaixo.
                // O arco-seno só vai até 90: passado o horizontal no plano (|ângulo| > 90), a abertura é espelhada
                // (180 menos o que sobra), senão um ombro em 181 viraria -1 e passaria pelo limite (nota do Lince).
                fun opening(angle: Double, depth: Double): Double {
                    val inPlane = Math.toDegrees(kotlin.math.asin((kotlin.math.sin(Math.toRadians(angle)) * kotlin.math.cos(Math.toRadians(depth))).coerceIn(-1.0, 1.0)))
                    return if (kotlin.math.cos(Math.toRadians(angle)) >= 0.0) inPlane else kotlin.math.sign(angle) * 180.0 - inPlane
                }
                val arm = opening(l.shoulder, l.upperArmDepth)
                val leg = opening(l.hip, l.thighDepth)
                if (arm !in limits.shoulder) add("$side ombro aberto $arm fora de ${limits.shoulder}")
                if (leg !in limits.hip) add("$side quadril aberto $leg fora de ${limits.hip}")
                if (l.upperArmDepth == 0.0 && l.forearmDepth == 0.0 && l.elbow !in limits.elbow) add("$side cotovelo ${l.elbow} fora de ${limits.elbow}")
                if (l.thighDepth == 0.0 && l.shinDepth == 0.0 && l.knee !in limits.knee) add("$side joelho ${l.knee} fora de ${limits.knee}")
            } else {
                if (l.shoulder !in limits.shoulder) add("$side ombro ${l.shoulder} fora de ${limits.shoulder}")
                if (l.elbow !in limits.elbow) add("$side cotovelo ${l.elbow} fora de ${limits.elbow}")
                if (l.hip !in limits.hip) add("$side quadril ${l.hip} fora de ${limits.hip}")
                if (l.knee !in limits.knee) add("$side joelho ${l.knee} fora de ${limits.knee}")
            }
            if (l.ankle !in limits.ankle) add("$side tornozelo ${l.ankle} fora de ${limits.ankle}")
            if (pose.view == View.SIDE) {
                // De lado só os braços saem do plano (14.32, crucifixo de lado): a profundidade de cada braço é a
                // abertura dele para o lado (o da frente para quem vê, o de trás para longe), conferida contra os limites
                // de abertura da vista de frente. Pernas e tronco de lado continuam sem profundidade.
                if (l.thighDepth != 0.0 || l.shinDepth != 0.0) add("$side profundidade de perna na vista de lado")
                val open = PoseLimits.FRONT.shoulder
                if (l.upperArmDepth !in open) add("$side braço aberto ${l.upperArmDepth} fora de $open")
                if (l.forearmDepth !in open) add("$side antebraço aberto ${l.forearmDepth} fora de $open")
                if (abs(l.forearmDepth - l.upperArmDepth) > PoseLimits.FRONT.elbow.max) add("$side cotovelo (abertura) fora de ${PoseLimits.FRONT.elbow}")
            }
            if (pose.view == View.FRONT) {
                // A diferença de profundidade entre um segmento e o anterior é uma flexão: limites de lado (14.17).
                val side2 = PoseLimits.SIDE
                val td = pose.trunkDepth
                if (l.upperArmDepth + td !in side2.shoulder) add("$side ombro (profundidade) ${l.upperArmDepth + td} fora de ${side2.shoulder}")
                if (l.forearmDepth - l.upperArmDepth !in side2.elbow) add("$side cotovelo (profundidade) ${l.forearmDepth - l.upperArmDepth} fora de ${side2.elbow}")
                if (l.thighDepth + td !in side2.hip) add("$side quadril (profundidade) ${l.thighDepth + td} fora de ${side2.hip}")
                if (l.thighDepth - l.shinDepth !in side2.knee) add("$side joelho (profundidade) ${l.thighDepth - l.shinDepth} fora de ${side2.knee}")
            }
        }
        if (pose.view == View.SIDE && pose.trunkDepth != 0.0) add("tronco com profundidade na vista de lado")
        if (pose.view == View.FRONT && pose.trunkDepth !in PoseLimits.SIDE.trunk) add("tronco (profundidade) ${pose.trunkDepth} fora de ${PoseLimits.SIDE.trunk}")
        if (bilateral && pose.near != pose.far) add("exercício dos dois lados com lados diferentes")

        val p = PoseGeometry.points(pose)
        for ((name, point) in namedPoints(p)) {
            if (point.y < -EPS) add("$name abaixo do chão (y=${point.y})")
            if (!inFrame(point, 0.0)) add("$name fora do quadro ($point)")
        }
        if (!inFrame(p.headCenter, Skeleton.HEAD_HALF_HEIGHT)) add("cabeça fora do quadro")
        if (pose.view == View.FRONT && pose.supports.any { it !in FRONT_SUPPORTS }) add("vista de frente: apoio que só existe de lado")
        if (p.headCenter.y - Skeleton.HEAD_HALF_HEIGHT < -EPS) add("cabeça abaixo do chão")

        for (prop in pose.props) when (prop) {
            is Prop.Dumbbell -> if (prop.grip == DumbbellGrip.END_ON) {
                val c = p.side(prop.side).hand
                if (!inFrame(c, Skeleton.DUMBBELL_EXTENT)) add("halter ${prop.side} fora do quadro")
                if (c.y - Skeleton.DUMBBELL_EXTENT < -EPS) add("halter ${prop.side} abaixo do chão")
            } else {
                // De lado (14.26): cada anilha, com o raio dela.
                val (a, b) = PoseGeometry.dumbbellPlates(p, prop)
                if (!inFrame(a, Skeleton.DUMBBELL_RADIUS) || !inFrame(b, Skeleton.DUMBBELL_RADIUS)) add("halter ${prop.side} fora do quadro")
                if (minOf(a.y, b.y) - Skeleton.DUMBBELL_RADIUS < -EPS) add("halter ${prop.side} abaixo do chão")
            }
            is Prop.FlatBench -> {
                if (prop.left < 0 || prop.right > Skeleton.FRAME_WIDTH || prop.left >= prop.right) add("banco fora do quadro")
                if (prop.top <= 0 || prop.top > Skeleton.FRAME_HEIGHT) add("tampo do banco fora do quadro")
            }
            is Prop.MachineChair -> {
                if (prop.seatBack < 0 || prop.seatFront > Skeleton.FRAME_WIDTH || prop.seatBack >= prop.seatFront) add("assento fora do quadro")
                if (listOfNotNull(prop.backTop, prop.pivot).any { !inFrame(it, 0.0) }) add("encosto ou eixo fora do quadro")
                if (prop.footPlate != null && (prop.footPlate < 0 || prop.footPlate > Skeleton.FRAME_WIDTH)) add("plataforma fora do quadro")
            }
            is Prop.FrontMachineChair -> {
                if (prop.center - prop.seatHalfWidth < 0 || prop.center + prop.seatHalfWidth > Skeleton.FRAME_WIDTH) add("assento de frente fora do quadro")
                if (prop.backTop > Skeleton.FRAME_HEIGHT || prop.footTop < 0) add("encosto ou apoio dos pés fora do quadro")
            }
            is Prop.Cable -> {
                if (!inFrame(prop.pulley, PULLEY_RADIUS)) add("polia fora do quadro")
                if (PoseGeometry.cableColumn(prop) > Skeleton.FRAME_WIDTH) add("coluna do cabo fora do quadro")
            }
            is Prop.InclineBench -> {
                if (prop.seatBack < 0 || prop.seatFront > Skeleton.FRAME_WIDTH || prop.seatBack >= prop.seatFront) add("assento do banco inclinado fora do quadro")
                if (!inFrame(prop.backTop, 0.0)) add("encosto do banco inclinado fora do quadro")
            }
            is Prop.WallBars -> {
                if (prop.face < 0 || prop.face > Skeleton.FRAME_WIDTH) add("espaldar fora do quadro")
                if (prop.top <= 0 || prop.top + Skeleton.RUNG_RADIUS > Skeleton.FRAME_HEIGHT + EPS) add("alto do espaldar fora do quadro")
                if (!inFrame(PoseGeometry.hangBar(prop), Skeleton.RUNG_RADIUS)) add("barra de pendurar fora do quadro")
            }
            is Prop.AbWheel -> {
                val c = p.side(prop.side).hand
                if (!inFrame(c, Skeleton.WHEEL_RADIUS)) add("roda fora do quadro")
                if (abs(c.y - Skeleton.WHEEL_RADIUS) > TOLERANCE) add("roda fora do chão (centro y=${c.y})")
            }
            is Prop.Kettlebell -> {
                val c = PoseGeometry.kettlebellCenter(p, prop.side)
                if (!inFrame(c, Skeleton.KETTLEBELL_RADIUS)) add("kettlebell fora do quadro")
                if (c.y - Skeleton.KETTLEBELL_RADIUS < -EPS) add("kettlebell abaixo do chão")
            }
        }

        if (Support.FEET_ON_FLOOR in pose.supports) {
            for (side in Side.entries) {
                val s = p.side(side)
                if (abs(s.ankle.y - Skeleton.ANKLE_HEIGHT) > TOLERANCE) add("$side tornozelo fora do chão (y=${s.ankle.y})")
                if (abs(s.toe.y - Skeleton.ANKLE_HEIGHT) > TOLERANCE) add("$side pé fora do chão (ponta y=${s.toe.y})")
            }
        }
        val bench = pose.props.filterIsInstance<Prop.FlatBench>().firstOrNull()
        if (Support.BACK_ON_BENCH in pose.supports) {
            if (bench == null) {
                add("costas no banco sem banco")
            } else {
                val surface = bench.top + Skeleton.BACK_OFFSET
                for ((name, point) in listOf("quadril" to p.hip, "ombro" to p.shoulder)) {
                    if (abs(point.y - surface) > TOLERANCE) add("$name fora do tampo do banco (y=${point.y})")
                    if (point.x < bench.left || point.x > bench.right) add("$name fora do comprimento do banco (x=${point.x})")
                }
            }
        }
        if (Support.SEATED_ON_BENCH in pose.supports) {
            if (bench == null) {
                add("sentado no banco sem banco")
            } else {
                val surface = bench.top + Skeleton.BACK_OFFSET
                if (abs(p.hip.y - surface) > TOLERANCE) add("sentado: quadril fora do tampo do banco (y=${p.hip.y})")
                if (p.hip.x < bench.left || p.hip.x > bench.right) add("sentado: quadril fora do comprimento do banco (x=${p.hip.x})")
            }
        }
        if (Support.NEAR_FOOT_ON_FLOOR in pose.supports) {
            val s = p.near
            if (abs(s.ankle.y - Skeleton.ANKLE_HEIGHT) > TOLERANCE) add("NEAR tornozelo fora do chão (y=${s.ankle.y})")
            if (abs(s.toe.y - Skeleton.ANKLE_HEIGHT) > TOLERANCE) add("NEAR pé fora do chão (ponta y=${s.toe.y})")
        }
        if (Support.FAR_KNEE_AND_HAND_ON_BENCH in pose.supports) {
            if (bench == null) {
                add("joelho e mão no banco sem banco")
            } else {
                val s = p.far
                val shin = Skeleton.widths(View.SIDE, Segment.SHIN)
                for ((name, point, height) in listOf(
                    Triple("joelho", s.knee, shin.start / 2),
                    Triple("tornozelo", s.ankle, shin.end / 2),
                    Triple("mão", s.hand, Skeleton.HAND_RADIUS),
                )) {
                    if (abs(point.y - (bench.top + height)) > TOLERANCE) add("FAR $name fora do tampo do banco (y=${point.y})")
                    if (point.x < bench.left || point.x > bench.right) add("FAR $name fora do comprimento do banco (x=${point.x})")
                }
            }
        }
        if (Support.FAR_FOOT_ON_BENCH in pose.supports) {
            if (bench == null) {
                add("pé no banco sem banco")
            } else {
                val s = p.far
                if (abs(s.ankle.y - (bench.top + Skeleton.INSTEP)) > TOLERANCE) add("FAR peito do pé fora do tampo do banco (tornozelo y=${s.ankle.y})")
                if (s.toe.y < bench.top - Skeleton.BENCH_THICKNESS - EPS) add("FAR ponta do pé abaixo da tábua do banco (y=${s.toe.y})")
                for ((name, point) in listOf("tornozelo" to s.ankle, "ponta do pé" to s.toe)) {
                    if (point.x < bench.left || point.x > bench.right) add("FAR $name fora do comprimento do banco (x=${point.x})")
                }
            }
        }
        if (Support.UPPER_BACK_ON_BENCH_EDGE in pose.supports) {
            if (bench == null) {
                add("costas na borda sem banco")
            } else {
                val edge = backEdge(pose, bench)
                if (edge.gap < -CONTACT_OVERLAP) add("costas entram na borda do banco (folga ${edge.gap})")
                if (edge.gap > CONTACT_GAP) add("costas longe da borda do banco (folga ${edge.gap})")
                if (edge.fraction < 0.5) add("borda do banco abaixo da metade das costas (${edge.fraction})")
                if (edge.inFront) add("borda do banco na frente do tronco, e não nas costas")
            }
        }
        val incline = pose.props.filterIsInstance<Prop.InclineBench>().firstOrNull()
        if (Support.SEATED_ON_INCLINE_BENCH in pose.supports) {
            if (incline == null) {
                add("sentado no banco inclinado sem banco inclinado")
            } else {
                val surface = incline.seatTop + Skeleton.BACK_OFFSET
                if (abs(p.hip.y - surface) > TOLERANCE) add("quadril fora do assento do banco inclinado (y=${p.hip.y})")
                if (p.hip.x < incline.seatBack || p.hip.x > incline.seatFront) add("quadril fora do comprimento do assento do banco inclinado (x=${p.hip.x})")
                val back = distanceToSegment(p.shoulder, Point(incline.seatBack, incline.seatTop), incline.backTop)
                if (abs(back - Skeleton.BACK_OFFSET) > TOLERANCE) add("costas fora do encosto do banco inclinado (distância=$back)")
            }
        }
        val chair = pose.props.filterIsInstance<Prop.MachineChair>().firstOrNull()
        val bars = pose.props.filterIsInstance<Prop.WallBars>().firstOrNull()
        val front = pose.props.filterIsInstance<Prop.FrontMachineChair>().firstOrNull()
        if (Support.SEATED_ON_FRONT_MACHINE in pose.supports) {
            if (front == null) {
                add("sentado na cadeira de frente sem cadeira")
            } else {
                val pelvis = p.hip.y - Skeleton.PELVIS_DROP
                if (abs(pelvis - front.seatTop) > TOLERANCE) add("bacia fora do assento (y=$pelvis)")
                if (abs(p.hip.x - front.center) > front.seatHalfWidth) add("quadril fora da largura do assento (x=${p.hip.x})")
                if (front.backTop < p.shoulder.y) add("encosto abaixo dos ombros")
            }
        }
        if (Support.FEET_ON_FOOTRESTS in pose.supports) {
            if (front == null) {
                add("pés nos apoios sem cadeira")
            } else {
                for (side in Side.entries) {
                    val ankle = p.side(side).ankle
                    if (abs(ankle.y - Skeleton.ANKLE_HEIGHT - front.footTop) > TOLERANCE) add("$side pé fora do apoio (tornozelo y=${ankle.y})")
                }
            }
        }
        if (Support.FEET_ON_PLATE in pose.supports) {
            val plate = chair?.footPlate
            if (plate == null) {
                add("pés na plataforma sem plataforma")
            } else {
                for (side in Side.entries) {
                    val s = p.side(side)
                    for ((name, at) in listOf("ponta" to s.toe, "calcanhar" to s.heel)) {
                        val sole = PoseGeometry.sole(s.ankle, s.toe, at)
                        if (abs(sole.x - plate) > TOLERANCE) add("$side sola ($name) fora da plataforma (x=${sole.x})")
                        if (sole.y < -EPS) add("$side sola ($name) abaixo do chão")
                    }
                }
            }
        }
        if (Support.HANGING_BY_HANDS in pose.supports) {
            if (bars == null) {
                add("pendurado sem espaldar")
            } else {
                val bar = PoseGeometry.hangBar(bars)
                for (side in Side.entries) {
                    val hand = p.side(side).hand
                    if (hand.distanceTo(bar) > TOLERANCE) add("$side mão fora da barra de pendurar ($hand x $bar)")
                }
            }
        }
        if (Support.BACK_ON_WALL_BARS in pose.supports) {
            if (bars == null) {
                add("costas no espaldar sem espaldar")
            } else {
                val toBody = if (bars.wallOnLeft) 1.0 else -1.0
                val trunk = Skeleton.widths(p.view, Segment.TRUNK)
                for ((name, point, half) in listOf(Triple("quadril", p.hip, trunk.start / 2), Triple("ombro", p.shoulder, trunk.end / 2))) {
                    val distance = (point.x - bars.face) * toBody
                    if (abs(distance - half) > TOLERANCE) add("$name fora do espaldar (distância=$distance)")
                }
            }
        }
        if (Support.FAR_HAND_ON_WALL_BARS in pose.supports) {
            if (bars == null) {
                add("mão no espaldar sem espaldar")
            } else {
                val hand = p.far.hand
                val nearest = PoseGeometry.rungs(bars).minOf { it.distanceTo(hand) }
                if (nearest > TOLERANCE) add("FAR mão fora das barras do espaldar (distância=$nearest)")
            }
        }
        if (Support.NEAR_TOES_ON_FLOOR in pose.supports) {
            val s = p.near
            val toe = PoseGeometry.sole(s.ankle, s.toe, s.toe)
            val heel = PoseGeometry.sole(s.ankle, s.toe, s.heel)
            if (abs(toe.y) > TOLERANCE) add("NEAR ponta do pé fora do chão (sola y=${toe.y})")
            if (heel.y < -TOLERANCE) add("NEAR calcanhar abaixo do chão (sola y=${heel.y})")
        }
        if (Support.KNEES_ON_FLOOR in pose.supports) {
            val knee = Skeleton.widths(View.SIDE, Segment.SHIN).start / 2
            for (side in Side.entries) {
                val s = p.side(side)
                if (abs(s.knee.y - knee) > TOLERANCE) add("$side joelho fora do chão (y=${s.knee.y})")
                if (s.toe.y < -EPS || s.toe.y > TOLERANCE) add("$side ponta do pé fora do chão (y=${s.toe.y})")
            }
        }
        if (Support.SEATED_ON_MACHINE in pose.supports) {
            if (chair == null) {
                add("sentado na máquina sem máquina")
            } else {
                val surface = chair.seatTop + Skeleton.BACK_OFFSET
                if (abs(p.hip.y - surface) > TOLERANCE) add("quadril fora do assento (y=${p.hip.y})")
                if (p.hip.x < chair.seatBack || p.hip.x > chair.seatFront) add("quadril fora do comprimento do assento (x=${p.hip.x})")
                // O encosto e o eixo, quando a máquina os tem (a puxada e a remada baixa não têm).
                if (chair.backTop != null) {
                    val back = distanceToSegment(p.shoulder, Point(chair.seatBack, chair.seatTop), chair.backTop)
                    if (abs(back - Skeleton.BACK_OFFSET) > TOLERANCE) add("costas fora do encosto (distância=$back)")
                }
                if (chair.pivot != null) {
                    val knee = p.side(chair.padSide).knee
                    if (knee.distanceTo(chair.pivot) > TOLERANCE * 1.5) add("joelho fora do eixo do aparelho ($knee x ${chair.pivot})")
                }
            }
        }

        // Equilíbrio (14.1): só quando os pés são o único apoio declarado (no chão ou no banco).
        if (pose.supports.isNotEmpty() && pose.supports.all { it in FOOT_SUPPORTS }) {
            val xs = buildList {
                if (Support.FEET_ON_FLOOR in pose.supports) Side.entries.forEach { add(p.side(it).heel.x); add(p.side(it).toe.x) }
                if (Support.NEAR_FOOT_ON_FLOOR in pose.supports) { add(p.near.heel.x); add(p.near.toe.x) }
                if (Support.FAR_FOOT_ON_BENCH in pose.supports) { add(p.far.ankle.x); add(p.far.toe.x) }
            }
            val left = xs.min()
            val right = xs.max()
            val com = PoseGeometry.centerOfMass(p)
            if (com.x < left - EPS || com.x > right + EPS) add("sem equilíbrio: centro de massa em x=${com.x}, pés de $left a $right")
        }

        // Travessia (14.1): tronco, cabeça e pernas, COM A LARGURA da forma, não entram no aparelho mais que a
        // folga do contato. Os braços ficam de fora: passam ao lado do aparelho, e a camada do desenho resolve.
        // Com joelho e mão de trás no banco (remada), a perna da frente fica AO LADO dele, mais perto de quem vê (e é
        // desenhada na frente do aparelho): na projeção ela passa pelo banco sem atravessá-lo.
        val besideBench = if (Support.FAR_KNEE_AND_HAND_ON_BENCH in pose.supports) setOf("NEAR coxa", "NEAR perna") else emptySet()
        for ((name, shape) in bodyShapes(p)) {
            if (bench != null && name !in besideBench &&
                shape.entersRect(bench.left, bench.right, bench.top - Skeleton.BENCH_THICKNESS, bench.top)
            ) {
                add("$name atravessa o banco")
            }
            // Cadeira de frente: as coxas e a cabeça não entram no assento; o tronco apoia nele pela bacia e as pernas
            // descem na frente dele.
            if (front != null && (name.endsWith("coxa") || name == "cabeça") &&
                shape.entersRect(front.center - front.seatHalfWidth, front.center + front.seatHalfWidth, front.seatTop - Skeleton.BENCH_THICKNESS, front.seatTop)
            ) {
                add("$name atravessa o assento de frente")
            }
            if (bars != null) {
                val x = PoseGeometry.rungX(bars)
                if (shape.entersSegment(Point(x, 0.0), Point(x, bars.top)) || shape.entersRect(x - Skeleton.RUNG_RADIUS, x + Skeleton.RUNG_RADIUS, 0.0, bars.top)) {
                    add("$name atravessa o espaldar")
                }
            }
            if (incline != null) {
                if (shape.entersRect(incline.seatBack, incline.seatFront, incline.seatTop - Skeleton.BENCH_THICKNESS, incline.seatTop)) {
                    add("$name atravessa o assento do banco inclinado")
                }
                if (shape.entersSegment(Point(incline.seatBack, incline.seatTop), incline.backTop)) add("$name atravessa o encosto do banco inclinado")
            }
            if (chair != null) {
                if (shape.entersRect(chair.seatBack, chair.seatFront, chair.seatTop - Skeleton.BENCH_THICKNESS, chair.seatTop)) {
                    add("$name atravessa o assento")
                }
                if (chair.backTop != null && shape.entersSegment(Point(chair.seatBack, chair.seatTop), chair.backTop)) {
                    add("$name atravessa o encosto")
                }
            }
        }
        // Travessia do halter de lado (14.26): as anilhas não entram no banco nem no assento.
        for (dumbbell in pose.props.filterIsInstance<Prop.Dumbbell>().filter { it.grip == DumbbellGrip.SIDE_ON }) {
            val (a, b) = PoseGeometry.dumbbellPlates(p, dumbbell)
            val plates = Shape(a, b, Skeleton.DUMBBELL_RADIUS, Skeleton.DUMBBELL_RADIUS)
            val seats = buildList {
                bench?.let { add(listOf(it.left, it.right, it.top - Skeleton.BENCH_THICKNESS, it.top)) }
                incline?.let { add(listOf(it.seatBack, it.seatFront, it.seatTop - Skeleton.BENCH_THICKNESS, it.seatTop)) }
                chair?.let { add(listOf(it.seatBack, it.seatFront, it.seatTop - Skeleton.BENCH_THICKNESS, it.seatTop)) }
            }
            for ((l, r, bottom, top) in seats) {
                if (plates.entersRect(l, r, bottom, top)) add("halter ${dumbbell.side} atravessa o banco")
            }
        }
        // O cabo esticado não passa pela cabeça, pelo pescoço nem pelo tronco ("barra sempre à frente do rosto"); a
        // coluna do cabo e o braço dela até a polia não passam por nenhuma forma do corpo (14.28 A1).
        for (cable in pose.props.filterIsInstance<Prop.Cable>()) {
            val hand = p.side(cable.side).hand
            val column = Point(cable.column, 0.0)
            val columnTop = Point(cable.column, cable.pulley.y)
            for ((name, shape) in bodyShapes(p)) {
                if (name in listOf("tronco", "pescoço", "cabeça") && shape.entersSegment(cable.pulley, hand)) add("cabo atravessa $name")
                if (shape.entersSegment(column, columnTop) || shape.entersSegment(columnTop, cable.pulley)) {
                    add("$name atravessa a coluna do cabo")
                }
            }
        }
        if (chair?.pivot != null) {
            val pad = PoseGeometry.machinePad(p, chair)
            for ((name, shape) in legShapes(p)) {
                if (shape.gapTo(pad, PoseGeometry.PAD_RADIUS).first < -TOLERANCE) add("$name atravessa o rolo")
            }
        }

        // Contato sem sobreposição (14.11).
        for (c in contacts(pose)) {
            if (c.inFront != c.wantFront) {
                add(if (c.wantFront) "${c.name} atrás ${c.of}, e não à frente" else "${c.name} na frente ${c.of}, e não atrás")
            }
            if (c.gap < -CONTACT_OVERLAP) add("${c.name} entra ${c.into} (folga ${c.gap})")
            if (c.gap > CONTACT_GAP) add("${c.name} longe ${c.of}, e não rente (folga ${c.gap})")
        }
    }

    /**
     * Os contatos que a pose declara (14.11), cada um contra a forma mais próxima: o rolo da cadeira de máquina
     * contra a perna do lado dele; cada anilha do halter rente às pernas ([Prop.Dumbbell.alongLegs]) contra a
     * coxa e a perna do lado dele. Do halter, a folga que conta é a da anilha mais perto; as duas à frente.
     */
    fun contacts(pose: Pose): List<Contact> {
        val p = PoseGeometry.points(pose)
        val shapes = legShapes(p).toMap()
        return buildList {
            for (prop in pose.props) when (prop) {
                is Prop.MachineChair -> {
                    if (prop.pivot != null) {
                        val shin = shapes.getValue("${prop.padSide} perna")
                        val (gap, front) = shin.gapTo(PoseGeometry.machinePad(p, prop), PoseGeometry.PAD_RADIUS)
                        add(Contact("rolo", gap, front, wantFront = prop.pad == RollerSide.FRONT))
                    }
                    if (prop.thighPad) {
                        val thigh = shapes.getValue("${prop.padSide} coxa")
                        val (gap, front) = thigh.gapTo(PoseGeometry.thighPad(p, prop), Skeleton.THIGH_PAD_RADIUS)
                        add(Contact("rolo da coxa", gap, front, of = "da coxa", into = "na coxa"))
                    }
                }
                is Prop.Dumbbell -> if (prop.alongLegs) {
                    val legs = listOf(shapes.getValue("${prop.side} coxa"), shapes.getValue("${prop.side} perna"))
                    val (back, front) = PoseGeometry.dumbbellPlates(p, prop)
                    val plates = listOf(back, front).map { c -> legs.map { it.gapTo(c, Skeleton.DUMBBELL_RADIUS) }.minBy { it.first } }
                    add(Contact("halter ${prop.side}", plates.minOf { it.first }, plates.all { it.second }))
                }
                is Prop.Kettlebell -> {
                    // O tronco de cima para baixo, para a frente dele ser a do boneco ([PoseGeometry.front]).
                    val w = Skeleton.widths(p.view, Segment.TRUNK)
                    val chest = Shape(p.shoulder, p.hip, w.end / 2, w.start / 2)
                    val (gap, front) = chest.gapTo(PoseGeometry.kettlebellCenter(p, prop.side), Skeleton.KETTLEBELL_RADIUS)
                    add(Contact("kettlebell", gap, front, of = "do peito", into = "no peito"))
                }
                is Prop.FrontMachineChair -> for (side in Side.entries) {
                    // A almofada do lado de fora do joelho: "à frente" aqui é para fora.
                    val pad = PoseGeometry.kneePad(p, side)
                    val legs = listOf(shapes.getValue("$side coxa"), shapes.getValue("$side perna"))
                    val gap = legs.minOf { it.gapTo(pad, Skeleton.KNEE_PAD_RADIUS).first }
                    val outside = (pad.x - p.side(side).knee.x) * (if (side == Side.NEAR) 1.0 else -1.0) > 0
                    add(Contact("almofada $side", gap, outside, of = "do joelho", into = "no joelho"))
                }
                is Prop.FlatBench, is Prop.InclineBench, is Prop.WallBars, is Prop.AbWheel, is Prop.Cable -> Unit
            }
        }
    }

    /**
     * A borda do banco nas costas ([Support.UPPER_BACK_ON_BENCH_EDGE]): [gap] é a distância da quina da frente do
     * tampo à forma do tronco (negativa se entra), [fraction] onde ela encosta, do quadril (0) ao ombro (1), e
     * [inFront] se a quina está na frente do tronco, e não nas costas.
     */
    data class Edge(val gap: Double, val fraction: Double, val inFront: Boolean)

    fun backEdge(pose: Pose, bench: Prop.FlatBench): Edge {
        val p = PoseGeometry.points(pose)
        val corner = Point(bench.right, bench.top)
        val ab = p.shoulder - p.hip
        val len2 = ab.x * ab.x + ab.y * ab.y
        val f = (((corner.x - p.hip.x) * ab.x + (corner.y - p.hip.y) * ab.y) / len2).coerceIn(0.0, 1.0)
        val q = p.hip + ab * f
        val gap = corner.distanceTo(q) - Skeleton.halfWidth(p.view, Segment.TRUNK, f)
        // A frente do tronco: o eixo de cima para baixo, girado como em [PoseGeometry.front].
        val front = PoseGeometry.front((p.hip - p.shoulder) * (1.0 / kotlin.math.sqrt(len2)))
        return Edge(gap, f, (corner.x - q.x) * front.x + (corner.y - q.y) * front.y > 0)
    }

    /** Os apoios que existem na vista de frente: em pé; sentado na cadeira vista de frente, com os pés nos apoios. */
    private val FRONT_SUPPORTS = setOf(Support.FEET_ON_FLOOR, Support.SEATED_ON_FRONT_MACHINE, Support.FEET_ON_FOOTRESTS)

    /** O raio da polia do cabo, para o enquadramento. */
    const val PULLEY_RADIUS = 0.03

    /** Os apoios que são pés: com só eles declarados, a pose precisa de equilíbrio. */
    private val FOOT_SUPPORTS = setOf(Support.FEET_ON_FLOOR, Support.NEAR_FOOT_ON_FLOOR, Support.FAR_FOOT_ON_BENCH)

    /** Uma forma afilada do corpo: de [a] (meia-largura [ha]) a [b] (meia-largura [hb]). */
    private class Shape(val a: Point, val b: Point, val ha: Double, val hb: Double) {
        private fun samples() = (0..SAMPLES).map { i ->
            val f = i.toDouble() / SAMPLES
            (a + (b - a) * f) to (ha + (hb - ha) * f)
        }

        fun entersRect(left: Double, right: Double, bottom: Double, top: Double) = samples().any { (q, h) ->
            val dx = maxOf(left - q.x, q.x - right)
            val dy = maxOf(bottom - q.y, q.y - top)
            val signed = if (dx <= 0 && dy <= 0) maxOf(dx, dy) else kotlin.math.hypot(maxOf(dx, 0.0), maxOf(dy, 0.0))
            signed < h - TOLERANCE
        }

        fun entersSegment(from: Point, to: Point) = samples().any { (q, h) -> distanceToSegment(q, from, to) < h - TOLERANCE }

        /**
         * A folga entre o círculo de centro [c] e raio [r] e esta forma (negativa se entram uma na outra), e se o
         * círculo está à frente dela ([PoseGeometry.front]) no ponto mais perto.
         */
        fun gapTo(c: Point, r: Double): Pair<Double, Boolean> {
            val front = PoseGeometry.front((b - a) * (1.0 / a.distanceTo(b)))
            return (0..FINE_SAMPLES).map { i ->
                val f = i.toDouble() / FINE_SAMPLES
                val q = a + (b - a) * f
                val gap = c.distanceTo(q) - (ha + (hb - ha) * f) - r
                gap to ((c.x - q.x) * front.x + (c.y - q.y) * front.y > 0)
            }.minBy { it.first }
        }
    }

    /** As formas de tronco, pescoço, cabeça e pernas, com a largura da vista ([Skeleton.widths]). */
    private fun bodyShapes(p: BodyPoints): List<Pair<String, Shape>> {
        fun shape(segment: Segment, a: Point, b: Point): Shape {
            val w = Skeleton.widths(p.view, segment)
            return Shape(a, b, w.start / 2, w.end / 2)
        }
        return buildList {
            add("tronco" to shape(Segment.TRUNK, p.hip, p.shoulder))
            add("pescoço" to shape(Segment.NECK, p.shoulder, p.neckTop))
            add("cabeça" to Shape(p.headCenter, p.headCenter, Skeleton.HEAD_HALF_WIDTH, Skeleton.HEAD_HALF_WIDTH))
            addAll(legShapes(p))
        }
    }

    /** As formas de coxa e perna de cada lado, com a largura da vista. */
    private fun legShapes(p: BodyPoints): List<Pair<String, Shape>> = buildList {
        val thigh = Skeleton.widths(p.view, Segment.THIGH)
        val shin = Skeleton.widths(p.view, Segment.SHIN)
        for (side in Side.entries) {
            val s = p.side(side)
            add("$side coxa" to Shape(s.hip, s.knee, thigh.start / 2, thigh.end / 2))
            add("$side perna" to Shape(s.knee, s.ankle, shin.start / 2, shin.end / 2))
        }
    }

    private fun namedPoints(p: BodyPoints): List<Pair<String, Point>> = buildList {
        add("quadril" to p.hip)
        add("ombro" to p.shoulder)
        add("pescoço" to p.neckTop)
        for (side in Side.entries) {
            val s = p.side(side)
            add("$side cotovelo" to s.elbow)
            add("$side mão" to s.hand)
            add("$side joelho" to s.knee)
            add("$side tornozelo" to s.ankle)
            add("$side ponta do pé" to s.toe)
            add("$side calcanhar" to s.heel)
        }
    }

    private fun distanceToSegment(p: Point, a: Point, b: Point): Double {
        val ab = b - a
        val len2 = ab.x * ab.x + ab.y * ab.y
        val t = (((p.x - a.x) * ab.x + (p.y - a.y) * ab.y) / len2).coerceIn(0.0, 1.0)
        return p.distanceTo(a + ab * t)
    }

    private fun inFrame(point: Point, radius: Double): Boolean =
        point.x - radius >= -EPS && point.x + radius <= Skeleton.FRAME_WIDTH + EPS &&
            point.y + radius <= Skeleton.FRAME_HEIGHT + EPS

    private const val EPS = 1e-9
    private const val SAMPLES = 40
    private const val FINE_SAMPLES = 400
}
