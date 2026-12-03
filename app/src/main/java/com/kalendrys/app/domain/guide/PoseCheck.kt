package com.kalendrys.app.domain.guide

/** Faixa aceita de um ângulo, em graus. */
data class Range(val min: Double, val max: Double) {
    operator fun contains(value: Double) = value in min..max
}

/**
 * Limites humanos de cada articulação, num lugar só (ADR-0005 13.3), na convenção de [Limbs] e [Pose].
 * Faixas largas de propósito: pegam a pose que um corpo não faz, não a pose errada para o exercício (essa é
 * a ficha, 3.3).
 */
object PoseLimits {
    val TRUNK = Range(-100.0, 100.0)
    val NECK = Range(-30.0, 45.0)
    val SHOULDER = Range(-60.0, 180.0)
    val ELBOW = Range(0.0, 150.0)
    val HIP = Range(-30.0, 130.0)
    val KNEE = Range(0.0, 150.0)
    val ANKLE = Range(-50.0, 30.0)
}

/**
 * Confere se uma pose é possível (ADR-0005 13.5). Devolve a lista de problemas, vazia se a pose passa:
 * - cada articulação dentro da faixa ([PoseLimits]);
 * - nenhum ponto abaixo do chão nem fora do quadro (cabeça e halter com o raio);
 * - pé declarado no chão está no chão; costas declaradas no banco estão no tampo dele;
 * - exercício dos dois lados ([bilateral]) tem os dois lados iguais.
 */
object PoseCheck {

    /** Folga, em fração da altura do corpo, para "no chão" e "no banco". */
    const val TOLERANCE = 0.02

    fun problems(pose: Pose, bilateral: Boolean = false): List<String> = buildList {
        if (pose.trunk !in PoseLimits.TRUNK) add("tronco ${pose.trunk} fora de ${PoseLimits.TRUNK}")
        if (pose.neck !in PoseLimits.NECK) add("pescoço ${pose.neck} fora de ${PoseLimits.NECK}")
        for (side in Side.entries) {
            val l = pose.limbs(side)
            if (l.shoulder !in PoseLimits.SHOULDER) add("$side ombro ${l.shoulder} fora de ${PoseLimits.SHOULDER}")
            if (l.elbow !in PoseLimits.ELBOW) add("$side cotovelo ${l.elbow} fora de ${PoseLimits.ELBOW}")
            if (l.hip !in PoseLimits.HIP) add("$side quadril ${l.hip} fora de ${PoseLimits.HIP}")
            if (l.knee !in PoseLimits.KNEE) add("$side joelho ${l.knee} fora de ${PoseLimits.KNEE}")
            if (l.ankle !in PoseLimits.ANKLE) add("$side tornozelo ${l.ankle} fora de ${PoseLimits.ANKLE}")
        }
        if (bilateral && pose.near != pose.far) add("exercício dos dois lados com lados diferentes")

        val p = PoseGeometry.points(pose)
        val named = buildList {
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
            }
        }
        for ((name, point) in named) {
            if (point.y < -1e-9) add("$name abaixo do chão (y=${point.y})")
            if (!inFrame(point, 0.0)) add("$name fora do quadro ($point)")
        }
        if (!inFrame(p.headCenter, Skeleton.HEAD_RADIUS)) add("cabeça fora do quadro")
        if (p.headCenter.y - Skeleton.HEAD_RADIUS < -1e-9) add("cabeça abaixo do chão")

        for (prop in pose.props) when (prop) {
            is Prop.Dumbbell -> {
                val c = p.side(prop.side).hand
                if (!inFrame(c, Skeleton.DUMBBELL_RADIUS)) add("halter ${prop.side} fora do quadro")
                if (c.y - Skeleton.DUMBBELL_RADIUS < -1e-9) add("halter ${prop.side} abaixo do chão")
            }
            is Prop.FlatBench -> {
                if (prop.left < 0 || prop.right > Skeleton.FRAME_WIDTH || prop.left >= prop.right) add("banco fora do quadro")
                if (prop.top <= 0 || prop.top > Skeleton.FRAME_HEIGHT) add("tampo do banco fora do quadro")
            }
        }

        if (Support.FEET_ON_FLOOR in pose.supports) {
            for (side in Side.entries) {
                val s = p.side(side)
                if (kotlin.math.abs(s.ankle.y - Skeleton.ANKLE_HEIGHT) > TOLERANCE) add("$side tornozelo fora do chão (y=${s.ankle.y})")
                if (kotlin.math.abs(s.toe.y - Skeleton.ANKLE_HEIGHT) > TOLERANCE) add("$side pé fora do chão (ponta y=${s.toe.y})")
            }
        }
        if (Support.BACK_ON_BENCH in pose.supports) {
            val bench = pose.props.filterIsInstance<Prop.FlatBench>().firstOrNull()
            if (bench == null) {
                add("costas no banco sem banco")
            } else {
                val surface = bench.top + Skeleton.BACK_OFFSET
                for ((name, point) in listOf("quadril" to p.hip, "ombro" to p.shoulder)) {
                    if (kotlin.math.abs(point.y - surface) > TOLERANCE) add("$name fora do tampo do banco (y=${point.y})")
                    if (point.x < bench.left || point.x > bench.right) add("$name fora do comprimento do banco (x=${point.x})")
                }
            }
        }
    }

    private fun inFrame(point: Point, radius: Double): Boolean =
        point.x - radius >= -1e-9 && point.x + radius <= Skeleton.FRAME_WIDTH + 1e-9 &&
            point.y + radius <= Skeleton.FRAME_HEIGHT + 1e-9
}
