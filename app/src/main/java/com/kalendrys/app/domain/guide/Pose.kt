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

/**
 * Vista do desenho. [SIDE]: o boneco olha para a direita. [FRONT]: o boneco olha para quem vê, com o corpo
 * no plano do desenho (sem encurtamento: segmento que aponta para quem vê é da emenda da 13.7, G1).
 */
enum class View { SIDE, FRONT }

/**
 * Os dois lados do corpo. Na vista de lado, [NEAR] é o que fica à frente do desenho e [FAR] o de trás. Na de
 * frente, [NEAR] aparece à direita de quem vê e [FAR] à esquerda.
 */
enum class Side { NEAR, FAR }

/** Os segmentos do esqueleto, para dizer qual "trabalha" num passo (desenhado na cor primária). */
enum class Segment { HEAD, NECK, TRUNK, UPPER_ARM, FOREARM, THIGH, SHIN, FOOT }

/** Apoios que a pose DECLARA e o teste confere ([PoseCheck]). */
enum class Support {
    /** Os dois pés no chão: tornozelo na altura dele e o pé deitado no chão. */
    FEET_ON_FLOOR,

    /** Costas no banco reto: quadril e ombro no tampo do banco, dentro do comprimento dele. */
    BACK_ON_BENCH,

    /**
     * Sentado na cadeira de máquina: quadril no assento, costas no encosto e o joelho no eixo do aparelho
     * ("joelhos alinhados com o ponto em que o aparelho gira").
     */
    SEATED_ON_MACHINE,

    /**
     * Sentado no banco reto (B3, lote 1): o quadril no tampo do banco, dentro do comprimento dele. Os pés são
     * outro apoio, declarado à parte ([FEET_ON_FLOOR]).
     */
    SEATED_ON_BENCH,

    /**
     * Só o pé do lado [Side.NEAR] no chão (B3, lote 2): tornozelo na altura dele e o pé deitado no chão. Para quem
     * tem o outro pé ou o outro joelho noutro apoio.
     */
    NEAR_FOOT_ON_FLOOR,

    /**
     * O joelho e a mão do lado [Side.FAR] no tampo do banco reto (B3, lote 2, remada unilateral): o joelho e o
     * tornozelo com a perna deitada no tampo, a mão espalmada nele, os três dentro do comprimento.
     */
    FAR_KNEE_AND_HAND_ON_BENCH,

    /**
     * O peito do pé do lado [Side.FAR] no tampo do banco reto, atrás do corpo (B3, lote 2, agachamento búlgaro):
     * o tornozelo [Skeleton.INSTEP] acima do tampo, a ponta do pé não abaixo da tábua, os dois dentro do
     * comprimento.
     */
    FAR_FOOT_ON_BENCH,

    /**
     * A parte de cima das costas na borda do banco reto (B3, lote 2, elevação de quadril): a quina da frente do
     * tampo ([Prop.FlatBench.right], [Prop.FlatBench.top]) encosta nas costas, tangente à forma do tronco, sem
     * entrar, na metade de cima dele.
     */
    UPPER_BACK_ON_BENCH_EDGE,

    /**
     * Sentado no banco inclinado (B3, lote 3): o quadril no assento, dentro do comprimento dele, e as costas no
     * encosto (o ombro [Skeleton.BACK_OFFSET] à frente da linha do encosto).
     */
    SEATED_ON_INCLINE_BENCH,
}

/**
 * Acessórios (lista fechada da ADR-0005 3.2): halter, banco reto, cadeira de máquina e, desde o lote 3 da B3, banco
 * inclinado e kettlebell.
 */
sealed interface Prop {
    /**
     * Halter na mão de [side]: preso ao ponto da mão, desenhado na vista de lado como o disco visto de ponta.
     * [alongLegs]: a ficha diz que ele desce RENTE às pernas; as duas anilhas ficam à frente da linha da perna,
     * encostadas ou com folga pequena, sem cobri-la (contato sem sobreposição, ADR-0005 14.11, [PoseCheck]).
     */
    data class Dumbbell(val side: Side, val alongLegs: Boolean = false) : Prop

    /** Banco reto: o tampo em y = [top], de x = [left] a x = [right]. */
    data class FlatBench(val left: Double, val right: Double, val top: Double) : Prop

    /**
     * Cadeira de máquina, vista de lado (cadeira extensora, flexora): assento com o tampo em y = [seatTop], de
     * x = [seatBack] a x = [seatFront]; encosto do pé dele até [backTop]; o eixo onde o braço do aparelho gira
     * ([pivot], na altura do joelho, sustentado por uma peça que sai da armação do assento, 14.11) e o rolo,
     * tangente à frente da perna de [padSide] perto do tornozelo, ligado ao eixo.
     */
    data class MachineChair(
        val seatBack: Double,
        val seatFront: Double,
        val seatTop: Double,
        val backTop: Point,
        val pivot: Point,
        val padSide: Side = Side.NEAR,
    ) : Prop

    /**
     * Banco inclinado, visto de lado (B3, lote 3: supino inclinado, desenvolvimento sentado): assento com o tampo em
     * y = [seatTop], de x = [seatBack] a x = [seatFront]; encosto do pé dele ([seatBack], [seatTop]) até [backTop],
     * na inclinação que a ficha pede. Como a cadeira de máquina (14.11): a estrutura toda na camada do aparelho, e
     * nenhuma peça nasce de articulação do corpo.
     */
    data class InclineBench(
        val seatBack: Double,
        val seatFront: Double,
        val seatTop: Double,
        val backTop: Point,
    ) : Prop

    /**
     * Kettlebell seguro pela alça com as mãos de [side] (as duas mãos juntas, uma cobrindo a outra de lado): a alça
     * na mão e o corpo dele logo abaixo, na direção do tronco ([PoseGeometry.kettlebellCenter]). Junto ao peito:
     * tangente à frente do tronco, sem entrar nele (contato sem sobreposição, 14.11, [PoseCheck]).
     */
    data class Kettlebell(val side: Side) : Prop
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
    /** Vista desta pose; todos os passos de um exercício têm a mesma ([GuideEntry.view]). */
    val view: View = View.SIDE,
) {
    fun limbs(side: Side): Limbs = if (side == Side.NEAR) near else far
}
