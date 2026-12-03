package com.kalendrys.app.domain.guide

import kotlin.math.cos
import kotlin.math.sin

/** Os pontos de um lado do corpo, calculados da pose. */
data class SidePoints(val elbow: Point, val hand: Point, val knee: Point, val ankle: Point, val toe: Point)

/** Os pontos do boneco numa pose (cinemática direta, [PoseGeometry.points]). */
data class BodyPoints(
    val hip: Point,
    val shoulder: Point,
    val neckTop: Point,
    val headCenter: Point,
    val near: SidePoints,
    val far: SidePoints,
) {
    fun side(side: Side): SidePoints = if (side == Side.NEAR) near else far
}

/**
 * Geometria do boneco (ADR-0005 13.3): função pura que dá a posição de cada ponto a partir da pose.
 *
 * Cada segmento tem uma direção "a partir de baixo": o ângulo α, em graus, medido da vertical para baixo e
 * crescendo para o lado para onde o boneco olha; a direção é (sen α, −cos α). Os ângulos da pose são
 * relativos ao segmento anterior ([Limbs]) e somam ao longo da cadeia:
 * - tronco: o ombro fica em quadril + TRONCO·(sen t, cos t); o eixo "para baixo" do tronco é α = −t;
 * - braço = eixo do tronco + ombro; antebraço = braço + cotovelo;
 * - coxa = eixo do tronco + quadril; perna = coxa − joelho; pé = perna + 90° + tornozelo.
 */
object PoseGeometry {

    fun points(pose: Pose): BodyPoints {
        val t = pose.trunk
        val shoulder = pose.hip + Point(sin(rad(t)), cos(rad(t))) * Skeleton.TRUNK
        val up = t + pose.neck
        val upDir = Point(sin(rad(up)), cos(rad(up)))
        val neckTop = shoulder + upDir * Skeleton.NECK
        val headCenter = neckTop + upDir * Skeleton.HEAD_RADIUS
        val trunkDown = -t
        fun side(limbs: Limbs): SidePoints {
            val upperArm = trunkDown + limbs.shoulder
            val forearm = upperArm + limbs.elbow
            val elbow = shoulder + down(upperArm) * Skeleton.UPPER_ARM
            val hand = elbow + down(forearm) * Skeleton.FOREARM
            val thigh = trunkDown + limbs.hip
            val shin = thigh - limbs.knee
            val foot = shin + 90.0 + limbs.ankle
            val knee = pose.hip + down(thigh) * Skeleton.THIGH
            val ankle = knee + down(shin) * Skeleton.SHIN
            val toe = ankle + down(foot) * Skeleton.FOOT
            return SidePoints(elbow, hand, knee, ankle, toe)
        }
        return BodyPoints(pose.hip, shoulder, neckTop, headCenter, side(pose.near), side(pose.far))
    }

    /** A direção de um segmento de ângulo [alpha] (graus, a partir da vertical para baixo). */
    fun down(alpha: Double): Point = Point(sin(rad(alpha)), -cos(rad(alpha)))

    private fun rad(degrees: Double) = Math.toRadians(degrees)
}
