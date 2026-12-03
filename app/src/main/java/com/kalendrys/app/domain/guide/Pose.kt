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

    /**
     * Pendurado pelas mãos (B3, lote 4): as duas mãos na barra de pendurar do espaldar ([PoseGeometry.hangBar]).
     * Os pés ficam no ar.
     */
    HANGING_BY_HANDS,

    /**
     * Costas encostadas no espaldar (B3, lote 4): o quadril e o ombro à meia-largura do tronco da face dele,
     * do lado do corpo.
     */
    BACK_ON_WALL_BARS,

    /**
     * A ponta do pé da frente ([Side.NEAR]) no chão, o calcanhar livre para subir (B3, lote 4, panturrilha): a sola
     * sob a ponta no chão e a do calcanhar não abaixo dele ([PoseGeometry.sole]).
     */
    NEAR_TOES_ON_FLOOR,

    /** A mão de trás ([Side.FAR]) numa barra do espaldar, só para o equilíbrio (B3, lote 4, panturrilha). */
    FAR_HAND_ON_WALL_BARS,

    /**
     * Ajoelhado (B3, lote 4, roda abdominal): os dois joelhos no chão (a forma da perna encostando nele) e as pontas
     * dos pés no chão, com os dedos dobrados.
     */
    KNEES_ON_FLOOR,

    /**
     * Os pés na plataforma da máquina (B3, lote 5, remada baixa): as solas, sob a ponta e sob o calcanhar, na face
     * da plataforma ([Prop.MachineChair.footPlate]).
     */
    FEET_ON_PLATE,

    /**
     * Sentado na cadeira vista de frente (B3, lote 6, abdutora): a bacia ([Skeleton.PELVIS_DROP] abaixo do quadril)
     * no assento, o quadril dentro da largura dele, e o encosto atrás do tronco até acima dos ombros.
     */
    SEATED_ON_FRONT_MACHINE,

    /** Os dois pés nos apoios da cadeira vista de frente (B3, lote 6): o tornozelo [Skeleton.ANKLE_HEIGHT] acima deles. */
    FEET_ON_FOOTRESTS,
}

/**
 * Como o halter aparece de lado (ADR-0005 14.26, O-e). [END_ON]: de ponta, com a palma para a frente ou para cima
 * (o desenho de sempre, o padrão). [SIDE_ON]: com a pegada neutra (palmas uma para a outra), a haste fica no plano
 * do desenho, atravessada em relação ao antebraço, com uma anilha em cada ponta.
 */
enum class DumbbellGrip { END_ON, SIDE_ON }

/** De que lado da perna o rolo da cadeira de máquina encosta: na frente (extensora) ou atrás (flexora, 14.19 O2). */
enum class RollerSide { FRONT, BACK }

/** O que vai na ponta do cabo: a barra (puxada) ou o puxador (remada baixa). */
enum class CableGrip { BAR, HANDLE }

/**
 * Acessórios (lista fechada da ADR-0005 3.2): halter, banco reto, cadeira de máquina e, desde os lotes 3 e 4 da
 * B3, banco inclinado, kettlebell, espaldar (ou barra fixa) e roda abdominal.
 */
sealed interface Prop {
    /**
     * Halter na mão de [side]: preso ao ponto da mão, desenhado na vista de lado como o disco visto de ponta.
     * [alongLegs]: a ficha diz que ele desce RENTE às pernas; as duas anilhas ficam à frente da linha da perna,
     * encostadas ou com folga pequena, sem cobri-la (contato sem sobreposição, ADR-0005 14.11, [PoseCheck]).
     */
    data class Dumbbell(val side: Side, val alongLegs: Boolean = false, val grip: DumbbellGrip = DumbbellGrip.END_ON) : Prop

    /** Banco reto: o tampo em y = [top], de x = [left] a x = [right]. */
    data class FlatBench(val left: Double, val right: Double, val top: Double) : Prop

