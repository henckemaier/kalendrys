package com.kalendrys.app.domain.guide

/**
 * Medidas do boneco, em fração da altura do corpo, num lugar só (ADR-0005 13.3). De pé, do chão ao alto da
 * cabeça: tornozelo + perna + coxa + tronco + pescoço + cabeça ≈ 0,99.
 */
object Skeleton {
    const val HEAD_RADIUS = 0.06
    const val NECK = 0.04
    const val TRUNK = 0.30
    const val UPPER_ARM = 0.17
    /** Do cotovelo à pegada (inclui a mão). */
    const val FOREARM = 0.19
    const val THIGH = 0.245
    const val SHIN = 0.245
    const val FOOT = 0.10

    /** Altura do tornozelo com o pé no chão. */
    const val ANKLE_HEIGHT = 0.04

    /** Metade da espessura do tronco: o quadril e o ombro de quem está deitado ficam isso acima do tampo. */
    const val BACK_OFFSET = 0.04

    /** Raio do disco do halter, visto de ponta na vista de lado. */
    const val DUMBBELL_RADIUS = 0.035

    /** Altura das pernas do banco desenhadas é a do tampo; espessura do tampo. */
    const val BENCH_THICKNESS = 0.03

    /** O quadro do desenho (proporção fixa 4:3): todo ponto da pose cabe nele. */
    const val FRAME_WIDTH = 1.4
    const val FRAME_HEIGHT = 1.05

    /** O comprimento de cada segmento ([Segment]); a cabeça é um círculo e não entra aqui. */
    fun length(segment: Segment): Double = when (segment) {
        Segment.HEAD -> 2 * HEAD_RADIUS
        Segment.NECK -> NECK
        Segment.TRUNK -> TRUNK
        Segment.UPPER_ARM -> UPPER_ARM
        Segment.FOREARM -> FOREARM
        Segment.THIGH -> THIGH
        Segment.SHIN -> SHIN
        Segment.FOOT -> FOOT
    }
}
