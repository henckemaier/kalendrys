package com.kalendrys.app.domain.guide

import java.io.File
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O domínio do guia ilustrado (v1.13.0, ADR-0005 13.3, 13.5 e 14.1) por propriedades que não repetem a conta
 * do app: o corpo é rígido (mover e girar não deformam), a vista de frente espelha, o centro de massa
 * acompanha o corpo, a conferência da pose pega cada pose do catálogo quando ela é estragada de um jeito só,
 * o quadro acompanha as poses, e o catálogo bate com as fichas (vista, acessórios e textos sem sobra).
 */
class GuideDomainExtrasTest {

    private val eps = 1e-9

    private fun all(p: BodyPoints): List<Point> = listOf(p.hip, p.shoulder, p.neckTop, p.headCenter) +
        Side.entries.flatMap { side ->
            val s = p.side(side)
            listOf(s.shoulder, s.hip, s.elbow, s.hand, s.knee, s.ankle, s.toe, s.heel)
        }

    private fun assertNear(message: String, expected: Point, actual: Point) {
        assertEquals("$message (x)", expected.x, actual.x, eps)
        assertEquals("$message (y)", expected.y, actual.y, eps)
    }

    private fun Random.angle(range: Range) = range.min + nextDouble() * (range.max - range.min)

    private fun Random.limbs(limits: JointLimits) = Limbs(
        shoulder = angle(limits.shoulder),
        elbow = angle(limits.elbow),
        hip = angle(limits.hip),
        knee = angle(limits.knee),
        ankle = angle(limits.ankle),
    )

    private fun Random.sidePose(): Pose {
        val limits = PoseLimits.SIDE
        return Pose(
            hip = Point(0.3 + nextDouble() * 0.8, 0.2 + nextDouble() * 0.6),
            trunk = angle(limits.trunk),
            neck = angle(limits.neck),
            near = limbs(limits),
            far = limbs(limits),
        )
    }

    private fun Random.frontPose(): Pose {
        val limits = PoseLimits.FRONT
        return Pose(
            hip = Point(0.5 + nextDouble() * 0.4, 0.5 + nextDouble() * 0.1),
            trunk = 0.0,
            near = limbs(limits),
            far = limbs(limits),
            view = View.FRONT,
        )
    }

    /** As poses do catálogo, com o nome do exercício e o passo. */
    private fun catalogPoses(): List<Triple<String, GuideEntry, Pose>> =
        GuideCatalog.entries.flatMap { entry -> entry.steps.mapIndexed { i, step -> Triple("${entry.key} passo ${i + 1}", entry, step.pose) } }

    /** Os campos de um acessório que são posição no quadro: em x, em y, e os que são só uma distância. */
    private val xFields = setOf("left", "right", "seatBack", "seatFront", "face", "footPlate", "column", "center")
    // "backTop" é um ponto na cadeira e no banco inclinado (anda inteiro) e uma altura na cadeira vista de frente.
    private val yFields = setOf("top", "seatTop", "backTop", "footTop")
    private val distanceFields = setOf("hangReach", "seatHalfWidth")

    /**
     * A profundidade declarada num lado (lote 6: o segmento que sai do plano do desenho), lida pelo nome do campo
     * para este teste compilar antes e depois de ela existir; zero se o campo não existe.
     */
    private fun depth(limbs: Limbs, vararg names: String): Boolean = names.any { name ->
        val field = runCatching { Limbs::class.java.getDeclaredField(name) }.getOrNull() ?: return@any false
        field.isAccessible = true
        (field.get(limbs) as? Double ?: 0.0) != 0.0
    }

    // Com QUALQUER profundidade no lado, o app confere ombro e quadril pela abertura que sobra no plano, e não
    // pelo ângulo declarado: o lado inteiro fica de fora desta conferência.
    private fun armOutOfPlane(limbs: Limbs) = depth(limbs, "upperArmDepth", "forearmDepth", "thighDepth", "shinDepth")

    private fun legOutOfPlane(limbs: Limbs) = armOutOfPlane(limbs)

