package com.kalendrys.app.domain.guide

/**
 * O recorte do mundo que o desenho mostra (ADR-0005 14.1, enquadramento): x de [left] a [right], y de [bottom]
 * a [top], com o chão (y = 0) dentro.
 */
data class GuideViewport(val left: Double, val bottom: Double, val right: Double, val top: Double) {
    val width get() = right - left
    val height get() = top - bottom
    val aspect get() = width / height

    companion object {
        /** Margem em volta de tudo, e abaixo do chão (para a linha dele e as sapatas do aparelho). */
        const val MARGIN = 0.04
        const val FLOOR_MARGIN = 0.03

        /**
         * A altura do quadro de quem está em pé (o corpo do chão ao alto da cabeça, 1,00, mais as margens): a
         * referência da altura da figura no cartão (ADR-0005 14.28), que cresce com quadros mais altos.
         */
        const val STANDING_HEIGHT = 1.0 + MARGIN + FLOOR_MARGIN

        /** Proporção (largura / altura) entre quadrada e duas vezes mais larga que alta. */
        const val MIN_ASPECT = 1.0
        const val MAX_ASPECT = 2.0

        /**
         * O quadro de um exercício: a caixa que contém TODOS os passos (o mesmo quadro em todos, para o boneco
         * não pular), com as larguras das formas, os halteres e o aparelho até o chão; mais a margem. Se ficar
         * estreita demais, alarga para os dois lados; se ficar larga demais, cresce para cima.
         */
        fun of(entry: GuideEntry): GuideViewport = of(entry.steps.map { it.pose })

        fun of(poses: List<Pose>): GuideViewport {
            var minX = Double.MAX_VALUE
            var maxX = -Double.MAX_VALUE
            var maxY = 0.0
            fun include(p: Point, r: Double) {
                minX = minOf(minX, p.x - r)
                maxX = maxOf(maxX, p.x + r)
                maxY = maxOf(maxY, p.y + r)
            }
            for (pose in poses) {
                val p = PoseGeometry.points(pose)
                val half = Skeleton.maxHalfWidth(pose.view)
                include(p.hip, half)
                include(p.shoulder, half)
                include(p.headCenter, Skeleton.HEAD_HALF_HEIGHT)
                for (side in Side.entries) {
                    val s = p.side(side)
                    listOf(s.shoulder, s.hip, s.elbow, s.knee, s.ankle, s.toe, s.heel).forEach { include(it, half) }
                    include(s.hand, Skeleton.HAND_RADIUS)
                }
                for (prop in pose.props) when (prop) {
                    is Prop.Dumbbell -> if (prop.grip == DumbbellGrip.END_ON) {
                        include(p.side(prop.side).hand, Skeleton.DUMBBELL_EXTENT)
                    } else {
                        // De lado (14.26): as duas anilhas, com o raio delas.
                        PoseGeometry.dumbbellPlates(p, prop).toList().forEach { include(it, Skeleton.DUMBBELL_RADIUS) }
                    }
                    is Prop.FlatBench -> {
                        include(Point(prop.left, prop.top), 0.0)
                        include(Point(prop.right, prop.top), 0.0)
                    }
                    is Prop.MachineChair -> {
                        include(Point(prop.seatBack, prop.seatTop), 0.0)
                        include(Point(prop.seatFront, prop.seatTop), 0.0)
                        prop.backTop?.let { include(it, MACHINE_HALF_WIDTH) }
                        prop.pivot?.let {
                            include(it, MACHINE_HALF_WIDTH)
                            include(PoseGeometry.machinePad(p, prop), PoseGeometry.PAD_RADIUS)
                        }
                        if (prop.thighPad) include(PoseGeometry.thighPad(p, prop), Skeleton.THIGH_PAD_RADIUS)
                        prop.footPlate?.let { include(Point(it, 0.0), MACHINE_HALF_WIDTH) }
                    }
                    is Prop.InclineBench -> {
                        include(Point(prop.seatBack, prop.seatTop), 0.0)
                        include(Point(prop.seatFront, prop.seatTop), 0.0)
                        include(prop.backTop, MACHINE_HALF_WIDTH)
                    }
                    is Prop.Kettlebell -> include(PoseGeometry.kettlebellCenter(p, prop.side), Skeleton.KETTLEBELL_RADIUS)
                    is Prop.WallBars -> {
                        val x = PoseGeometry.rungX(prop)
                        include(Point(x, 0.0), MACHINE_HALF_WIDTH)
                        include(Point(x, prop.top), Skeleton.RUNG_RADIUS)
                        include(PoseGeometry.hangBar(prop), Skeleton.RUNG_RADIUS)
                    }
                    is Prop.AbWheel -> include(p.side(prop.side).hand, Skeleton.WHEEL_RADIUS)
                    is Prop.FrontMachineChair -> {
                        include(Point(prop.center - prop.seatHalfWidth, prop.seatTop), 0.0)
                        include(Point(prop.center + prop.seatHalfWidth, prop.seatTop), 0.0)
                        include(Point(prop.center, prop.backTop), 0.0)
                        for (side in Side.entries) include(PoseGeometry.kneePad(p, side), Skeleton.KNEE_PAD_RADIUS)
                    }
                    is Prop.Cable -> {
                        include(prop.pulley, PoseCheck.PULLEY_RADIUS)
                        include(Point(PoseGeometry.cableColumn(prop), 0.0), MACHINE_HALF_WIDTH)
                    }
                }
            }
            var left = minX - MARGIN
            var right = maxX + MARGIN
            val bottom = -FLOOR_MARGIN
            var top = maxY + MARGIN
            val aspect = (right - left) / (top - bottom)
            if (aspect < MIN_ASPECT) {
                val extra = (top - bottom) * MIN_ASPECT - (right - left)
                left -= extra / 2
                right += extra / 2
            } else if (aspect > MAX_ASPECT) {
                top = bottom + (right - left) / MAX_ASPECT
            }
            return GuideViewport(left, bottom, right, top)
        }

        /** Meia-largura das peças do aparelho (encosto, eixo) no desenho. */
        const val MACHINE_HALF_WIDTH = 0.02
    }
}
