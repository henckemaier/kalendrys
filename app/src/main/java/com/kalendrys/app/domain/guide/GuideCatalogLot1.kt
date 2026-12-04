package com.kalendrys.app.domain.guide

/**
 * Lote 1 da B3 (ADR-0005 14.17): rosca direta, rosca martelo, rosca alternada, supino com halteres pegada
 * neutra, tríceps testa com halteres e tríceps francês com halter. Arquivo próprio (14.18): o [GuideCatalog]
 * só soma as listas. O motor ganha só o apoio [Support.SEATED_ON_BENCH]; o desenho não muda.
 *
 * Critério 4 da 14.17: a função que monta as poses de cada exercício recebe SÓ as articulações que a ficha diz
 * que se movem; o resto é fixo dentro dela, igual em todos os passos. O destaque é o membro que trabalha: o
 * braço (bíceps e tríceps ficam nele) nas roscas e nos tríceps; braço e antebraço no supino, como no supino reto.
 * O boneco não tem articulação de punho: a mão fica sempre na linha do antebraço, então "punhos retos" é
 * visível por construção.
 */
internal object GuideCatalogLot1 {

    // ---- Bases (antes de [entries]: o objeto inicializa na ordem do arquivo) ----

    /** Em pé, de lado, olhando para a direita: tronco reto e pernas retas, pés no chão. */
    private val STANDING_HIP = Point(0.60, Skeleton.ANKLE_HEIGHT + Skeleton.SHIN + Skeleton.THIGH)

    /** O mesmo banco e o mesmo corpo deitado do supino reto: cabeça à esquerda, quadril e ombro no tampo. */
    private val LYING_BENCH = Prop.FlatBench(left = 0.30, right = 0.92, top = 0.25)

    /** O banco do tríceps francês: vai para trás do quadril, e os joelhos ficam além da ponta dele. */
    private val SEATED_BENCH = Prop.FlatBench(left = 0.20, right = 0.68, top = 0.25)

    private val ARMS = setOf(Segment.UPPER_ARM)

    /** Em cima, na rosca: cotovelo dobrado o bastante para o halter ficar perto do ombro. */
    private const val CURL_TOP = 140.0

    /** Rosca alternada: o braço de trás, parado, levemente à frente (14.26, O-f). */
    private const val ALTERNATE_FAR_SHOULDER = 10.0

    /** O braço parado do tríceps testa: para cima, um pouco para o lado da cabeça. */
    private const val TESTA_SHOULDER = 95.0

    /** O braço parado do tríceps francês: para cima, perto da cabeça. */
    private const val FRANCES_SHOULDER = 170.0

    val entries: List<GuideEntry> = listOf(
        curl(key = "rosca_direta", name = "Rosca direta", grip = DumbbellGrip.END_ON),
        curl(key = "rosca_martelo", name = "Rosca martelo", grip = DumbbellGrip.SIDE_ON),
        alternatingCurl(),
        neutralGripBenchPress(),
        lyingTricepsExtension(),
        overheadTricepsExtension(),
    )

    /**
     * Deitado como no supino reto; só ombro e cotovelo variam. Os dois exercícios deitados deste lote seguram os
     * halteres com as palmas uma para a outra: de lado, a haste atravessada ([DumbbellGrip.SIDE_ON], 14.26).
     */
    private fun lying(shoulder: Double, elbow: Double) = Pose(
        hip = Point(0.78, LYING_BENCH.top + Skeleton.BACK_OFFSET),
        trunk = -90.0,
        near = Limbs(shoulder = shoulder, elbow = elbow, hip = -5.0, knee = 85.0, ankle = 0.0),
        supports = setOf(Support.FEET_ON_FLOOR, Support.BACK_ON_BENCH),
        props = listOf(
            LYING_BENCH,
            Prop.Dumbbell(Side.FAR, grip = DumbbellGrip.SIDE_ON),
            Prop.Dumbbell(Side.NEAR, grip = DumbbellGrip.SIDE_ON),
        ),
    )

    // ---- Roscas ----

