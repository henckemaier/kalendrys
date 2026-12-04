package com.kalendrys.app.domain.guide

/** Largura de uma forma afilada: na ponta de cima/de dentro ([start]) e na de baixo/de fora ([end]). */
data class Widths(val start: Double, val end: Double)

/**
 * Medidas do boneco, em fração da altura do corpo, num lugar só (ADR-0005 13.3 e 14.1). De pé, do chão ao
 * alto da cabeça: tornozelo 0,04 + perna 0,245 + coxa 0,245 + tronco 0,30 + pescoço 0,04 + cabeça 0,13 = 1,00,
 * a cabeça cabendo 7,7 vezes na altura (a figura humana de sete cabeças e meia a oito, 14.1).
 */
object Skeleton {
    /** Cabeça em oval: metade da altura e metade da largura. */
    const val HEAD_HALF_HEIGHT = 0.065
    const val HEAD_HALF_WIDTH = 0.053
    const val NECK = 0.04
    const val TRUNK = 0.30
    const val UPPER_ARM = 0.17

    /** Do cotovelo ao centro da mão (a pegada): a mão é desenhada em volta da ponta. */
    const val FOREARM = 0.19
    const val THIGH = 0.245
    const val SHIN = 0.245

    /** Do tornozelo à ponta do pé. */
    const val FOOT = 0.10

    /** Do tornozelo para trás, até o calcanhar (o pé apoia do calcanhar à ponta). */
    const val HEEL = 0.03

    /** Altura do tornozelo com o pé no chão. */
    const val ANKLE_HEIGHT = 0.04

    /**
     * Metade da espessura das costas: o quadril e o ombro de quem está deitado ou sentado ficam isso acima do
     * apoio (do tampo do banco, do assento, do encosto), a forma do tronco encostando nele.
     */
    const val BACK_OFFSET = 0.06

    /** Na vista de frente, quanto a bacia desce abaixo das articulações do quadril (é o que apoia no assento). */
    const val PELVIS_DROP = 0.05

    /** Almofada da cadeira vista de frente (abdutora): o raio. */
    const val KNEE_PAD_RADIUS = 0.035

    /** Na vista de frente: metade da distância entre os ombros e entre as articulações do quadril. */
    const val SHOULDER_HALF_WIDTH = 0.105
    const val HIP_HALF_WIDTH = 0.055

    /** Na vista de frente, o pé visto da frente: um toco para fora, do tornozelo. */
    const val FOOT_FRONT = 0.05

    /** Raio da mão. */
    const val HAND_RADIUS = 0.027

    /**
     * Halter, visto quase de ponta: duas anilhas de raio [DUMBBELL_RADIUS], afastadas da mão [DUMBBELL_DEPTH]
     * para cada lado na diagonal (a de trás e a da frente), e a pegada entre elas, com a mão por cima.
     * [DUMBBELL_EXTENT] é até onde ele chega a partir da mão.
     */
    const val DUMBBELL_RADIUS = 0.03
    const val DUMBBELL_DEPTH = 0.03
    const val DUMBBELL_EXTENT = DUMBBELL_RADIUS + DUMBBELL_DEPTH

    /**
     * Halter de lado ([DumbbellGrip.SIDE_ON], 14.26): do centro da mão ao centro de cada anilha, ao longo da haste.
     * Cada anilha, vista de canto, vai [DUMBBELL_RADIUS] para cada lado da haste e tem [DUMBBELL_PLATE] de espessura.
     */
    const val DUMBBELL_SIDE_HALF = 0.06
    const val DUMBBELL_PLATE = 0.022

    /** A diagonal do halter visto quase de ponta: a anilha da frente para a direita e para baixo (unitária). */
    val DUMBBELL_DIAGONAL = Point(0.8, -0.6)

    /**
     * Com o peito do pé deitado num apoio (o pé de trás do agachamento búlgaro), quanto o tornozelo fica acima
     * dele: a forma do pé, perto do tornozelo, encosta no apoio.
     */
    const val INSTEP = 0.02

    /** Espaldar: o raio de cada barra, vista de ponta, e a distância entre elas. */
    const val RUNG_RADIUS = 0.015
    const val RUNG_SPACING = 0.09

    /** Rolo das coxas da cadeira de máquina: o raio, e a que fração da coxa (a partir do quadril) ele encosta. */
    const val THIGH_PAD_RADIUS = 0.035
    const val THIGH_PAD_AT = 0.8

