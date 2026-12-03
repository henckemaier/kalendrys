package com.kalendrys.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.kalendrys.app.domain.guide.Point
import com.kalendrys.app.domain.guide.Pose
import com.kalendrys.app.domain.guide.PoseGeometry
import com.kalendrys.app.domain.guide.Prop
import com.kalendrys.app.domain.guide.Segment
import com.kalendrys.app.domain.guide.Side
import com.kalendrys.app.domain.guide.Skeleton

/**
 * A figura do guia ilustrado (v1.13.0, ADR-0005 3.2 e 13.3): o boneco da [pose], desenhado em Canvas com as
 * cores do tema. Corpo na cor do texto; o lado de trás mais apagado; o peso e os segmentos de [highlight] na
 * cor primária; o banco na cor de contorno; o chão numa linha fina. Traço proporcional ao tamanho, pontas
 * arredondadas. Proporção fixa do quadro ([Skeleton.FRAME_WIDTH] por [Skeleton.FRAME_HEIGHT]).
 *
 * DECORATIVA para o leitor de tela: o texto do passo basta sozinho (ADR-0005 4).
 */
@Composable
fun GuideFigure(pose: Pose, highlight: Set<Segment>, modifier: Modifier = Modifier) {
    val body = MaterialTheme.colorScheme.onSurface
    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outline
    val points = PoseGeometry.points(pose)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio((Skeleton.FRAME_WIDTH / Skeleton.FRAME_HEIGHT).toFloat())
            .clearAndSetSemantics {},
    ) {
        val scale = size.width / Skeleton.FRAME_WIDTH.toFloat()
        fun at(p: Point) = Offset((p.x * scale).toFloat(), (size.height - p.y * scale).toFloat())
        val stroke = (STROKE * scale).toFloat().coerceAtLeast(2f)

        // Chão.
        drawLine(outline, Offset(0f, size.height - stroke / 4), Offset(size.width, size.height - stroke / 4), strokeWidth = stroke / 2)
        // Aparelho (atrás do corpo).
        pose.props.filterIsInstance<Prop.FlatBench>().forEach { drawBench(it, scale, outline, stroke) }

        fun colorOf(segment: Segment, base: Color) = if (segment in highlight) primary.copy(alpha = base.alpha) else base
        fun limb(a: Point, b: Point, color: Color, width: Float = stroke) =
            drawLine(color, at(a), at(b), strokeWidth = width, cap = StrokeCap.Round)

        // Lado de trás primeiro, mais apagado; depois o tronco, a cabeça e o lado da frente.
        for (side in listOf(Side.FAR, Side.NEAR)) {
            val base = if (side == Side.FAR) body.copy(alpha = FAR_ALPHA) else body
            val s = points.side(side)
            if (side == Side.NEAR) {
                limb(points.hip, points.shoulder, colorOf(Segment.TRUNK, body), stroke * TRUNK_FACTOR)
                limb(points.shoulder, points.neckTop, colorOf(Segment.NECK, body))
                drawCircle(colorOf(Segment.HEAD, body), radius = (Skeleton.HEAD_RADIUS * scale).toFloat(), center = at(points.headCenter))
            }
            limb(points.hip, s.knee, colorOf(Segment.THIGH, base))
            limb(s.knee, s.ankle, colorOf(Segment.SHIN, base))
            limb(s.ankle, s.toe, colorOf(Segment.FOOT, base))
            limb(points.shoulder, s.elbow, colorOf(Segment.UPPER_ARM, base))
            limb(s.elbow, s.hand, colorOf(Segment.FOREARM, base))
            // Halter na mão deste lado, na cor primária (o peso).
            if (pose.props.any { it is Prop.Dumbbell && it.side == side }) {
                val weight = if (side == Side.FAR) primary.copy(alpha = FAR_ALPHA) else primary
                drawCircle(weight, radius = (Skeleton.DUMBBELL_RADIUS * scale).toFloat(), center = at(s.hand))
            }
        }
    }
}

/** O banco reto: o tampo (um retângulo vazado) e duas pernas até o chão, na cor de contorno. */
private fun DrawScope.drawBench(bench: Prop.FlatBench, scale: Float, color: Color, stroke: Float) {
    val left = (bench.left * scale).toFloat()
    val right = (bench.right * scale).toFloat()
    val top = (size.height - bench.top * scale).toFloat()
    val thickness = (Skeleton.BENCH_THICKNESS * scale).toFloat()
    drawRect(color, topLeft = Offset(left, top), size = Size(right - left, thickness), style = Stroke(width = stroke / 2))
    val legInset = (right - left) * 0.12f
    for (x in listOf(left + legInset, right - legInset)) {
        drawLine(color, Offset(x, top + thickness), Offset(x, size.height), strokeWidth = stroke / 2, cap = StrokeCap.Round)
    }
}

/** Espessura do traço, em fração da altura do corpo. */
private const val STROKE = 0.03

/** O tronco um pouco mais grosso que os membros. */
private const val TRUNK_FACTOR = 1.4f

/** O lado de trás do corpo, mais apagado. */
private const val FAR_ALPHA = 0.45f