    /**
     * Rosca direta (ficha rosca_direta) e rosca martelo (ficha rosca_martelo): o mesmo movimento visto de lado; a
     * pegada (palmas para a frente ou viradas para o corpo) não aparece de lado e está no texto.
     * Em pé, olhando para a direita, halteres nas mãos. Só os cotovelos se movem ([elbow]); o ombro fica a 0°
     * (o braço ao longo do tronco, o cotovelo junto a ele) em todos os passos.
     * 1. braços estendidos, halteres ao lado do corpo (de lado, o halter da frente aparece sobre a coxa: está ao
     * lado dela, mais perto de quem vê, e não rente à frente dela); 2. cotovelos dobrados (140°), halteres perto
     * dos ombros, os cotovelos no mesmo lugar; 3. braços estendidos de novo.
     *
     * Pontos de postura:
     * 1. "Cotovelos junto ao corpo": visível; o ombro é fixo em 0° por construção.
     * 2. "Tronco reto, sem balançar": visível; o tronco é fixo e vertical em todos os passos.
     * 3. "Punhos retos" (na martelo, "punhos retos, palmas viradas para o corpo"): o punho é reto por construção
     * (sem articulação de punho); as palmas estão no texto (passo 1; na martelo também o passo 2, "sem girar os
     * punhos") e, desde a 14.26 (O-e), no desenho: a rosca direta (palmas para a frente) tem o halter de ponta; a
     * martelo (palmas para o corpo), de lado, atravessado em relação ao antebraço, em todos os passos ([grip]).
     */
    private fun curl(key: String, name: String, grip: DumbbellGrip): GuideEntry {
        fun standing(elbow: Double) = Pose(
            hip = STANDING_HIP,
            trunk = 0.0,
            near = Limbs(shoulder = 0.0, elbow = elbow, hip = 0.0, knee = 0.0, ankle = 0.0),
            supports = setOf(Support.FEET_ON_FLOOR),
            props = listOf(Prop.Dumbbell(Side.FAR, grip = grip), Prop.Dumbbell(Side.NEAR, grip = grip)),
        )
        val down = standing(elbow = 0.0)
        val up = standing(elbow = CURL_TOP)
        return GuideEntry(
            key = key,
            name = name,
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(down, ARMS), GuideStep(up, ARMS), GuideStep(down, ARMS)),
        )
    }

    /**
     * Rosca alternada (ficha rosca_alternada): um braço de cada vez, então os dois lados são declarados
     * separados (bilateral = false). O braço de trás ([Side.FAR]) fica estendido, IGUAL em todos os passos, 10° à
     * frente (14.26, O-f: o halter dele aparece à frente da coxa, e continua ao lado do corpo). Movem-se só o
     * cotovelo do braço da frente ([nearElbow]) e o punho dele, que vira a palma para cima ([nearGrip], 14.26 O-e):
     * de lado (palma para o corpo) embaixo, de ponta (palma para cima) em cima. O halter de trás fica de lado.
     * 1. os dois braços estendidos, halteres ao lado do corpo; 2. o braço da frente dobrado (140°), halter perto
     * do ombro, o de trás estendido; 3. de volta, os dois estendidos ("faça o mesmo com o outro braço" é do texto).
     *
     * Pontos de postura:
     * 1. "Cotovelos junto ao corpo": visível; os ombros fixos por construção (o da frente em 0°, o de trás em 10°).
     * 2. "Tronco reto, sem balançar": visível; tronco fixo e vertical.
     * 3. "Um braço de cada vez": visível no passo 2 (um dobrado, o outro estendido) e dito nos passos 2 e 3.
     * O destaque é por segmento, não por lado: o braço de trás também fica na cor primária, apagado como todo o
     * lado de trás.
     */
    private fun alternatingCurl(): GuideEntry {
        val still = Limbs(shoulder = 0.0, elbow = 0.0, hip = 0.0, knee = 0.0, ankle = 0.0)
        fun standing(nearElbow: Double, nearGrip: DumbbellGrip) = Pose(
            hip = STANDING_HIP,
            trunk = 0.0,
            near = still.copy(elbow = nearElbow),
            far = still.copy(shoulder = ALTERNATE_FAR_SHOULDER),
            supports = setOf(Support.FEET_ON_FLOOR),
            props = listOf(Prop.Dumbbell(Side.FAR, grip = DumbbellGrip.SIDE_ON), Prop.Dumbbell(Side.NEAR, grip = nearGrip)),
        )
        val down = standing(nearElbow = 0.0, nearGrip = DumbbellGrip.SIDE_ON)
        val up = standing(nearElbow = CURL_TOP, nearGrip = DumbbellGrip.END_ON)
        return GuideEntry(
            key = "rosca_alternada",
            name = "Rosca alternada",
            view = View.SIDE,
            bilateral = false,
            steps = listOf(GuideStep(down, ARMS), GuideStep(up, ARMS), GuideStep(down, ARMS)),
        )
    }

    // ---- Deitado no banco ----

    /**
     * Supino com halteres pegada neutra (ficha supino_halteres_pegada_neutra): deitado como no supino reto.
     * Movem-se os ombros e os cotovelos ([lying]); cabeça, costas, quadril e pés ficam no lugar. A pegada
     * neutra não aparece de lado.
     * 1. braços estendidos, halteres acima do peito; 2. cotovelos dobrados perto do corpo (o braço quase na linha
     * do tronco, acima do tampo) e halteres ao lado do peito, antebraço vertical; 3. braços estendidos de novo.
     *
     * Pontos de postura:
     * 1. "Cabeça, costas e quadril apoiados no banco": visível; o apoio BACK_ON_BENCH confere quadril e ombro no
     * tampo, e a cabeça, em linha com o tronco, fica sobre o banco.
     * 2. "Pés firmes no chão": visível; o apoio FEET_ON_FLOOR.
     * 3. "Palmas viradas uma para a outra o tempo todo": no texto (passo 1) e nos erros ("Girar os punhos"), e,
     * desde a 14.26 (O-e), no desenho: o halter de lado, atravessado, em todos os passos. É o que o distingue do
     * supino reto, que tem o halter de ponta.
     */
    private fun neutralGripBenchPress(): GuideEntry {
        val up = lying(shoulder = 90.0, elbow = 0.0)
        val down = lying(shoulder = -5.0, elbow = 95.0)
        val arms = setOf(Segment.UPPER_ARM, Segment.FOREARM)
        return GuideEntry(
            key = "supino_halteres_pegada_neutra",
            name = "Supino com halteres pegada neutra",
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(up, arms), GuideStep(down, arms), GuideStep(up, arms)),
        )
    }

    /**
     * Tríceps testa com halteres (ficha triceps_testa_halteres): deitado como no supino. Só os cotovelos se
     * movem ([elbow]); o braço do ombro ao cotovelo fica parado, apontando para cima, um pouco para o lado da
     * cabeça (ombro fixo em 95°).
     * 1. braços estendidos, halteres acima do peito; 2. cotovelos dobrados (110°), halteres descidos ao lado da
     * cabeça; 3. braços estendidos de novo.
     *
     * Pontos de postura:
     * 1. "Cotovelos apontando para cima, sem abrir": apontando para cima, visível (ombro fixo); "sem abrir" é de
     * frente, não aparece de lado, e está nos erros ("Abrir os cotovelos para os lados").
     * 2. "Costas e quadril apoiados no banco": visível; o apoio BACK_ON_BENCH.
     * 3. "Punhos retos": por construção. As palmas uma para a outra (ficha, posição inicial): o halter de lado
     * (14.26, O-e).
     */
    private fun lyingTricepsExtension(): GuideEntry {
        fun extension(elbow: Double) = lying(shoulder = TESTA_SHOULDER, elbow = elbow)
        val up = extension(elbow = 0.0)
        val down = extension(elbow = 110.0)
        return GuideEntry(
            key = "triceps_testa_halteres",
            name = "Tríceps testa com halteres",
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(up, ARMS), GuideStep(down, ARMS), GuideStep(up, ARMS)),
        )
    }

    // ---- Sentado no banco ----

    /**
     * Tríceps francês com halter (ficha triceps_frances_halter): sentado na ponta do banco reto, de lado,
     * olhando para a direita; o banco vai para trás do quadril e os joelhos ficam além da ponta dele, pernas na
     * vertical e pés no chão (apoios [Support.SEATED_ON_BENCH] e [Support.FEET_ON_FLOOR]). Um halter só, seguro
     * pelas duas mãos: os dois braços iguais, o de trás coberto pelo da frente.
     * Só os cotovelos se movem ([elbow]); o braço do ombro ao cotovelo fica parado, para cima, perto da cabeça
     * (ombro fixo em 170°).
     * 1. braços estendidos, halter acima da cabeça; 2. cotovelos dobrados (120°), halter descido atrás da
     * cabeça, na altura dela; 3. braços estendidos de novo.
     *
     * Pontos de postura:
     * 1. "Cotovelos apontando para cima, perto da cabeça": visível; ombro fixo em 170°.
     * 2. "Costas retas, sem arquear": visível; o tronco é um segmento reto e vertical em todos os passos.
     * 3. "Pescoço reto, olhar para a frente": visível; pescoço em 0°.
     */
    private fun overheadTricepsExtension(): GuideEntry {
        fun seated(elbow: Double) = Pose(
            hip = Point(0.60, SEATED_BENCH.top + Skeleton.BACK_OFFSET),
            trunk = 0.0,
            // Coxa quase na horizontal (84°) e perna na vertical (joelho 84°): o pé no chão.
            near = Limbs(shoulder = FRANCES_SHOULDER, elbow = elbow, hip = 84.0, knee = 84.0, ankle = 0.0),
            supports = setOf(Support.SEATED_ON_BENCH, Support.FEET_ON_FLOOR),
            props = listOf(SEATED_BENCH, Prop.Dumbbell(Side.NEAR)),
        )
        val up = seated(elbow = 0.0)
        val down = seated(elbow = 120.0)
        return GuideEntry(
            key = "triceps_frances_halter",
            name = "Tríceps francês com halter",
            view = View.SIDE,
            bilateral = true,
            steps = listOf(GuideStep(up, ARMS), GuideStep(down, ARMS), GuideStep(up, ARMS)),
        )
    }
}