    /**
     * Cadeira de máquina, vista de lado (cadeira extensora, flexora, puxada, remada baixa): assento com o tampo em
     * y = [seatTop], de x = [seatBack] a x = [seatFront]; encosto do pé dele até [backTop], se houver; o eixo onde o
     * braço do aparelho gira ([pivot], na altura do joelho, sustentado por uma peça que sai da armação do assento,
     * 14.11), se houver, e o rolo tangente à perna de [padSide] perto do tornozelo, do lado [pad] dela (na frente na
     * extensora, atrás na flexora), ligado ao eixo. Desde o lote 5 da B3: [thighPad], o rolo que prende as coxas por
     * cima, perto dos joelhos; [footPlate], a face da plataforma dos pés (x), se houver; [handles], as alças ao
     * lado do assento.
     */
    data class MachineChair(
        val seatBack: Double,
        val seatFront: Double,
        val seatTop: Double,
        val backTop: Point? = null,
        val pivot: Point? = null,
        val padSide: Side = Side.NEAR,
        val pad: RollerSide = RollerSide.FRONT,
        val thighPad: Boolean = false,
        val footPlate: Double? = null,
        val handles: Boolean = true,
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

    /**
     * Espaldar ou barra fixa, visto de lado (B3, lote 4): a coluna com as barras, vistas de ponta, a cada
     * [Skeleton.RUNG_SPACING] de [top] para baixo. [face] é a frente das barras, do lado do corpo: o corpo fica à
     * direita dela se [wallOnLeft] (de costas para o espaldar), senão à esquerda (de frente para ele). Com
     * [hangReach] maior que zero, a barra de pendurar sai do alto da coluna, essa distância para o lado do corpo,
     * presa por um braço que sai da coluna (14.11: nada nasce de articulação do corpo).
     */
    data class WallBars(
        val face: Double,
        val top: Double,
        val wallOnLeft: Boolean = true,
        val hangReach: Double = 0.0,
    ) : Prop

    /**
     * Roda abdominal segura pelas mãos de [side] (B3, lote 4): o eixo dela na mão, e ela no chão (o centro a
     * [Skeleton.WHEEL_RADIUS] do chão).
     */
    data class AbWheel(val side: Side) : Prop

    /**
     * Cabo da máquina (B3, lote 5): da polia em [pulley] até as mãos de [side], esticado e reto, com a barra ou o
     * puxador ([grip]) nas mãos. A polia fica presa à máquina por uma coluna, do chão até a altura dela, em x =
     * [column], DECLARADA pelo exercício fora do corpo (14.28 A1), e por um braço da coluna até a polia; tudo na
     * camada do aparelho. Nem o cabo nem a coluna passam pelo corpo ([PoseCheck]).
     */
    data class Cable(val pulley: Point, val grip: CableGrip, val column: Double, val side: Side = Side.NEAR) : Prop

    /**
     * Cadeira de máquina vista de frente (B3, lote 6, abdutora; 14.11): o assento centrado em x = [center], com o
     * tampo em y = [seatTop] e meia-largura [seatHalfWidth]; o encosto atrás do tronco, do assento até y = [backTop];
     * os apoios dos pés em y = [footTop], que acompanham as pernas; as almofadas tangentes do lado de fora dos
     * joelhos ([PoseGeometry.kneePad]); as alças nas mãos. Tudo na camada do aparelho, atrás do corpo; na frente, só
     * as almofadas. As alavancas saem de um eixo sob o assento, nada nasce de articulação.
     */
    data class FrontMachineChair(
        val center: Double,
        val seatTop: Double,
        val backTop: Double,
        val footTop: Double,
        val seatHalfWidth: Double = 0.17,
    ) : Prop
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
    /**
     * Encurtamento (ADR-0005 14.17), na vista de frente: quanto cada segmento sai do plano do desenho, em graus,
     * positivo para perto de quem vê. Padrão zero: o segmento no plano, como sempre foi. É o ângulo do segmento, não
     * relativo ao anterior; a diferença para o anterior é a flexão, conferida contra os limites de lado. Na vista de
     * lado (14.32), só os braços: a profundidade é a abertura do braço para o lado dele (o da frente para quem vê, o de
     * trás para longe), e os dois lados de um exercício simétrico declaram o mesmo número.
     */
    val upperArmDepth: Double = 0.0,
    val forearmDepth: Double = 0.0,
    val thighDepth: Double = 0.0,
    val shinDepth: Double = 0.0,
) {
    /** Algum segmento deste lado sai do plano do desenho. */
    val hasDepth: Boolean get() = upperArmDepth != 0.0 || forearmDepth != 0.0 || thighDepth != 0.0 || shinDepth != 0.0
}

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
    /**
     * Encurtamento do tronco (14.17), só na vista de frente: quanto o tronco, do quadril ao ombro, sai do plano do
     * desenho, positivo para perto de quem vê (o tronco inclinado à frente de quem olha de frente). Padrão zero.
     */
    val trunkDepth: Double = 0.0,
) {
    fun limbs(side: Side): Limbs = if (side == Side.NEAR) near else far
}
