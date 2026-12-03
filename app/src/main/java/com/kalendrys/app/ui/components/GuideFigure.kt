package com.kalendrys.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.kalendrys.app.domain.guide.BodyPoints
import com.kalendrys.app.domain.guide.CableGrip
import com.kalendrys.app.domain.guide.DumbbellGrip
import com.kalendrys.app.domain.guide.GuideViewport
import com.kalendrys.app.domain.guide.Point
import com.kalendrys.app.domain.guide.Pose
import com.kalendrys.app.domain.guide.PoseCheck
import com.kalendrys.app.domain.guide.PoseGeometry
import com.kalendrys.app.domain.guide.Prop
import com.kalendrys.app.domain.guide.Segment
import com.kalendrys.app.domain.guide.Side
import com.kalendrys.app.domain.guide.Skeleton
import com.kalendrys.app.domain.guide.View
import kotlin.math.atan2

/**
 * A figura do guia ilustrado (v1.13.0, ADR-0005 3.2, 13.3 e 14.1): o boneco da [pose], desenhado em Canvas com
 * as cores do tema, no recorte [viewport] do exercício (o mesmo em todos os passos).
 *
 * - Formas, não traços: cada segmento é uma forma cheia afilada, com a largura das duas pontas da tabela do
 *   domínio ([Skeleton.widths], uma por vista), e um círculo em cada articulação; tronco próprio (ombros mais
 *   largos que a cintura), pescoço, cabeça oval, mão e pé com calcanhar e ponta.
 * - Cores OPACAS: corpo na cor do texto; o lado de trás numa cor sólida, a mistura do corpo com o fundo; o que
 *   trabalha ([highlight]) e o halter na cor primária; o aparelho na cor de contorno. Na vista de frente os
 *   dois lados ficam na cor cheia (estão à mesma distância de quem vê).
 * - Camadas, na vista de lado: membros de trás, aparelho, tronco e cabeça, membros da frente (é o que faz o
 *   braço da frente passar NA FRENTE do banco). Na de frente: pernas, tronco e cabeça, braços. Da cadeira de
 *   máquina, só o rolo e a alça vêm na frente (14.11): a estrutura toda, com o braço do rolo, fica atrás.
 *
 * DECORATIVA para o leitor de tela: o texto do passo basta sozinho (ADR-0005 4).
 */
@Composable
fun GuideFigure(pose: Pose, highlight: Set<Segment>, viewport: GuideViewport, modifier: Modifier = Modifier) {
    val background = MaterialTheme.colorScheme.surface
    val colors = FigureColors(
        body = MaterialTheme.colorScheme.onSurface,
        primary = MaterialTheme.colorScheme.primary,
        background = background,
        equipment = lerp(MaterialTheme.colorScheme.outline, background, 0.25f),
        floor = MaterialTheme.colorScheme.outline,
    )
    // A geometria da pose uma vez por passo mostrado, não a cada quadro nem a cada recomposição (14.16).
    val points = remember(pose) { PoseGeometry.points(pose) }
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(viewport.aspect.toFloat())
            .clearAndSetSemantics {},
    ) {
        Figure(this, viewport, colors, pose, points, highlight).draw()
    }
}

private class FigureColors(val body: Color, val primary: Color, val background: Color, val equipment: Color, val floor: Color) {
    /** O lado de trás: uma cor sólida entre a da frente e a do fundo (sem transparência, 14.1). */
    fun far(color: Color) = lerp(color, background, FAR_MIX)
}