    /** Roda abdominal: o raio dela. */
    const val WHEEL_RADIUS = 0.05

    /** Kettlebell: o raio do corpo dele e a altura da alça acima dele, até o centro da mão. */
    const val KETTLEBELL_RADIUS = 0.045
    const val KETTLEBELL_HANDLE = 0.03

    /** Espessura do tampo do banco e do assento da máquina. */
    const val BENCH_THICKNESS = 0.03

    /** O quadro do mundo: todo ponto da pose cabe nele. O desenho recorta por exercício ([GuideViewport]). */
    const val FRAME_WIDTH = 1.4
    /** Cabe quem está pendurado no espaldar (B3, lote 4): as mãos na barra, os pés no ar. */
    const val FRAME_HEIGHT = 1.30

    /** O comprimento de cada segmento ([Segment]); a cabeça entra pela altura. */
    fun length(segment: Segment): Double = when (segment) {
        Segment.HEAD -> 2 * HEAD_HALF_HEIGHT
        Segment.NECK -> NECK
        Segment.TRUNK -> TRUNK
        Segment.UPPER_ARM -> UPPER_ARM
        Segment.FOREARM -> FOREARM
        Segment.THIGH -> THIGH
        Segment.SHIN -> SHIN
        Segment.FOOT -> FOOT
    }

    /**
     * Larguras de cada segmento por vista (14.1: uma tabela por vista; o tronco de frente é mais largo que de
     * lado). [Widths.start] é a ponta perto do tronco (ombro, quadril, joelho, cotovelo) e [Widths.end] a de
     * fora; no tronco, start = cintura (quadril) e end = ombros; no pé, start = calcanhar e end = ponta.
     */
    fun widths(view: View, segment: Segment): Widths = when (view) {
        View.SIDE -> when (segment) {
            Segment.HEAD -> Widths(2 * HEAD_HALF_WIDTH, 2 * HEAD_HALF_WIDTH)
            Segment.NECK -> Widths(0.05, 0.045)
            Segment.TRUNK -> Widths(0.11, 0.135)
            Segment.UPPER_ARM -> Widths(0.055, 0.045)
            Segment.FOREARM -> Widths(0.045, 0.034)
            Segment.THIGH -> Widths(0.09, 0.06)
            Segment.SHIN -> Widths(0.062, 0.04)
            Segment.FOOT -> Widths(0.05, 0.028)
        }
        View.FRONT -> when (segment) {
            Segment.HEAD -> Widths(2 * HEAD_HALF_WIDTH, 2 * HEAD_HALF_WIDTH)
            Segment.NECK -> Widths(0.055, 0.05)
            Segment.TRUNK -> Widths(0.19, 0.26)
            Segment.UPPER_ARM -> Widths(0.055, 0.045)
            Segment.FOREARM -> Widths(0.045, 0.034)
            Segment.THIGH -> Widths(0.09, 0.06)
            Segment.SHIN -> Widths(0.062, 0.04)
            Segment.FOOT -> Widths(0.04, 0.03)
        }
    }

    /** A meia-largura de [segment] a uma fração [fraction] do comprimento, de [Widths.start] (0) a [Widths.end] (1). */
    fun halfWidth(view: View, segment: Segment, fraction: Double): Double {
        val w = widths(view, segment)
        return (w.start + (w.end - w.start) * fraction) / 2
    }

    /** A maior meia-largura de uma forma na vista, para o enquadramento ([GuideViewport]). */
    fun maxHalfWidth(view: View): Double = Segment.entries.maxOf { maxOf(widths(view, it).start, widths(view, it).end) } / 2

    /**
     * Fração da massa do corpo em cada segmento (de um lado; a cabeça inclui o pescoço), num lugar só, para o
     * centro de massa (14.1, equilíbrio). Valores de referência usuais de antropometria, arredondados; somam 1.
     */
    fun mass(segment: Segment): Double = when (segment) {
        Segment.HEAD -> 0.081
        Segment.NECK -> 0.0
        Segment.TRUNK -> 0.497
        Segment.UPPER_ARM -> 0.028
        Segment.FOREARM -> 0.022
        Segment.THIGH -> 0.100
        Segment.SHIN -> 0.0465
        Segment.FOOT -> 0.0145
    }
}