    /**
     * O acessório deslocado ([dx], [dy]), campo a campo: os pontos e as posições em x e em y andam; o resto (lado,
     * pegada, distâncias, opções) fica. Feito pelos campos da classe, e não por um `when` dos tipos, para um
     * acessório novo não quebrar a compilação deste teste; quem confere que TODO tipo do catálogo é conhecido aqui
     * é o teste dos tipos de acessório. Null: há um número que este teste não sabe se é posição (campo novo).
     */
    private fun movedProp(prop: Prop, dx: Double, dy: Double): Prop? {
        val fields = prop.javaClass.declaredFields.filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) }
        val constructor = prop.javaClass.declaredConstructors.firstOrNull { c -> c.parameterTypes.toList() == fields.map { it.type } } ?: return null
        val values = fields.map { field ->
            field.isAccessible = true
            val value = field.get(prop)
            when {
                value is Point -> value + Point(dx, dy)
                value is Double && field.name in xFields -> value + dx
                value is Double && field.name in yFields -> value + dy
                value is Double && field.name in distanceFields -> value
                value is Double -> return null
                else -> value
            }
        }
        constructor.isAccessible = true
        return constructor.newInstance(*values.toTypedArray()) as Prop
    }

    /** A pose deslocada junto com o aparelho; null se algum acessório tem campo que este teste não conhece. */
    private fun Pose.movedBy(dx: Double, dy: Double = 0.0): Pose? {
        val moved = props.map { movedProp(it, dx, dy) ?: return null }
        return copy(hip = hip + Point(dx, dy), props = moved)
    }

    /** O nome do acessório como as fichas o escrevem (ADR-0005 3.2, lista fechada); null se o teste não o conhece. */
    private fun sheetName(prop: Prop): String? = when (prop.javaClass.simpleName) {
        "Dumbbell" -> "halter"
        "FlatBench" -> "banco reto"
        "InclineBench" -> "banco inclinado"
        "MachineChair", "FrontMachineChair" -> "cadeira de máquina"
        "Kettlebell" -> "kettlebell"
        "WallBars" -> "barra fixa ou espaldar"
        "AbWheel" -> "roda abdominal"
        "Cable" -> "cabo com barra ou puxador"
        else -> null
    }

    /** Preso ao chão ou à parede (o corpo se apoia nele), e não levado na mão. */
    private fun isFixed(prop: Prop) = sheetName(prop) in setOf("banco reto", "banco inclinado", "cadeira de máquina", "barra fixa ou espaldar", "cabo com barra ou puxador")

    // --- Esqueleto ----------------------------------------------------------------------------------

    @Test
    fun `de pe o boneco mede 1 do chao ao alto da cabeca, com sete cabecas e meia a oito`() {
        val standing = Pose(
            hip = Point(0.7, Skeleton.ANKLE_HEIGHT + Skeleton.SHIN + Skeleton.THIGH),
            trunk = 0.0,
            near = Limbs(0.0, 0.0, 0.0, 0.0, 0.0),
        )
        val p = PoseGeometry.points(standing)

        assertEquals(1.0, p.headCenter.y + Skeleton.HEAD_HALF_HEIGHT, eps)
        val heads = 1.0 / Skeleton.length(Segment.HEAD)
        assertTrue("cabeças na altura: $heads", heads in 7.5..8.0)
    }

    @Test
    fun `as massas somam 1, e as larguras sao positivas, com o tronco de frente mais largo que de lado`() {
        val oneSided = setOf(Segment.HEAD, Segment.NECK, Segment.TRUNK)
        assertEquals(1.0, Segment.entries.sumOf { Skeleton.mass(it) * (if (it in oneSided) 1 else 2) }, eps)
        for (view in View.entries) for (segment in Segment.entries) {
            val w = Skeleton.widths(view, segment)
            assertTrue("$view $segment", w.start > 0 && w.end > 0)
            assertTrue("$view $segment cabe na maior meia-largura", maxOf(w.start, w.end) / 2 <= Skeleton.maxHalfWidth(view) + eps)
        }
        val side = Skeleton.widths(View.SIDE, Segment.TRUNK)
        val front = Skeleton.widths(View.FRONT, Segment.TRUNK)
        assertTrue(front.start > side.start && front.end > side.end)
        assertTrue("mais largo nos ombros que na cintura", front.end > front.start && side.end > side.start)
    }

    // --- Geometria ----------------------------------------------------------------------------------

    @Test
    fun `de lado - mover o quadril desloca todos os pontos igual`() {
        val random = Random(1401)
        repeat(300) {
            val pose = random.sidePose()
            val d = Point(random.nextDouble() - 0.5, random.nextDouble() - 0.5)

            val before = all(PoseGeometry.points(pose))
            val after = all(PoseGeometry.points(pose.copy(hip = pose.hip + d)))

            before.indices.forEach { assertNear("ponto $it", before[it] + d, after[it]) }
        }
    }

    @Test
    fun `de lado - inclinar o tronco com as articulacoes paradas gira o corpo inteiro em volta do quadril`() {
        val random = Random(1402)
        repeat(300) {
            val pose = random.sidePose()
            val delta = random.nextDouble() * 120 - 60
            val rad = Math.toRadians(delta)
            // Inclinar para a frente é girar para o lado de +x: (0, 1) vai para (sen d, cos d).
            fun turned(p: Point): Point {
                val v = p - pose.hip
                return pose.hip + Point(v.x * cos(rad) + v.y * sin(rad), -v.x * sin(rad) + v.y * cos(rad))
            }

            val before = all(PoseGeometry.points(pose))
            val after = all(PoseGeometry.points(pose.copy(trunk = pose.trunk + delta)))

            before.indices.forEach { assertNear("ponto $it, tronco ${pose.trunk} + $delta", turned(before[it]), after[it]) }
        }
    }

    @Test
    fun `de frente - trocar os lados espelha o boneco em volta do quadril, e mover desloca tudo igual`() {
        val random = Random(1403)
        repeat(300) {
            val pose = random.frontPose()
            fun mirrored(p: Point) = Point(2 * pose.hip.x - p.x, p.y)

            val original = PoseGeometry.points(pose)
            val swapped = PoseGeometry.points(pose.copy(near = pose.far, far = pose.near))

            for (side in Side.entries) {
                val other = if (side == Side.NEAR) Side.FAR else Side.NEAR
                val a = original.side(side)
                val b = swapped.side(other)
                listOf(a.shoulder to b.shoulder, a.hip to b.hip, a.elbow to b.elbow, a.hand to b.hand, a.knee to b.knee, a.ankle to b.ankle, a.toe to b.toe, a.heel to b.heel)
                    .forEachIndexed { i, (x, y) -> assertNear("$side ponto $i", mirrored(x), y) }
            }
            val d = Point(0.07, -0.03)
            val moved = all(PoseGeometry.points(pose.copy(hip = pose.hip + d)))
            all(original).forEachIndexed { i, point -> assertNear("ponto $i", point + d, moved[i]) }
        }
    }

    @Test
    fun `centro de massa - fica dentro da caixa do corpo, acompanha o deslocamento e, de frente com os lados iguais, cai no meio`() {
        val random = Random(1404)
        repeat(300) {
            val pose = if (it % 2 == 0) random.sidePose() else random.frontPose()
            val p = PoseGeometry.points(pose)
            val com = PoseGeometry.centerOfMass(p)
            val points = all(p)

            assertTrue("x dentro da caixa", com.x >= points.minOf { q -> q.x } - eps && com.x <= points.maxOf { q -> q.x } + eps)
            assertTrue("y dentro da caixa", com.y >= points.minOf { q -> q.y } - eps && com.y <= points.maxOf { q -> q.y } + eps)
            val d = Point(0.11, 0.05)
            assertNear("deslocado", com + d, PoseGeometry.centerOfMass(PoseGeometry.points(pose.copy(hip = pose.hip + d))))
        }
        repeat(100) {
            val pose = random.frontPose().let { it.copy(far = it.near) }
            assertEquals(pose.hip.x, PoseGeometry.centerOfMass(PoseGeometry.points(pose)).x, eps)
        }
    }

    // --- Conferência da pose: cada pose do catálogo, estragada de um jeito só ------------------------

    @Test
    fun `cada articulacao de cada pose do catalogo, um grau fora da faixa, e pega pelo nome`() {
        var planar = 0
        for ((name, _, pose) in catalogPoses()) {
            val limits = PoseLimits.of(pose.view)
            fun check(joint: String, broken: Pose) =
                assertTrue("$name: $joint fora da faixa passou", PoseCheck.problems(broken).any { it.contains(joint) && it.contains("fora de") })
            for (out in listOf(limits.trunk.max + 1, limits.trunk.min - 1)) check("tronco", pose.copy(trunk = out))
            for (out in listOf(limits.neck.max + 1, limits.neck.min - 1)) check("pescoço", pose.copy(neck = out))
            // Membro que sai do plano do desenho (profundidade, lote 6): o ângulo dele no plano é conferido por
            // outra conta, a da profundidade, que tem os testes dela; aqui fica só o membro que está no plano.
            if (!armOutOfPlane(pose.near)) {
                for (out in listOf(limits.shoulder.max + 1, limits.shoulder.min - 1)) check("NEAR ombro", pose.copy(near = pose.near.copy(shoulder = out)))
                for (out in listOf(limits.elbow.max + 1, limits.elbow.min - 1)) check("cotovelo", pose.copy(near = pose.near.copy(elbow = out)))
                planar++
            }
            if (!armOutOfPlane(pose.far)) {
                for (out in listOf(limits.shoulder.max + 1, limits.shoulder.min - 1)) check("FAR ombro", pose.copy(far = pose.far.copy(shoulder = out)))
            }
            if (!legOutOfPlane(pose.far)) {
                for (out in listOf(limits.hip.max + 1, limits.hip.min - 1)) check("quadril", pose.copy(far = pose.far.copy(hip = out)))
            }
            if (!legOutOfPlane(pose.near)) {
                for (out in listOf(limits.knee.max + 1, limits.knee.min - 1)) check("joelho", pose.copy(near = pose.near.copy(knee = out)))
                planar++
            }
            for (out in listOf(limits.ankle.max + 1, limits.ankle.min - 1)) check("tornozelo", pose.copy(far = pose.far.copy(ankle = out)))
        }
        assertTrue("quase todas as poses têm braço e perna no plano: $planar", planar >= catalogPoses().size)
    }

    @Test
    fun `os limites da faixa valem - a pose na borda de cada articulacao nao e recusada por ela`() {
        for (view in View.entries) {
            val limits = PoseLimits.of(view)
            val base = Pose(hip = Point(0.7, 0.6), trunk = limits.trunk.max, neck = limits.neck.min, near = Limbs(
                shoulder = limits.shoulder.max, elbow = limits.elbow.min, hip = limits.hip.max, knee = limits.knee.max, ankle = limits.ankle.min,
            ), view = view)
            assertEquals("$view: nenhuma articulação fora", emptyList<String>(), PoseCheck.problems(base).filter { it.contains("fora de") })
        }
    }

    @Test
    fun `cada pose do catalogo com o quadril 5 centesimos acima ou abaixo do apoio declarado e recusada`() {
        for ((name, _, pose) in catalogPoses()) {
            assertTrue("$name declara apoio", pose.supports.isNotEmpty())
            assertTrue("$name: acima do apoio passou", PoseCheck.problems(pose.copy(hip = pose.hip + Point(0.0, 0.05))).isNotEmpty())
            assertTrue("$name: abaixo do apoio passou", PoseCheck.problems(pose.copy(hip = pose.hip + Point(0.0, -0.05))).isNotEmpty())
        }
    }

    @Test
    fun `cada pose do catalogo deslocada junto com o aparelho continua valida - a conferencia nao depende do lugar no quadro`() {
        var checked = 0
        for ((name, entry, pose) in catalogPoses()) for (dx in listOf(-0.05, 0.03, 0.05)) {
            val moved = pose.movedBy(dx) ?: continue
            // Caber no quadro depende do lugar, por definição: é a única conferência que fica de fora.
            val problems = PoseCheck.problems(moved, entry.bilateral).filterNot { it.contains("fora do quadro") }
            assertEquals("$name deslocada $dx", emptyList<String>(), problems)
            checked++
        }
        assertTrue("poses conferidas: $checked", checked >= 30)
    }

    @Test
    fun `tipos de acessorio - todo tipo do catalogo e conhecido deste teste, com o nome da ficha, e desloca-lo zero devolve o mesmo`() {
        val props = catalogPoses().flatMap { (_, _, pose) -> pose.props }.distinct()
        val types = props.map { it.javaClass.simpleName }.toSet()
        // Os sete tipos até o lote 4 (14.17): halter, banco reto, cadeira, banco inclinado, kettlebell, espaldar e roda.
        val upToLot4 = setOf("Dumbbell", "FlatBench", "MachineChair", "InclineBench", "Kettlebell", "WallBars", "AbWheel")
        assertTrue("faltam no catálogo: ${upToLot4 - types}", types.containsAll(upToLot4))
        for (prop in props) {
            assertNotNull("${prop.javaClass.simpleName}: acessório sem nome de ficha neste teste", sheetName(prop))
            assertEquals("$prop: deslocar zero devolve o mesmo", prop, movedProp(prop, 0.0, 0.0))
        }
        // Deslocado de verdade, o acessório preso muda de lugar e o levado na mão não tem lugar próprio.
        for (prop in props) {
            val moved = movedProp(prop, 0.05, 0.0)
            if (isFixed(prop)) assertTrue("$prop: preso, tem de mudar ao deslocar", moved != prop) else assertEquals("$prop: levado na mão", prop, moved)
        }
    }

    @Test
    fun `banco inclinado, espaldar, kettlebell e roda - a pose so vale com o acessorio no lugar dele`() {
        val names = listOf("banco inclinado", "barra fixa ou espaldar", "kettlebell", "roda abdominal")
        for (wanted in names) {
            val poses = catalogPoses().filter { (_, _, pose) -> pose.props.any { sheetName(it) == wanted } }
            assertTrue("$wanted: há pose no catálogo", poses.isNotEmpty())
            for ((name, entry, pose) in poses) {
                assertEquals("$name vale como está", emptyList<String>(), PoseCheck.problems(pose, entry.bilateral))
                // O corpo 8 centésimos para cima ou para baixo, com tudo o mais parado: sai do apoio (o chão, o banco,
                // a barra), e o acessório preso deixa de encostar.
                for (dy in listOf(0.08, -0.08)) {
                    assertTrue("$name: corpo deslocado $dy passou", PoseCheck.problems(pose.copy(hip = pose.hip + Point(0.0, dy)), entry.bilateral).isNotEmpty())
                }
            }
            // O acessório preso 8 centésimos para cima, com o corpo parado: em algum passo a pose deixa de valer.
            val fixedPoses = poses.filter { (_, _, pose) -> pose.props.any { isFixed(it) && sheetName(it) == wanted } }
            if (fixedPoses.isNotEmpty()) {
                val refused = fixedPoses.count { (_, entry, pose) ->
                    val broken = pose.copy(props = pose.props.map { if (isFixed(it) && sheetName(it) == wanted) movedProp(it, 0.0, 0.08) ?: it else it })
                    PoseCheck.problems(broken, entry.bilateral).isNotEmpty()
                }
                assertTrue("$wanted 8 centésimos acima com o corpo parado: nenhuma pose foi recusada", refused > 0)
            }
        }
    }

    @Test
    fun `cada pose do catalogo sem o aparelho no lugar - corpo deslocado e aparelho parado - e recusada`() {
        for ((name, _, pose) in catalogPoses().filter { (_, _, p) -> p.props.any { isFixed(it) } }) {
            for (d in listOf(Point(0.0, 0.08), Point(0.0, -0.08))) {
                assertTrue("$name: corpo fora do aparelho passou ($d)", PoseCheck.problems(pose.copy(hip = pose.hip + d)).isNotEmpty())
            }
        }
    }

    @Test
    fun `exercicio dos dois lados - qualquer articulacao diferente num lado e pega`() {
        val bilateral = catalogPoses().filter { (_, entry, _) -> entry.bilateral }
        assertTrue("há exercício dos dois lados", bilateral.size >= 12)
        for ((name, _, pose) in bilateral) {
            val variants = listOf(
                pose.near.copy(shoulder = pose.near.shoulder + 1), pose.near.copy(elbow = pose.near.elbow + 1),
                pose.near.copy(hip = pose.near.hip + 1), pose.near.copy(knee = pose.near.knee + 1), pose.near.copy(ankle = pose.near.ankle - 1),
            )
            for (far in variants) {
                assertTrue("$name: lado diferente passou", PoseCheck.problems(pose.copy(far = far), bilateral = true).any { it.contains("lados diferentes") })
            }
        }
    }

    @Test
    fun `exercicio de um lado de cada vez - os lados diferem em algum passo e a conferencia dos dois lados o recusa`() {
        for (entry in GuideCatalog.entries.filter { !it.bilateral }) {
            val poses = entry.steps.map { it.pose }
            assertTrue("${entry.key}: declarado de um lado mas os lados são iguais em todos os passos", poses.any { it.near != it.far })
            for (pose in poses.filter { it.near != it.far }) {
                assertTrue("${entry.key}: a conferência dos dois lados tem de recusar", PoseCheck.problems(pose, bilateral = true).any { it.contains("lados diferentes") })
            }
        }
    }

    @Test
    fun `equilibrio - o terra romeno em pe perde o equilibrio com o corpo inclinado sem o quadril ir para tras`() {
        val standing = catalogPoses().filter { (_, entry, pose) ->
            entry.key == "levantamento_terra_romeno_halteres" && pose.supports == setOf(Support.FEET_ON_FLOOR) && pose.trunk == 0.0
        }
        assertTrue("o terra romeno tem passo em pé", standing.isNotEmpty())
        for ((name, _, pose) in standing) {
            // O tronco 60 graus mais para a frente, com as pernas e os pés onde estavam: a coxa segue em relação ao
            // chão (o ângulo do quadril cresce junto), então só o tronco, a cabeça e os braços vão para a frente.
            val leaning = pose.copy(trunk = pose.trunk + 60, near = pose.near.copy(hip = pose.near.hip + 60), far = pose.far.copy(hip = pose.far.hip + 60))
            val before = PoseGeometry.points(pose)
            val after = PoseGeometry.points(leaning)
            assertNear("$name: os pés não saem do lugar", before.near.toe, after.near.toe)
            if (leaning.trunk <= PoseLimits.SIDE.trunk.max && leaning.near.hip <= PoseLimits.SIDE.hip.max) {
                assertTrue("$name inclinada sem compensar passou: ${PoseCheck.problems(leaning)}", PoseCheck.problems(leaning).any { it.contains("sem equilíbrio") })
            }
        }
    }

    @Test
    fun `de frente com profundidade - o ombro alem do limite de abertura e recusado dos dois lados da faixa, e dentro dela passa (14_35)`() {
        // As poses de frente em que o lado tem alguma profundidade (a abdutora): nelas a abertura é a que sobra no
        // plano. Antes da correção, um ombro a 181 graus voltava para dentro da conta e passava.
        val poses = catalogPoses().filter { (_, _, pose) -> pose.view == View.FRONT && armOutOfPlane(pose.near) }
        assertTrue("há pose de frente com profundidade no catálogo", poses.isNotEmpty())
        val limits = PoseLimits.FRONT.shoulder
        for ((name, _, pose) in poses) {
            fun shoulderProblems(angle: Double) =
                PoseCheck.problems(pose.copy(near = pose.near.copy(shoulder = angle))).filter { it.contains("NEAR ombro") && it.contains("fora de") }
            for (out in listOf(limits.max + 1, limits.max + 45, limits.min - 1, limits.min - 45)) {
                assertTrue("$name: ombro a $out passou", shoulderProblems(out).isNotEmpty())
            }
            for (inside in listOf(limits.min, 0.0, 45.0, 90.0, 91.0, 135.0, limits.max - 1, limits.max)) {
                assertEquals("$name: ombro a $inside é possível", emptyList<String>(), shoulderProblems(inside))
            }
        }
    }

    // --- Quadro -------------------------------------------------------------------------------------

    @Test
    fun `quadro - nao depende da ordem dos passos e acompanha o deslocamento`() {
        for (entry in GuideCatalog.entries) {
            val poses = entry.steps.map { it.pose }
            val viewport = GuideViewport.of(poses)

            assertEquals("${entry.key}: ordem", viewport, GuideViewport.of(poses.reversed()))
            assertEquals("${entry.key}: o mesmo da entrada", viewport, GuideViewport.of(entry))
            assertEquals("${entry.key}: passo repetido não muda", viewport, GuideViewport.of(poses + poses.first()))
            val movedPoses = poses.map { it.movedBy(0.05) }
            if (movedPoses.any { it == null }) continue
            val moved = GuideViewport.of(movedPoses.filterNotNull())
            assertEquals("${entry.key}: esquerda", viewport.left + 0.05, moved.left, eps)
            assertEquals("${entry.key}: direita", viewport.right + 0.05, moved.right, eps)
            assertEquals("${entry.key}: alto", viewport.top, moved.top, eps)
            assertEquals("${entry.key}: chão", viewport.bottom, moved.bottom, eps)
        }
    }

    @Test
    fun `quadro - poses sorteadas - proporcao entre 1 e 2, chao dentro e nenhum ponto de fora dos lados nem de cima`() {
        val random = Random(1405)
        repeat(300) {
            val poses = List(random.nextInt(1, 5)) { random.sidePose() }
            val v = GuideViewport.of(poses)

            assertTrue("proporção ${v.aspect}", v.aspect >= GuideViewport.MIN_ASPECT - eps && v.aspect <= GuideViewport.MAX_ASPECT + eps)
            assertTrue("o chão fica dentro", v.bottom < 0 && v.top > 0)
            for (pose in poses) for (point in all(PoseGeometry.points(pose))) {
                assertTrue("ponto $point fora de $v", point.x >= v.left - eps && point.x <= v.right + eps && point.y <= v.top + eps)
            }
        }
    }

    @Test
    fun `quadro - um passo a mais nunca encolhe o quadro`() {
        val random = Random(1406)
        repeat(200) {
            val poses = List(random.nextInt(1, 4)) { random.sidePose() }
            val smaller = GuideViewport.of(poses)
            val bigger = GuideViewport.of(poses + random.sidePose())

            assertTrue("largura", bigger.width >= smaller.width - eps)
            assertTrue("altura", bigger.height >= smaller.height - eps)
        }
    }

    // --- Catálogo contra as fichas ------------------------------------------------------------------

    private fun file(vararg candidates: String): File = candidates.map(::File).first { it.exists() }

    private fun sheet(key: String): String =
        file("../docs/exercicios/$key.md", "docs/exercicios/$key.md").readText(Charsets.UTF_8).replace("\r\n", "\n")

    private fun field(sheet: String, name: String): String =
        Regex("""\*\*$name:\*\*\s*(.+)""").find(sheet)!!.groupValues[1].trim()

    private fun items(sheet: String, title: String): Int {
        val body = sheet.substringAfter("## $title\n").substringBefore("\n## ")
        return Regex("""^\d+\.\s+\S""", RegexOption.MULTILINE).findAll(body).count()
    }

    @Test
    fun `procurar pela chave acha a entrada, e chave desconhecida nao acha nada`() {
        for (entry in GuideCatalog.entries) assertEquals(entry, GuideCatalog.find(entry.key))
        for (key in listOf("", "nao_existe", "Supino_reto_halteres", "supino_reto_halteres ", "supino reto halteres")) {
            assertNull("[$key]", GuideCatalog.find(key))
        }
    }

    @Test
    fun `cada entrada bate com a ficha - chave, vista, acessorios, numero de passos e a mesma vista em todos os passos`() {
        for (entry in GuideCatalog.entries) {
            val sheet = sheet(entry.key)
            assertEquals("${entry.key}: chave", "`${entry.key}`", field(sheet, "Chave"))
            assertEquals("${entry.key}: vista", if (entry.view == View.SIDE) "de lado" else "de frente", field(sheet, "Vista"))
            assertEquals("${entry.key}: passos", items(sheet, "Passos"), entry.steps.size)
            assertTrue("${entry.key}: todos os passos na vista da entrada", entry.steps.all { it.pose.view == entry.view })

            val props = entry.steps.flatMap { it.pose.props }
            val drawn = props.mapNotNull { sheetName(it) }.toSet()
            val onSheet = field(sheet, "Acessórios").split(",").map { it.trim() }.toSet()
            if (props.all { sheetName(it) != null }) {
                assertEquals("${entry.key}: acessórios", onSheet, drawn)
            } else {
                assertTrue("${entry.key}: acessório desenhado que a ficha não tem: ${drawn - onSheet}", onSheet.containsAll(drawn))
            }
            assertTrue("${entry.key}: o mesmo aparelho preso em todos os passos", entry.steps.map { step -> step.pose.props.filter { isFixed(it) }.toSet() }.toSet().size == 1)
        }
    }

    @Test
    fun `os textos do app sao so os das entradas do catalogo, numerados de 1 em diante, um por item da ficha`() {
        val xml = file("src/main/res/values/exercise_guides.xml", "app/src/main/res/values/exercise_guides.xml").readText(Charsets.UTF_8)
        val names = Regex("""<string name="(guide_[a-z0-9_]+)"""").findAll(xml).map { it.groupValues[1] }.toList()
        val fixed = setOf("guide_disclaimer", "guide_step_title", "guide_tips_title", "guide_errors_title")
        assertEquals("nome repetido", names.size, names.toSet().size)

        val expected = GuideCatalog.entries.flatMap { entry ->
            val sheet = sheet(entry.key)
            (1..items(sheet, "Passos")).map { "guide_${entry.key}_step_$it" } +
                (1..items(sheet, "Dicas")).map { "guide_${entry.key}_tip_$it" } +
                (1..items(sheet, "Erros comuns")).map { "guide_${entry.key}_error_$it" }
        }.toSet()

        assertEquals(expected, names.toSet() - fixed)
        assertNotNull(names.firstOrNull { it == "guide_disclaimer" })
    }
}