/** Desenha uma pose; [at] leva um ponto do mundo para o Canvas, e [px] uma medida do mundo para pixels. */
private class Figure(
    val scope: DrawScope,
    val viewport: GuideViewport,
    val colors: FigureColors,
    val pose: Pose,
    val p: BodyPoints,
    val highlight: Set<Segment>,
) {
    private val scale = scope.size.width / viewport.width

    private fun at(q: Point) = Offset(((q.x - viewport.left) * scale).toFloat(), ((viewport.top - q.y) * scale).toFloat())
    private fun px(d: Double) = (d * scale).toFloat()

    /** Na vista de lado o lado de trás fica mais apagado; na de frente os dois lados estão na mesma distância. */
    private fun behind(side: Side?) = side == Side.FAR && pose.view == View.SIDE

    private fun bodyColor(segment: Segment, side: Side?) =
        (if (segment in highlight) colors.primary else colors.body).let { if (behind(side)) colors.far(it) else it }

    fun draw() {
        // Chão, na largura toda.
        val floorY = at(Point(0.0, 0.0)).y
        scope.drawLine(colors.floor, Offset(0f, floorY), Offset(scope.size.width, floorY), strokeWidth = px(FLOOR).coerceAtLeast(1.5f))
        when (pose.view) {
            View.SIDE -> {
                legs(Side.FAR)
                arm(Side.FAR)
                equipment()
                trunkAndHead()
                legs(Side.NEAR)
                machinePad()
                machineHandle()
                cableGrip()
                arm(Side.NEAR)
            }
            // De frente, do mais longe para o mais perto de quem vê (14.17); sem encurtamento, a ordem de sempre:
            // pernas, tronco e cabeça, braços.
            View.FRONT -> {
                // A camada do aparelho, declarada, antes de todo o corpo (fora da ordem por profundidade); as almofadas
                // entram logo depois da última parte das pernas (14.31 N1).
                equipment()
                frontBody()
            }
        }
    }

    /** O corpo de frente, do mais longe para o mais perto de quem vê (14.17), com as almofadas depois das pernas. */
    private fun frontBody() {
        val legs = PoseGeometry.BodyPart.entries.take(6).toSet()
        var legsLeft = legs.size
        PoseGeometry.frontOrder(pose).forEach { part ->
            val side = part.side ?: Side.NEAR
            when (part) {
                PoseGeometry.BodyPart.FAR_FOOT, PoseGeometry.BodyPart.NEAR_FOOT -> foot(side)
                PoseGeometry.BodyPart.FAR_SHIN, PoseGeometry.BodyPart.NEAR_SHIN -> shin(side)
                PoseGeometry.BodyPart.FAR_THIGH, PoseGeometry.BodyPart.NEAR_THIGH -> thigh(side)
                PoseGeometry.BodyPart.TRUNK -> trunk()
                PoseGeometry.BodyPart.NECK -> neck()
                PoseGeometry.BodyPart.HEAD -> head()
                PoseGeometry.BodyPart.FAR_UPPER_ARM, PoseGeometry.BodyPart.NEAR_UPPER_ARM -> upperArm(side)
                PoseGeometry.BodyPart.FAR_FOREARM, PoseGeometry.BodyPart.NEAR_FOREARM -> forearm(side)
            }
            if (part in legs && --legsLeft == 0) frontPads()
        }
    }

    /** As almofadas da cadeira de frente, do lado de fora dos joelhos: na frente das pernas (14.11). */
    private fun frontPads() {
        if (pose.props.none { it is Prop.FrontMachineChair }) return
        for (side in Side.entries) scope.drawCircle(colors.equipment, px(Skeleton.KNEE_PAD_RADIUS), at(PoseGeometry.kneePad(p, side)))
    }

    /**
     * A cadeira vista de frente (B3, lote 6), na camada do aparelho: sapata e coluna sob o assento, o encosto atrás
     * do tronco, o assento, as alavancas do eixo sob o assento até as almofadas e os apoios dos pés, e as alças
     * saindo do assento até as mãos.
     */
    private fun frontChair(chair: Prop.FrontMachineChair) {
        val c = colors.equipment
        val frame = chair.seatTop - Skeleton.BENCH_THICKNESS
        val pivot = Point(chair.center, frame - 0.04)
        line(Point(chair.center - 0.12, FOOT_PAD / 2), Point(chair.center + 0.12, FOOT_PAD / 2), FOOT_PAD, c)
        line(Point(chair.center, 0.0), Point(chair.center, frame), LEG * 1.4, c)
        rect(chair.center - FRONT_BACKREST, chair.seatTop, chair.center + FRONT_BACKREST, chair.backTop, c)
        for (side in Side.entries) {
            val s = p.side(side)
            line(pivot, PoseGeometry.kneePad(p, side), LEVER, c)
            val rest = Point(s.ankle.x, chair.footTop)
            line(pivot, rest, LEVER, c)
            line(rest - Point(FOOTREST, 0.0), rest + Point(FOOTREST, 0.0), FOOT_PAD, c)
            val edge = chair.center + (if (side == Side.NEAR) 1 else -1) * chair.seatHalfWidth
            line(Point(edge, chair.seatTop - Skeleton.BENCH_THICKNESS / 2), s.hand, HANDLE, c)
            scope.drawCircle(colors.floor, px(HANDLE), at(s.hand))
        }
        rect(chair.center - chair.seatHalfWidth, frame, chair.center + chair.seatHalfWidth, chair.seatTop, c)
    }

    // ---- Corpo ----

    private fun legs(side: Side) {
        foot(side)
        shin(side)
        thigh(side)
    }

    private fun shin(side: Side) {
        val s = p.side(side)
        segment(Segment.SHIN, s.knee, s.ankle, bodyColor(Segment.SHIN, side), pose.limbs(side).shinDepth)
    }

    private fun thigh(side: Side) {
        val s = p.side(side)
        segment(Segment.THIGH, s.hip, s.knee, bodyColor(Segment.THIGH, side), pose.limbs(side).thighDepth)
    }

    private fun arm(side: Side) {
        upperArm(side)
        forearm(side)
    }

    private fun upperArm(side: Side) {
        val s = p.side(side)
        segment(Segment.UPPER_ARM, s.shoulder, s.elbow, bodyColor(Segment.UPPER_ARM, side), pose.limbs(side).upperArmDepth)
    }

    /** O antebraço, com o que a mão segura e a mão por cima. */
    private fun forearm(side: Side) {
        val s = p.side(side)
        segment(Segment.FOREARM, s.elbow, s.hand, bodyColor(Segment.FOREARM, side), pose.limbs(side).forearmDepth)
        pose.props.filterIsInstance<Prop.Dumbbell>().firstOrNull { it.side == side }?.let { dumbbell(it, side) }
        if (pose.props.any { it is Prop.Kettlebell && it.side == side }) kettlebell(side)
        if (pose.props.any { it is Prop.AbWheel && it.side == side }) abWheel(s.hand, side)
        // A mão por cima da pegada.
        scope.drawCircle(bodyColor(Segment.FOREARM, side), radius = px(Skeleton.HAND_RADIUS), center = at(s.hand))
    }

    private fun trunkAndHead() {
        trunk()
        neck()
        head()
    }

    private fun trunk() {
        val trunk = bodyColor(Segment.TRUNK, null)
        if (pose.view == View.FRONT) frontTrunk(trunk) else taper(Segment.TRUNK, p.hip, p.shoulder, trunk)
    }

    private fun neck() = taper(Segment.NECK, p.shoulder, p.neckTop, bodyColor(Segment.NECK, null))

    private fun head() {
        // Cabeça oval, alinhada com o pescoço.
        val center = at(p.headCenter)
        val up = p.headCenter - p.neckTop
        val degrees = Math.toDegrees(atan2(up.x, up.y)).toFloat()
        val hw = px(Skeleton.HEAD_HALF_WIDTH)
        val hh = px(Skeleton.HEAD_HALF_HEIGHT)
        scope.rotate(degrees, pivot = center) {
            drawOval(bodyColor(Segment.HEAD, null), topLeft = Offset(center.x - hw, center.y - hh), size = Size(2 * hw, 2 * hh))
        }
    }

    /** Tronco de frente: um trapézio dos ombros à bacia, mais largo nos ombros, com os ombros arredondados. */
    private fun frontTrunk(color: Color) {
        val w = Skeleton.widths(View.FRONT, Segment.TRUNK)
        val pelvis = p.hip - Point(0.0, Skeleton.PELVIS_DROP)
        polygon(
            listOf(
                pelvis + Point(-w.start / 2, 0.0),
                pelvis + Point(w.start / 2, 0.0),
                p.shoulder + Point(w.end / 2, 0.0),
                p.shoulder + Point(-w.end / 2, 0.0),
            ),
            color,
        )
        val deltoid = px(Skeleton.widths(View.FRONT, Segment.UPPER_ARM).start / 2 + 0.008)
        for (side in Side.entries) scope.drawCircle(color, deltoid, at(p.side(side).shoulder))
    }

    /** O pé: de lado, do calcanhar à ponta, com a sola no chão; de frente, um toco baixo para fora. */
    private fun foot(side: Side) {
        val s = p.side(side)
        val color = bodyColor(Segment.FOOT, side)
        if (pose.view == View.FRONT) {
            val drop = Point(0.0, Skeleton.ANKLE_HEIGHT / 2)
            taper(Segment.FOOT, s.heel - drop, s.toe - drop, color)
            return
        }
        val f = (s.toe - s.ankle) * (1.0 / s.toe.distanceTo(s.ankle))
        val down = Point(f.y, -f.x)
        val sole = Skeleton.ANKLE_HEIGHT
        polygon(
            listOf(
                s.ankle - f * 0.012 - down * 0.022,
                s.heel + down * 0.01,
                s.heel + down * sole,
                s.toe + down * sole,
                s.toe + down * (sole - 0.022),
                s.ankle + f * 0.03 - down * 0.012,
            ),
            color,
        )
    }

    // ---- Halter e aparelho ----

    /**
     * O halter, na cor primária; a mão vem por cima. De ponta: anilha de trás, pegada e anilha da frente, na
     * diagonal. De lado (14.26): a haste atravessada em relação ao antebraço e uma anilha de canto em cada ponta.
     */
    private fun dumbbell(dumbbell: Prop.Dumbbell, side: Side) {
        val color = if (behind(side)) colors.far(colors.primary) else colors.primary
        if (dumbbell.grip == DumbbellGrip.SIDE_ON) {
            sideDumbbell(dumbbell, color)
            return
        }
        val hand = p.side(side).hand
        val backColor = lerp(color, colors.background, 0.3f)
        val (back, front) = PoseGeometry.dumbbellPlates(hand)
        scope.drawLine(backColor, at(back), at(front), strokeWidth = px(DUMBBELL_HANDLE), cap = StrokeCap.Round)
        scope.drawCircle(backColor, px(Skeleton.DUMBBELL_RADIUS), at(back))
        scope.drawCircle(color, px(Skeleton.DUMBBELL_RADIUS), at(front))
        scope.drawCircle(lerp(color, colors.background, 0.45f), px(Skeleton.DUMBBELL_RADIUS * 0.35), at(front))
    }

    /** O halter de lado (14.26): a haste de anilha a anilha e cada anilha vista de canto, um retângulo arredondado. */
    private fun sideDumbbell(dumbbell: Prop.Dumbbell, color: Color) {
        val (a, b) = PoseGeometry.dumbbellPlates(p, dumbbell)
        scope.drawLine(lerp(color, colors.background, 0.3f), at(a), at(b), strokeWidth = px(DUMBBELL_HANDLE), cap = StrokeCap.Round)
        val handle = (b - a) * (1.0 / a.distanceTo(b))
        val across = Point(-handle.y, handle.x)
        for (c in listOf(a, b)) {
            val t = handle * (Skeleton.DUMBBELL_PLATE / 2)
            val r = across * Skeleton.DUMBBELL_RADIUS
            polygon(listOf(c - t - r, c + t - r, c + t + r, c - t + r), color)
        }
    }

    /**
     * Kettlebell (B3, lote 3), na cor primária como o halter: a alça, um aro em volta das mãos, e o corpo logo
     * abaixo, por cima da parte de baixo do aro; a mão vem por cima da alça ([arm]).
     */
    private fun kettlebell(side: Side) {
        val color = if (behind(side)) colors.far(colors.primary) else colors.primary
        val center = PoseGeometry.kettlebellCenter(p, side)
        val up = (p.shoulder - p.hip) * (1.0 / p.shoulder.distanceTo(p.hip))
        val handle = center + up * (Skeleton.KETTLEBELL_RADIUS + Skeleton.KETTLEBELL_HANDLE * 0.4)
        scope.drawCircle(
            lerp(color, colors.background, 0.3f),
            radius = px(Skeleton.KETTLEBELL_HANDLE * 0.9),
            center = at(handle),
            style = Stroke(width = px(KETTLEBELL_HANDLE_WIDTH)),
        )
        scope.drawCircle(color, px(Skeleton.KETTLEBELL_RADIUS), at(center))
    }

    private fun equipment() {
        for (prop in pose.props) when (prop) {
            is Prop.FlatBench -> bench(prop)
            is Prop.MachineChair -> chair(prop)
            is Prop.InclineBench -> inclineBench(prop)
            is Prop.WallBars -> wallBars(prop)
            is Prop.Cable -> cable(prop)
            is Prop.FrontMachineChair -> frontChair(prop)
            is Prop.Dumbbell, is Prop.Kettlebell, is Prop.AbWheel -> Unit
        }
    }

    /**
     * O espaldar (B3, lote 4), todo na camada do aparelho: a coluna do chão ao alto, as barras vistas de ponta e,
     * se houver, o braço que sai do alto da coluna com a barra de pendurar na ponta (nada nasce de articulação).
     */
    private fun wallBars(bars: Prop.WallBars) {
        val c = colors.equipment
        val x = PoseGeometry.rungX(bars)
        line(Point(x - 0.05, FOOT_PAD / 2), Point(x + 0.05, FOOT_PAD / 2), FOOT_PAD, c)
        line(Point(x, 0.0), Point(x, bars.top), LEG * 1.4, c)
        val bar = PoseGeometry.hangBar(bars)
        if (bars.hangReach > 0.0) line(Point(x, bars.top), bar, LEG, c)
        val rung = lerp(colors.equipment, colors.floor, 0.5f)
        for (r in PoseGeometry.rungs(bars) + bar) scope.drawCircle(rung, px(Skeleton.RUNG_RADIUS), at(r))
    }

    /** A roda abdominal (B3, lote 4), na cor primária como o halter: o pneu, o aro e o eixo; a mão vem por cima. */
    private fun abWheel(hand: Point, side: Side) {
        val color = if (behind(side)) colors.far(colors.primary) else colors.primary
        scope.drawCircle(color, px(Skeleton.WHEEL_RADIUS), at(hand))
        scope.drawCircle(lerp(color, colors.background, 0.45f), px(Skeleton.WHEEL_RADIUS * 0.55), at(hand))
        scope.drawCircle(color, px(Skeleton.WHEEL_RADIUS * 0.2), at(hand))
    }

    /**
     * O banco inclinado (B3, lote 3), todo na camada do aparelho, como a cadeira (14.11): sapata no chão, coluna sob
     * o assento, assento, encosto e a escora do encosto saindo da armação do assento (nenhuma peça nasce de
     * articulação do corpo). A face da frente do encosto é a linha das costas; a espessura fica para trás dela.
     */
    private fun inclineBench(bench: Prop.InclineBench) {
        val c = colors.equipment
        val mid = (bench.seatBack + bench.seatFront) / 2
        val frame = bench.seatTop - Skeleton.BENCH_THICKNESS
        line(Point(bench.seatBack - 0.04, FOOT_PAD / 2), Point(bench.seatFront + 0.04, FOOT_PAD / 2), FOOT_PAD, c)
        line(Point(mid, frame), Point(mid, 0.0), LEG * 1.4, c)
        val bottom = Point(bench.seatBack, bench.seatTop)
        val dir = (bench.backTop - bottom) * (1.0 / bench.backTop.distanceTo(bottom))
        val behind = Point(-dir.y, dir.x) * (BACKREST / 2)
        // A escora: da armação, sob o meio do assento, até o meio do encosto, por trás dele.
        val brace = bottom + (bench.backTop - bottom) * 0.45 + behind * 2.0
        line(Point(mid, frame), brace, LEG, c)
        rect(bench.seatBack, frame, bench.seatFront, bench.seatTop, c)
        line(bottom + behind, bench.backTop + behind, BACKREST, c)
    }

    /** O banco reto: o tampo cheio e dois pés até o chão, com sapata. */
    private fun bench(bench: Prop.FlatBench) {
        val c = colors.equipment
        val inset = (bench.right - bench.left) * 0.12
        for (x in listOf(bench.left + inset, bench.right - inset)) {
            line(Point(x, bench.top), Point(x, 0.0), LEG, c)
            line(Point(x - 0.04, FOOT_PAD / 2), Point(x + 0.04, FOOT_PAD / 2), FOOT_PAD, c)
        }
        rect(bench.left, bench.top - Skeleton.BENCH_THICKNESS, bench.right, bench.top, c)
    }

    /**
     * A cadeira de máquina, toda na camada do aparelho (14.11): base no chão, coluna central sob o assento,
     * assento, encosto, o suporte do eixo saindo da armação do assento (nenhuma peça nasce de articulação do
     * corpo), o braço que leva o rolo e a haste da alça. Na frente da perna, depois, só o rolo; e a alça.
     */
    private fun chair(chair: Prop.MachineChair) {
        val c = colors.equipment
        val mid = (chair.seatBack + chair.seatFront) / 2
        val frame = chair.seatTop - Skeleton.BENCH_THICKNESS
        line(Point(chair.seatBack - 0.04, FOOT_PAD / 2), Point(chair.seatFront + 0.04, FOOT_PAD / 2), FOOT_PAD, c)
        line(Point(mid, chair.seatTop), Point(mid, 0.0), LEG * 1.4, c)
        val pivot = chair.pivot
        if (pivot != null) {
            // O suporte do eixo: da armação, sob a frente do assento, sobe na diagonal até o eixo.
            line(Point(chair.seatFront - PIVOT_ARM_BACK, frame), pivot, LEG, c)
            line(Point(mid, frame), Point(chair.seatFront - PIVOT_ARM_BACK, frame), LEG, c)
            // O braço do aparelho, do eixo ao rolo (o rolo vem junto da perna, em [machinePad]).
            line(pivot, PoseGeometry.machinePad(p, chair), LEVER, c)
            scope.drawCircle(c, px(LEVER), at(pivot))
        }
        // O rolo das coxas: preso à coluna do cabo, se houver, ou à armação sob o assento (14.28 A2); o rolo vem
        // por cima, em [machinePad].
        if (chair.thighPad) {
            val cable = pose.props.filterIsInstance<Prop.Cable>().firstOrNull()
            line(PoseGeometry.thighPadAnchor(p, chair, cable), PoseGeometry.thighPad(p, chair), LEG, c)
        }
        // A plataforma dos pés: a base vai até ela, e a face dela é onde as solas encostam.
        chair.footPlate?.let { plate ->
            line(Point(chair.seatFront, FOOT_PAD / 2), Point(plate + PLATE / 2, FOOT_PAD / 2), FOOT_PAD, c)
            line(Point(plate + PLATE / 2, 0.0), Point(plate + PLATE / 2, PLATE_HEIGHT), PLATE, c)
        }
        rect(chair.seatBack, frame, chair.seatFront, chair.seatTop, c)
        // O encosto: a face da frente é a linha das costas; a espessura fica para trás dela.
        chair.backTop?.let { top ->
            val bottom = Point(chair.seatBack, chair.seatTop)
            val dir = (top - bottom) * (1.0 / top.distanceTo(bottom))
            val behind = Point(-dir.y, dir.x) * (BACKREST / 2)
            line(bottom + behind, top + behind, BACKREST, c)
        }
        // A haste da alça: de dentro do assento até a ponta de trás da alça (a alça vem na frente).
        if (chair.handles) {
            val grip = handleGrip(chair)
            line(Point(grip.first.x, chair.seatTop - Skeleton.BENCH_THICKNESS / 2), grip.first, HANDLE, c)
        }
    }

    /**
     * O cabo (B3, lote 5), na camada do aparelho: a coluna do chão até a altura da polia, o braço até ela, a polia e
     * o cabo esticado até as mãos. A barra ou o puxador vêm na frente ([cableGrip]), com a mão por cima.
     */
    private fun cable(cable: Prop.Cable) {
        val c = colors.equipment
        val column = PoseGeometry.cableColumn(cable)
        line(Point(column - 0.05, FOOT_PAD / 2), Point(column + 0.05, FOOT_PAD / 2), FOOT_PAD, c)
        line(Point(column, 0.0), Point(column, cable.pulley.y), LEG * 1.4, c)
        line(Point(column, cable.pulley.y), cable.pulley, LEG, c)
        line(cable.pulley, p.side(cable.side).hand, CABLE, lerp(colors.equipment, colors.floor, 0.5f))
        scope.drawCircle(c, px(PoseCheck.PULLEY_RADIUS), at(cable.pulley))
    }

    /**
     * A barra ou o puxador na ponta do cabo, na frente, com a mão por cima ([arm] vem depois), na cor de contorno.
     * De lado, a barra é vista de ponta (um toco além da mão); o puxador, um triângulo sob a mão.
     */
    private fun cableGrip() {
        val cable = pose.props.filterIsInstance<Prop.Cable>().firstOrNull() ?: return
        val hand = p.side(cable.side).hand
        when (cable.grip) {
            CableGrip.BAR -> scope.drawCircle(colors.floor, px(Skeleton.HAND_RADIUS + 0.008), at(hand))
            CableGrip.HANDLE -> {
                val toPulley = (cable.pulley - hand) * (1.0 / cable.pulley.distanceTo(hand))
                val across = Point(-toPulley.y, toPulley.x) * 0.035
                polygon(listOf(hand + toPulley * 0.045, hand + across, hand - across), colors.floor)
            }
        }
    }

    /** A alça ao lado do assento: da ponta de trás, sob a mão, até um pedaço além dela, para frente. */
    private fun handleGrip(chair: Prop.MachineChair): Pair<Point, Point> {
        // (Só para a máquina com alças, [Prop.MachineChair.handles].)
        val hand = p.side(chair.padSide).hand
        return Point(hand.x - HANDLE_BACK, hand.y) to Point(hand.x + HANDLE_FRONT, hand.y)
    }

    /**
     * O rolo, tangente à perna da frente perto do tornozelo (na frente dela na extensora, atrás na flexora), e o
     * rolo das coxas, tangente a elas por cima: as únicas peças da máquina na frente da perna (14.11).
     */
    private fun machinePad() {
        val chair = pose.props.filterIsInstance<Prop.MachineChair>().firstOrNull() ?: return
        if (chair.pivot != null) scope.drawCircle(colors.equipment, px(PoseGeometry.PAD_RADIUS), at(PoseGeometry.machinePad(p, chair)))
        if (chair.thighPad) scope.drawCircle(colors.equipment, px(Skeleton.THIGH_PAD_RADIUS), at(PoseGeometry.thighPad(p, chair)))
    }

    /**
     * A alça na frente, com a mão por cima ([arm] vem depois) e um pedaço aparecendo além da mão (14.11), na
     * cor de contorno: mais forte que a do aparelho, para não sumir contra o assento atrás dela.
     */
    private fun machineHandle() {
        val chair = pose.props.filterIsInstance<Prop.MachineChair>().firstOrNull()?.takeIf { it.handles } ?: return
        val (back, front) = handleGrip(chair)
        line(back, front, HANDLE, colors.floor)
        scope.drawCircle(colors.floor, px(HANDLE * 0.9), at(front))
    }

    // ---- Primitivas ----

    /**
     * Um segmento do corpo: a forma afilada de sempre ou, se ele sai do plano ([depth], 14.17) e o comprimento
     * aparente ficou menor que a largura, só a junta, na largura da ponta de dentro.
     */
    private fun segment(segment: Segment, a: Point, b: Point, color: Color, depth: Double) {
        if (depth != 0.0 && PoseGeometry.appearsAsJoint(a.distanceTo(b), segment, pose.view)) {
            scope.drawCircle(color, px(Skeleton.widths(pose.view, segment).start / 2), at(a))
            return
        }
        taper(segment, a, b, color)
    }

    /** Forma afilada de [a] a [b], com a largura da tabela da vista e um círculo em cada ponta (articulação). */
    private fun taper(segment: Segment, a: Point, b: Point, color: Color) {
        val w = Skeleton.widths(pose.view, segment)
        val ra = w.start / 2
        val rb = w.end / 2
        val length = a.distanceTo(b)
        if (length > 1e-9) {
            val dir = (b - a) * (1.0 / length)
            val n = Point(-dir.y, dir.x)
            polygon(listOf(a + n * ra, b + n * rb, b - n * rb, a - n * ra), color, round = false)
        }
        scope.drawCircle(color, px(ra), at(a))
        scope.drawCircle(color, px(rb), at(b))
    }

    private fun polygon(points: List<Point>, color: Color, round: Boolean = true) {
        val path = Path().apply {
            points.forEachIndexed { i, q -> at(q).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
            close()
        }
        scope.drawPath(path, color)
        // Uma borda da mesma cor, com junta redonda: arredonda os cantos.
        if (round) scope.drawPath(path, color, style = Stroke(width = px(EDGE), join = StrokeJoin.Round))
    }

    private fun line(a: Point, b: Point, width: Double, color: Color) =
        scope.drawLine(color, at(a), at(b), strokeWidth = px(width), cap = StrokeCap.Round)

    private fun rect(left: Double, bottom: Double, right: Double, top: Double, color: Color) {
        val tl = at(Point(left, top))
        val br = at(Point(right, bottom))
        scope.drawRoundRect(color, topLeft = tl, size = Size(br.x - tl.x, br.y - tl.y), cornerRadius = CornerRadius(px(0.008)))
    }
}

/** Mistura do lado de trás com o fundo (0 = igual à frente, 1 = o fundo). */
private const val FAR_MIX = 0.45f

/** Medidas do desenho, em fração da altura do corpo. */
private const val FLOOR = 0.008
private const val EDGE = 0.012
private const val LEG = 0.022
private const val FOOT_PAD = 0.015
private const val BACKREST = 0.035
private const val HANDLE = 0.016
private const val LEVER = 0.022

/** A alça da máquina: quanto ela vai para trás e para a frente do centro da mão (a parte da frente aparece). */
private const val HANDLE_BACK = 0.02
private const val HANDLE_FRONT = 0.065

/** Onde o suporte do eixo sai da armação: isso atrás da frente do assento. */
private const val PIVOT_ARM_BACK = 0.04
private const val DUMBBELL_HANDLE = 0.02

/** O cabo da máquina, e a plataforma dos pés (espessura e altura). */
private const val CABLE = 0.008
private const val PLATE = 0.025
private const val PLATE_HEIGHT = 0.32

/** A espessura do aro da alça do kettlebell. */
private const val KETTLEBELL_HANDLE_WIDTH = 0.012

/** Cadeira de frente: a meia-largura do encosto e a meia-largura de cada apoio de pé. */
private const val FRONT_BACKREST = 0.15
private const val FOOTREST = 0.05
