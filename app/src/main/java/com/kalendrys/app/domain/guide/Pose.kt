package com.kalendrys.app.domain.guide

/**
 * O boneco do guia ilustrado (v1.13.0, ADR-0005 3.2 e 13.3): esqueleto 2D, pose por ângulos e acessórios.
 * Kotlin puro, sem Android: testável na JVM.
 *
 * Coordenadas do QUADRO: x para a direita, y para cima, o chão em y = 0; medidas em fração da altura do
 * corpo ([Skeleton]). Na vista de lado o boneco olha para a direita (+x).
 */
data class Point(val x: Double, val y: Double) {
    operator fun plus(other: Point) = Point(x + other.x, y + other.y)

    operator fun minus(other: Point) = Point(x - other.x, y - other.y)

    operator fun times(k: Double) = Point(x * k, y * k)

    fun distanceTo(other: Point): Double = kotlin.math.hypot(x - other.x, y - other.y)
}

/** Vista do desenho. Na G0 só [SIDE]; a de frente é da G1 (ADR-0005 13.3). */
enum class View { SIDE }

/** Os dois lados do corpo. Na vista de lado, [NEAR] é o que fica à frente do desenho e [FAR] o de trás. */
enum class Side { NEAR, FAR }

/** Os segmentos do esqueleto, para dizer qual "trabalha" num passo (desenhado na cor primária). */
enum class Segment { HEAD, NECK, TRUNK, UPPER_ARM, FOREARM, THIGH, SHIN, FOOT }

/** Apoios que a pose DECLARA e o teste confere ([PoseCheck]). */
enum class Support {
    /** Os dois pés no chão: tornozelo na altura dele e o pé deitado no chão. */
    FEET_ON_FLOOR,

    /** Costas no banco reto: quadril e ombro no tampo do banco, dentro do comprimento dele. */
    BACK_ON_BENCH,
}

/** Acessórios (lista fechada da ADR-0005 3.2). Na G0 só halter e banco reto (13.3). */
sealed interface Prop {
    /** Halter na mão de [side]: preso ao ponto da mão, desenhado na vista de lado como o disco visto de ponta. */
    data class Dumbbell(val side: Side) : Prop

    /** Banco reto: o tampo em y = [top], de x = [left] a x = [right]. */
    data class FlatBench(val left: Double, val right: Double, val top: Double) : Prop
}

/**
 * Ângulos de um lado do corpo, em graus, cada um RELATIVO AO SEGMENTO ANTERIOR (é o que permite conferir o
 * limite humano, [PoseLimits]):
 * - [shoulder]: o braço em relação ao tronco; 0 = ao longo do tronco, para baixo; + flexão (para a frente e
 *   para cima), − extensão (para trás).
 * - [elbow]: 0 = braço estendido; + dobra o antebraço para a frente.
 * - [hip]: a coxa em relação ao tronco; 0 = em linha com o tronco; + flexão (coxa para a frente), − extensão.
 * - [knee]: 0 = perna estendida; + dobra a perna para trás.
 * - [ankle]: 0 = pé a 90° da perna; + dorsiflexão (ponta do pé para cima), − flexão plantar.
 */
data class Limbs(
    val shoulder: Double,
    val elbow: Double,
    val hip: Double,
    val knee: Double,
    val ankle: Double,
)

/**
 * Uma pose: a posição do quadril, a inclinação do tronco ([trunk], graus a partir da vertical; + para a
 * frente, −90 deitado de costas com a cabeça à esquerda), a do pescoço em relação ao tronco ([neck], +
 * para a frente) e os ângulos de cada lado. Mais os apoios declarados e os acessórios.
 */
data class Pose(
    val hip: Point,
    val trunk: Double,
    val neck: Double = 0.0,
    val near: Limbs,
    val far: Limbs = near,
    val supports: Set<Support> = emptySet(),
    val props: List<Prop> = emptyList(),
) {
    fun limbs(side: Side): Limbs = if (side == Side.NEAR) near else far
}
