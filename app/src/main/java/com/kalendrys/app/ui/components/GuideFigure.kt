package com.kalendrys.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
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
import com.kalendrys.app.domain.guide.GuideViewport
import com.kalendrys.app.domain.guide.Point
import com.kalendrys.app.domain.guide.Pose
import com.kalendrys.app.domain.guide.PoseGeometry
import com.kalendrys.app.domain.guide.Prop
import com.kalendrys.app.domain.guide.Segment
import com.kalendrys.app.domain.guide.Side
import com.kalendrys.app.domain.guide.Skeleton
import com.kalendrys.app.domain.guide.View
import kotlin.math.atan2
import kotlin.math.sqrt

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
 *   braço da frente passar NA FRENTE do banco). Na de frente: pernas, tronco e cabeça, braços.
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
    val points = PoseGeometry.points(pose)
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
                machineLever()
                arm(Side.NEAR)
            }
            View.FRONT -> {
                legs(Side.FAR)
                legs(Side.NEAR)
                trunkAndHead()
                arm(Side.FAR)
                arm(Side.NEAR)
            }
        }
    }

    // ---- Corpo ----

    private fun legs(side: Side) {
        val s = p.side(side)
        foot(side)
        taper(Segment.SHIN, s.knee, s.ankle, bodyColor(Segment.SHIN, side))
        taper(Segment.THIGH, s.hip, s.knee, bodyColor(Segment.THIGH, side))
    }

    private fun arm(side: Side) {
        val s = p.side(side)
        taper(Segment.UPPER_ARM, s.shoulder, s.elbow, bodyColor(Segment.UPPER_ARM, side))
        taper(Segment.FOREARM, s.elbow, s.hand, bodyColor(Segment.FOREARM, side))
        if (pose.props.any { it is Prop.Dumbbell && it.side == side }) dumbbell(s.hand, side)
        // A mão por cima da pegada.
        scope.drawCircle(bodyColor(Segment.FOREARM, side), radius = px(Skeleton.HAND_RADIUS), center = at(s.hand))
    }

    private fun trunkAndHead() {
        val trunk = bodyColor(Segment.TRUNK, null)
        if (pose.view == View.FRONT) frontTrunk(trunk) else taper(Segment.TRUNK, p.hip, p.shoulder, trunk)
        taper(Segment.NECK, p.shoulder, p.neckTop, bodyColor(Segment.NECK, null))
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
        val pelvis = p.hip - Point(0.0, PELVIS_DROP)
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

    /** Halter visto quase de ponta: anilha de trás, pegada e anilha da frente, na diagonal; a mão vem por cima. */
    private fun dumbbell(hand: Point, side: Side) {
        val color = if (behind(side)) colors.far(colors.primary) else colors.primary
        val backColor = lerp(color, colors.background, 0.3f)
        val d = DUMBBELL_DIAGONAL * Skeleton.DUMBBELL_DEPTH
        val back = hand - d
        val front = hand + d
        scope.drawLine(backColor, at(back), at(front), strokeWidth = px(DUMBBELL_HANDLE), cap = StrokeCap.Round)
        scope.drawCircle(backColor, px(Skeleton.DUMBBELL_RADIUS), at(back))
        scope.drawCircle(color, px(Skeleton.DUMBBELL_RADIUS), at(front))
        scope.drawCircle(lerp(color, colors.background, 0.45f), px(Skeleton.DUMBBELL_RADIUS * 0.35), at(front))
    }

    private fun equipment() {
        for (prop in pose.props) when (prop) {
            is Prop.FlatBench -> bench(prop)
            is Prop.MachineChair -> chair(prop)
            is Prop.Dumbbell -> Unit
        }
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

    /** A cadeira de máquina: base no chão, coluna, assento, encosto e a torre (o braço e o rolo vêm depois). */
    private fun chair(chair: Prop.MachineChair) {
        val c = colors.equipment
        val mid = (chair.seatBack + chair.seatFront) / 2
        line(Point(chair.seatBack - 0.04, FOOT_PAD / 2), Point(chair.pivot.x + 0.06, FOOT_PAD / 2), FOOT_PAD, c)
        line(Point(mid, chair.seatTop), Point(mid, 0.0), LEG * 1.4, c)
        line(chair.pivot, Point(chair.pivot.x + 0.02, 0.0), LEG, c)
        rect(chair.seatBack, chair.seatTop - Skeleton.BENCH_THICKNESS, chair.seatFront, chair.seatTop, c)
        // O encosto: a face da frente é a linha das costas; a espessura fica para trás dela.
        val bottom = Point(chair.seatBack, chair.seatTop)
        val dir = (chair.backTop - bottom) * (1.0 / chair.backTop.distanceTo(bottom))
        val behind = Point(-dir.y, dir.x) * (BACKREST / 2)
        line(bottom + behind, chair.backTop + behind, BACKREST, c)
        // A alça ao lado do assento, sob a mão.
        val hand = p.side(chair.padSide).hand
        line(hand - Point(0.03, 0.0), hand + Point(0.03, 0.0), HANDLE, c)
    }

    /** O braço da máquina, do eixo ao rolo na frente da perna: por cima da perna da frente. */
    private fun machineLever() {
        val chair = pose.props.filterIsInstance<Prop.MachineChair>().firstOrNull() ?: return
        val c = colors.equipment
        val pad = PoseGeometry.machinePad(p, chair)
        line(chair.pivot, pad, LEVER, c)
        scope.drawCircle(c, px(PoseGeometry.PAD_RADIUS), at(pad))
        scope.drawCircle(c, px(LEVER), at(chair.pivot))
        scope.drawCircle(colors.background, px(LEVER * 0.35), at(chair.pivot))
    }

    // ---- Primitivas ----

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
private const val DUMBBELL_HANDLE = 0.02

/** Quanto a bacia desce abaixo das articulações do quadril, na vista de frente. */
private const val PELVIS_DROP = 0.05

/** A diagonal do halter visto quase de ponta: a anilha da frente para a direita e para baixo. */
private val DUMBBELL_DIAGONAL = Point(0.8, -0.6).let { it * (1.0 / sqrt(it.x * it.x + it.y * it.y)) }
