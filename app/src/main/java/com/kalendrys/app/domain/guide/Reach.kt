package com.kalendrys.app.domain.guide

import kotlin.math.acos
import kotlin.math.atan2

/**
 * Alcance de dois segmentos (B3, lotes 2 e 3): quando a ficha prende uma ponta (o pé no chão ou no banco, a mão
 * num ponto do corpo) e move a outra (o quadril, o ombro), os ângulos das juntas do meio saem daqui, e não de
 * números soltos. Vista de lado; os ângulos são os de [PoseGeometry.down] (a partir da vertical para baixo).
 */
internal object Reach {

    /** O ângulo de [PoseGeometry.down] que aponta de [from] para [to]. */
    fun alpha(from: Point, to: Point): Double = Math.toDegrees(atan2(to.x - from.x, -(to.y - from.y)))

    /**
     * Os ângulos do primeiro e do segundo segmento (comprimentos [first] e [second]) que levam de [start] a
     * [target]. [bendForward]: a junta do meio fica para o lado para onde o boneco olha (o joelho de quem está em
     * pé); senão, para trás (o cotovelo de um braço que desce à frente do corpo). Falha se o alvo está longe
     * demais: a pose da ficha não cabe no corpo.
     */
    fun twoLink(start: Point, target: Point, first: Double, second: Double, bendForward: Boolean = true): Pair<Double, Double> {
        val d = start.distanceTo(target)
        require(d <= first + second + 1e-9 && d >= kotlin.math.abs(first - second) - 1e-9) { "alvo fora do alcance: $d" }
        val toTarget = alpha(start, target)
        // No alcance máximo, os dois segmentos em linha: a junta do meio reta, sem resto de arredondamento.
        if (d >= first + second - 1e-9) return toTarget to toTarget
        val cosine = ((first * first + d * d - second * second) / (2 * first * d)).coerceIn(-1.0, 1.0)
        val inner = Math.toDegrees(acos(cosine))
        val a1 = if (bendForward) toTarget + inner else toTarget - inner
        val middle = start + PoseGeometry.down(a1) * first
        // O segundo ângulo o mais perto do primeiro (a diferença entre eles é a junta do meio, entre −180° e 180°).
        var a2 = alpha(middle, target)
        while (a2 - a1 > 180.0) a2 -= 360.0
        while (a2 - a1 <= -180.0) a2 += 360.0
        return a1 to a2
    }
}
