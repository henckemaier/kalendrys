package com.kalendrys.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

const val PACKAGE_NAME = "com.kalendrys.app"

private const val TIMEOUT_MS = 5_000L

/** A primeira tela pode demorar mais (partida a frio sem perfil, no StartupBenchmark). */
private const val STARTUP_TIMEOUT_MS = 10_000L
private val SAMPLE_TASKS = listOf("Perfil: revisar e-mails", "Perfil: reunião semanal", "Perfil: pagar contas")
private const val SAMPLE_ROUTINE = "Perfil: treino"

/** Limite de rolagens por busca: cobre listas longas sem prender a jornada numa tela inesperada. */
private const val MAX_SCROLLS = 40

/** Abaixo desta fração da altura o item pode estar sob o botão flutuante; rola um pouco mais. */
private const val SAFE_BOTTOM_FRACTION = 0.7f

/** Mais que a espera de 500 ms do campo de texto (salvar na hora, v1.9.0): a gravação sai antes do Voltar. */
private const val TEXT_DEBOUNCE_WAIT_MS = 700L

/** Voltas no máximo para sair de uma tela interna (a primeira pode só fechar o teclado). */
private const val MAX_BACKS = 3

/** Quantos textos da tela vão na mensagem de falha. */
private const val SUMMARY_ITEMS = 25

/*
 * Jornadas da v1.8.0 (E7): o app abre na Hoje e a aba Rotinas não existe mais (as rotinas ficam na
 * linha do tempo da Hoje e em "Todas as rotinas"). Cada jornada abre a SUA aba e espera um marcador
 * que só aquela tela tem (o rótulo da aba está sempre na barra e não serve de espera), e só cria o
 * exemplo que não achar rolando a lista: rodar de novo, ou com os dados de quem usa o app, não duplica.
 *
 * v1.9.0 (salvar na hora, ADR-0002 15.3 a 15.5): o detalhe da tarefa e o editor de rotina não têm mais
 * "Salvar"; a jornada edita um campo e volta ([editAndLeave]). Criar rotina é pelo "Criar rotina" (no
 * rodapé, ou na barra do topo em altura compacta), e a tela fecha depois. O painel de nova tarefa e o
 * diálogo de nova lista seguem com "Salvar".
 *
 * FALHAR ALTO (v1.9.0, E5): na geração da v1.8.0 e na primeira da v1.9.0, "Todas as rotinas" e o editor
 * de rotina ficaram FORA do perfil porque a jornada saía cedo, calada, e o teste passava. Agora cada
 * passo que precisa de um elemento derruba a geração com o nome do passo e o que estava na tela
 * ([fail]). Só a busca é opcional (rolar a lista atrás de um item, que pode não existir ainda) e o
 * que a tela pode legitimamente não ter (uma lista curta que não rola); o passo que depende da busca
 * confere o resultado.
 */

/**
 * TODO seletor das jornadas passa por aqui (v1.10.0, E0): restrito ao pacote do app. Sem o pacote, um
 * marcador casava com o widget da tela inicial (desc "Nova tarefa", igual ao FAB da aba Tarefas), e o
 * backTo "chegava" depois de o Voltar ter saído do app. Cria um seletor novo a cada chamada (o
 * BySelector acumula critérios e não aceita dois pacotes).
 */
private fun inApp(): BySelector = By.pkg(PACKAGE_NAME)

/** O app está em primeiro plano (a janela ativa é dele). */
private fun MacrobenchmarkScope.appInForeground(): Boolean =
    runCatching { device.currentPackageName }.getOrNull() == PACKAGE_NAME

/**
 * Aperta Voltar SÓ com o app em primeiro plano, e derruba em [step] se o Voltar levar para fora dele:
 * fora do app, um Voltar a mais mexe na tela inicial e o passo seguinte já não diz nada.
 */
private fun MacrobenchmarkScope.pressBackInApp(step: String) {
    if (!appInForeground()) fail("$step: o app não está em primeiro plano; não aperta Voltar fora dele")
    device.pressBack()
    device.waitForIdle()
    if (!appInForeground()) fail("$step: o Voltar saiu do app")
}

/** Abas e o marcador de cada tela (qualquer um deles basta: com e sem conteúdo). */
private enum class Tab(val label: String, val markers: List<BySelector>) {
    TODAY("Hoje", listOf(inApp().text("Progresso do dia"), inApp().text("Nada no seu dia ainda"))),
    TASKS("Tarefas", listOf(inApp().text("Buscar tarefas"), inApp().text("Nenhuma tarefa"))),
    CALENDAR("Calendário", listOf(inApp().desc("Próximo mês"))),

    // v1.12.0 (ADR-0004): a aba Treino; o botão "Exercícios salvos" da barra (descrição) ou o estado vazio.
    WORKOUT("Treino", listOf(inApp().desc("Exercícios salvos"), inApp().text("Nenhum treino ainda"))),
}

/**
 * O treino que a jornada do Treino usa (v1.13.0): a PRÓPRIA jornada o cria e o apaga no fim, sem depender
 * dos dados do aparelho. Dois exercícios com guia ilustrado (o nome casa com o catálogo), com peso numérico
 * (o menos e o mais do peso aparecem) e descanso (marcar a série abre o descanso).
 */
private const val WORKOUT_ROUTINE = "Perfil: Academia"
private const val WORKOUT_EXERCISE = "Cadeira extensora"
private const val WORKOUT_EXERCISE_2 = "Rosca direta"
private const val WORKOUT_LOAD = "20 kg"
private const val WORKOUT_REST_SECONDS = "60"

/** O diálogo do exercício no editor de rotina (título do diálogo de um exercício novo). */
private val EXERCISE_DIALOG: BySelector = inApp().text("Novo exercício")

/** O guia completo aberto (os títulos dos passos são texto só nele: no cartão a semântica é limpa). */
private val FULL_GUIDE: BySelector = inApp().textStartsWith("Passo 1 de")

/** "Pular" do painel do descanso (a descrição; o texto visível é só "Pular"). */
private val REST_SKIP: BySelector = inApp().desc("Pular o descanso")

/** Título do diálogo de descartar o treino (no modo treino e no cartão "Em andamento" da aba). */
private val DISCARD_WORKOUT_DIALOG: BySelector = inApp().text("Descartar o treino?")

/** O detalhe da tarefa aberto (o título da barra). */
private val TASK_DETAIL_MARKER: BySelector = inApp().text("Detalhes da tarefa")

/**
 * O cartão da lista no detalhe da tarefa (T3, v1.10.0): sem itens diz "Lista vazia"; com itens, o
 * progresso ("1 de 2 marcados"). A jornada não adiciona itens, mas os dados do aparelho podem ter.
 */
private val LIST_CARD_MARKERS: List<BySelector> = listOf(inApp().text("Lista vazia"), inApp().textContains(" marcad"))

/** O FAB de "Todas as rotinas" (a descrição; o editor novo tem "Nova rotina" só como TEXTO, no título). */
private val ALL_ROUTINES_MARKER: BySelector = inApp().desc("Nova rotina")

/** O FAB da aba Tarefas (a da Hoje diz também o dia: "Nova tarefa em ..."). */
private val TASKS_FAB: BySelector = inApp().desc("Nova tarefa")

/**
 * Derruba a geração no passo [step], com os textos da tela na mensagem: sem eles, a falha no emulador
 * só diria o passo, não onde a jornada estava.
 */
private fun MacrobenchmarkScope.fail(step: String): Nothing =
    error("$step. Na tela (${runCatching { device.currentPackageName }.getOrNull()}): ${screenSummary()}")

/** Os textos e descrições visíveis do app, na ordem da árvore (sem repetir). */
private fun MacrobenchmarkScope.screenSummary(): String =
    runCatching {
        device.findObjects(inApp())
            .mapNotNull { node -> runCatching { node.text?.takeIf { it.isNotBlank() } ?: node.contentDescription }.getOrNull() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(SUMMARY_ITEMS)
            .joinToString(" | ", prefix = "[", postfix = "]")
    }.getOrDefault("[sem leitura]")

/** Espera [selector] aparecer; senão derruba em [step]. */
private fun MacrobenchmarkScope.requireShown(selector: BySelector, step: String, timeoutMs: Long = TIMEOUT_MS) {
    if (!device.wait(Until.hasObject(selector), timeoutMs)) fail(step)
}

/** Espera [selector] e toca nele (buscando de novo se a tela recompor); senão derruba em [step]. */
private fun MacrobenchmarkScope.requireClick(selector: BySelector, step: String) {
    requireShown(selector, step)
    if (!actOnFresh(selector) { it.click() }) fail(step)
}

/**
 * Volta até a tela com algum dos [markers] (seletores [inApp]: só marcadores do app contam): o primeiro
 * Voltar pode só fechar o teclado (o dumpsys nem sempre diz que ele está aberto), por isso confere e
 * volta de novo; antes do primeiro, confere se já está lá. Derruba em [step] se não chegar e, já no Voltar que tirar o app do primeiro plano,
 * para com erro em vez de seguir apertando Voltar na tela inicial ([pressBackInApp]).
 */
private fun MacrobenchmarkScope.backTo(markers: List<BySelector>, step: String) {
    // Já na tela (um Voltar anterior, como o de fechar o teclado, já saiu): não aperta mais nada.
    if (appInForeground() && waitForAny(markers, timeoutMs = 0)) return
    repeat(MAX_BACKS) {
        pressBackInApp(step)
        if (waitForAny(markers)) return
        if (!appInForeground()) fail("$step: o app saiu do primeiro plano")
    }
    fail(step)
}

/** Espera qualquer um dos [selectors]; true se algum apareceu. */
private fun MacrobenchmarkScope.waitForAny(selectors: List<BySelector>, timeoutMs: Long = TIMEOUT_MS): Boolean {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        if (selectors.any { device.hasObject(it) }) return true
        device.waitForIdle()
        Thread.sleep(100)
    }
    return selectors.any { device.hasObject(it) }
}

/**
 * Toca na aba e espera a tela dela. Numa tela interna (detalhe, editor, lista aberta) a barra de abas
 * some: volta com o Voltar até a barra aparecer. Já na aba, não faz nada. Derruba se não chegar.
 *
 * Os marcadores são ITENS da lista (a busca de Tarefas, o progresso da Hoje): com a lista rolada eles
 * saem da tela, e tocar na aba já selecionada não volta ao topo. Por isso, antes de concluir que não
 * está na aba, rola a lista ao topo (NB-E7-A da revisão do Lince).
 */
private fun MacrobenchmarkScope.openTab(tab: Tab) {
    repeat(MAX_TAB_ATTEMPTS) {
        if (waitForAny(tab.markers, timeoutMs = 0)) return
        scrollToTop()
        if (waitForAny(tab.markers, timeoutMs = 0)) return
        // O rótulo da aba é o MAIS BAIXO com esse texto (a barra fica no rodapé): desde a T3 (v1.10.0) a
        // aba Tarefas tem a seção "Hoje" (Atrasadas, Hoje, Próximas), e o primeiro achado era ela.
        val label = device.findObjects(inApp().text(tab.label))
            .maxByOrNull { runCatching { it.visibleBounds.top }.getOrDefault(Int.MIN_VALUE) }
        if (label != null) {
            runCatching { label.click() }
        } else {
            pressBackInApp("openTab '${tab.label}'")
        }
        if (waitForAny(tab.markers)) return
    }
    fail("openTab: não chegou à aba '${tab.label}'")
}

/** Voltas no máximo até achar a aba (tela interna dentro de tela interna, painel aberto). */
private const val MAX_TAB_ATTEMPTS = 4

/** Espera a Hoje, a tela inicial (v1.8.0). Derruba se ela não abrir. */
fun MacrobenchmarkScope.waitForToday() {
    if (!waitForAny(Tab.TODAY.markers, STARTUP_TIMEOUT_MS)) fail("waitForToday: a Hoje não abriu")
}

/**
 * A lista principal da tela: a área rolável mais alta. As telas também têm faixas roláveis na
 * horizontal (a semana da Hoje, filtros), que não servem para procurar itens. Null quando o conteúdo
 * cabe na tela (o Compose só marca como rolável o que tem para onde rolar).
 */
private fun MacrobenchmarkScope.mainList(): UiObject2? =
    device.findObjects(inApp().scrollable(true))
        .maxByOrNull { runCatching { it.visibleBounds.height() }.getOrDefault(0) }
        ?.also { it.setGestureMargin(device.displayWidth / 5) }

/**
 * Rola a lista principal uma vez; true se a tela MUDOU (a lista andou).
 *
 * v1.11.0: não confia no "ainda rola" do UiObject2.scroll. Na T4 da v1.10.0 e na 1ª geração da v1.11.0
 * o editor de rotina ficou parado no meio (Dias...Aparência) com a jornada achando que rolava ou que a
 * lista tinha acabado: o título e o "Mais opções" nunca apareciam. Agora o critério é a tela: compara o
 * que está visível antes e depois; se o scroll da lista não mexeu em nada, tenta um arrasto de verdade
 * no meio da lista; se nem assim mudou, a lista acabou nessa direção. Sem lista rolável, false.
 */
private fun MacrobenchmarkScope.scrollMainList(direction: Direction, percent: Float): Boolean {
    val list = mainList() ?: return false
    val bounds = runCatching { list.visibleBounds }.getOrNull()
    val before = screenSignature()
    try {
        list.scroll(direction, percent)
    } catch (_: StaleObjectException) {
        // a lista recompôs no meio do gesto; a comparação abaixo diz se andou
    }
    device.waitForIdle()
    if (screenSignature() != before) return true
    if (bounds == null || bounds.height() < 4) return false
    // Arrasto no meio da lista, longe das bordas (barra de abas, FAB, barra do topo).
    val x = bounds.centerX()
    val upper = bounds.top + bounds.height() / 4
    val lower = bounds.bottom - bounds.height() / 4
    if (direction == Direction.DOWN) device.swipe(x, lower, x, upper, 20) else device.swipe(x, upper, x, lower, 20)
    device.waitForIdle()
    return screenSignature() != before
}

/** O que está visível no app: texto ou descrição de cada nó, com a altura dele na tela. */
private fun MacrobenchmarkScope.screenSignature(): List<String> =
    runCatching {
        device.findObjects(inApp()).mapNotNull { node ->
            runCatching {
                val label = node.text?.takeIf { it.isNotBlank() } ?: node.contentDescription?.takeIf { it.isNotBlank() }
                label?.let { "$it@${node.visibleBounds.top}" }
            }.getOrNull()
        }
    }.getOrDefault(emptyList())

/** Volta a lista principal ao topo (a busca anterior ou o estado salvo a deixa no meio). */
private fun MacrobenchmarkScope.scrollToTop() {
    repeat(MAX_SCROLLS) {
        if (!scrollMainList(Direction.UP, 1f)) return
    }
}

/** Passa a lista para baixo e para cima, se ela rola (opcional: lista curta não rola). */
private fun MacrobenchmarkScope.flingMainList() {
    val list = mainList() ?: return
    runCatching { list.fling(Direction.DOWN) }
    device.waitForIdle()
    runCatching { list.fling(Direction.UP) }
    device.waitForIdle()
}

/**
 * Procura um item pelo texto rolando a lista principal desde o topo. Com os dados de quem já usa
 * o app, o item de exemplo fica fora da tela; sem rolar, a jornada o criaria de novo a cada vez.
 * Devolve null se a lista acabou sem achar (ou a tela não tem lista). Busca OPCIONAL: quem depende
 * do item confere o retorno.
 */
private fun MacrobenchmarkScope.findInList(text: String): UiObject2? {
    val selector = inApp().text(text)
    scrollToTop()
    repeat(MAX_SCROLLS) {
        device.findObject(selector)?.let { found -> clearOfFab(found, selector)?.let { return it } }
        if (!scrollMainList(Direction.DOWN, 0.8f)) {
            return device.findObject(selector)?.let { clearOfFab(it, selector) }
        }
    }
    return device.findObject(selector)?.let { clearOfFab(it, selector) }
}

/**
 * Se o item achado está no rodapé (sob o botão flutuante), rola mais um pouco e o procura DE NOVO.
 * Não devolve o objeto de antes da rolagem: ele pode ter saído da tela ou ter sido recomposto
 * (objeto obsoleto, o toque cairia em outro lugar). Null se não o achou depois de rolar.
 */
private fun MacrobenchmarkScope.clearOfFab(found: UiObject2, selector: BySelector): UiObject2? {
    val bottom = runCatching { found.visibleBounds.bottom }.getOrNull() ?: return device.findObject(selector)
    if (bottom < device.displayHeight * SAFE_BOTTOM_FRACTION) return found
    scrollMainList(Direction.DOWN, 0.3f)
    return device.findObject(selector)
}

/**
 * Clica no item achado rolando a lista, buscando-o de novo se a lista recompor entre achar e
 * clicar (StaleObjectException, que derrubava a geração com muitas rotinas). False se não achou.
 */
private fun MacrobenchmarkScope.clickInList(text: String): Boolean {
    repeat(3) {
        val item = findInList(text) ?: return false
        try {
            item.click()
            return true
        } catch (_: StaleObjectException) {
            device.waitForIdle()
        }
    }
    return false
}

/**
 * Roda [action] sobre um objeto buscado de novo a cada tentativa: se a tela recompõe entre achar e
 * agir (StaleObjectException), espera assentar e busca outra vez. False se não achou ou não conseguiu.
 */
private fun MacrobenchmarkScope.actOnFresh(selector: BySelector, action: (UiObject2) -> Unit): Boolean {
    repeat(3) {
        val target = device.findObject(selector) ?: return false
        try {
            action(target)
            return true
        } catch (_: StaleObjectException) {
            device.waitForIdle()
        }
    }
    return false
}

/** O primeiro campo de texto da tela, painel ou diálogo aberto (o título, nos editores). */
private val FIRST_FIELD: BySelector = inApp().clazz("android.widget.EditText")

/**
 * Rola a lista principal para cima até o campo de texto APARECER (v1.11.0). Não confia no "ainda rola"
 * do UiAutomator: na T4 da v1.10.0, depois de abrir e recolher "Mais opções" no editor de rotina, o
 * scrollToTop parou no meio (Dias...Aparência), o título ficou fora da tela e a geração caiu em
 * "sem campo de texto". Aqui o critério é o próprio campo; sem ele depois de [MAX_SCROLLS] voltas,
 * quem chamou derruba alto.
 */
private fun MacrobenchmarkScope.bringFirstFieldIntoView() {
    if (device.wait(Until.hasObject(FIRST_FIELD), 1_000)) return
    repeat(MAX_SCROLLS) {
        scrollMainList(Direction.UP, 1f)
        if (device.hasObject(FIRST_FIELD)) return
    }
}

/** Escreve [text] no primeiro campo de texto da tela; derruba em [step] se não houver campo. */
private fun MacrobenchmarkScope.requireTypeInFirstField(text: String, step: String) {
    bringFirstFieldIntoView()
    requireShown(FIRST_FIELD, "$step: sem campo de texto")
    device.waitForIdle()
    if (!actOnFresh(FIRST_FIELD) { it.text = text }) fail("$step: o campo de texto não recebeu o texto")
    device.waitForIdle()
}

/**
 * Preenche o primeiro campo de texto do painel, diálogo ou editor aberto e toca em [confirm] ("Salvar"
 * no painel de nova tarefa e na nova lista; "Criar rotina" na rotina nova). O painel de nova tarefa
 * (v1.8.0, O-6) recompõe o campo enquanto entra e traz o campo à vista: o objeto achado podia ficar
 * obsoleto antes de receber o texto (derrubava a geração no emulador). Por isso espera assentar e
 * busca de novo a cada tentativa. Com o teclado aberto, fecha-o antes, para o botão de rodapé não
 * ficar atrás dele. Derruba em [step] se faltar o campo ou o botão, ou se a tela não fechar.
 */
private fun MacrobenchmarkScope.typeAndConfirm(text: String, step: String, confirm: String = "Salvar") {
    requireTypeInFirstField(text, step)
    hideKeyboard()
    requireClick(inApp().text(confirm), "$step: sem '$confirm'")
    // Espera o painel, o diálogo ou o editor fechar.
    if (!device.wait(Until.gone(inApp().text(confirm)), TIMEOUT_MS)) fail("$step: '$confirm' não fechou a tela")
}

/**
 * Salvar na hora (v1.9.0): no detalhe ou no editor aberto, regrava o primeiro campo (o título) com o
 * PRÓPRIO texto de exemplo, espera a gravação sair e volta até a tela de [backMarker]. O título não
 * muda, então o exemplo segue achável e nada duplica; o caminho da gravação (campo, fila, repositório)
 * roda do mesmo jeito.
 */
private fun MacrobenchmarkScope.editAndLeave(title: String, backMarker: BySelector, step: String) {
    requireTypeInFirstField(title, step)
    Thread.sleep(TEXT_DEBOUNCE_WAIT_MS)
    hideKeyboard()
    backTo(listOf(backMarker), "$step: o Voltar não saiu da tela")
}

/** Fecha o teclado, se aberto (o Voltar com ele aberto só o fecha; sem ele, sairia da tela). */
private fun MacrobenchmarkScope.hideKeyboard() {
    if (!isKeyboardShown()) return
    pressBackInApp("hideKeyboard")
    // Se o Voltar passou do teclado para a tela (editor com rascunho), volta a editar: o passo seguinte
    // é o do editor. Derruba se o diálogo não fechar.
    if (device.wait(Until.hasObject(DISCARD_DIALOG), 600)) {
        requireClick(inApp().text("Continuar editando"), "hideKeyboard: sem 'Continuar editando' no 'Descartar alterações?'")
        if (!device.wait(Until.gone(DISCARD_DIALOG), TIMEOUT_MS)) fail("hideKeyboard: o 'Descartar alterações?' não fechou")
    }
}

/**
 * Garante algumas tarefas para que a lista, o detalhe, a Hoje e o calendário tenham conteúdo, pelo
 * painel de nova tarefa (hospedado no topo da navegação desde a v1.8.0).
 */
fun MacrobenchmarkScope.ensureSampleTasks() {
    openTab(Tab.TASKS)
    SAMPLE_TASKS.forEach { title ->
        if (findInList(title) != null) return@forEach
        requireClick(TASKS_FAB, "ensureSampleTasks: sem o botão 'Nova tarefa'")
        typeAndConfirm(title, "ensureSampleTasks: criar '$title'")
        openTab(Tab.TASKS)
    }
}

/** Na aba Tarefas: rola a lista, filtra pela busca (que é item da lista) e limpa, abre um detalhe e volta. */
fun MacrobenchmarkScope.browseTasks() {
    openTab(Tab.TASKS)
    flingMainList()
    scrollToTop()
    requireClick(inApp().text("Buscar tarefas"), "browseTasks: sem a busca 'Buscar tarefas'")
    requireTypeInFirstField("Perfil", "browseTasks: busca")
    requireClick(inApp().desc("Limpar busca"), "browseTasks: sem 'Limpar busca'")
    device.waitForIdle()
    // Fecha o teclado sem sair da aba: depois do Limpar a dica volta e o foco continua no campo, então
    // a dica não diz nada do teclado (NB-E7-B). Voltar só com o teclado aberto; sem ele, o Voltar
    // sairia da aba.
    hideKeyboard()
    // ensureSampleTasks acabou de garantir a tarefa: não achá-la é falha, não caminho alternativo.
    if (!clickInList(SAMPLE_TASKS.first())) fail("browseTasks: sem a tarefa '${SAMPLE_TASKS.first()}' na lista")
    requireShown(inApp().text("Detalhes da tarefa"), "browseTasks: o detalhe da tarefa não abriu")
    // Detalhe sem "Salvar" (v1.9.0): edita o título (com o mesmo texto) e volta; a gravação é na hora.
    editAndLeave(SAMPLE_TASKS.first(), TASKS_FAB, "browseTasks: detalhe")
    openTab(Tab.TASKS)
}

/**
 * O teclado está na tela, pelo estado do serviço de entrada (o UiAutomator não o vê como objeto).
 * Na dúvida (dump sem o campo esperado), diz que não está, e a jornada não aperta Voltar.
 */
private fun MacrobenchmarkScope.isKeyboardShown(): Boolean {
    // T4 da v1.10.0: no emulador (API 37) o mIsInputViewShown=true fica ligado COM O TECLADO FECHADO, e
    // o Voltar "de fechar o teclado" caía no editor ("Descartar alterações?"). Só conta como aberto com a
    // janela do teclado VISÍVEL na tela, e o serviço de entrada dizendo que mostrou.
    val window = runCatching { device.executeShellCommand("dumpsys window InputMethod") }.getOrDefault("")
    if ("isVisible=true" !in window || "isOnScreen=true" !in window) return false
    val dump = runCatching { device.executeShellCommand("dumpsys input_method") }.getOrDefault("")
    return KEYBOARD_SHOWN_MARKERS.any { it in dump }
}

/** Como o dumpsys do input_method diz que o teclado está aberto, conforme a versão do Android. */
private val KEYBOARD_SHOWN_MARKERS = listOf("mInputShown=true", "isInputViewShown=true", "mIsInputViewShown=true")

/** O diálogo do editor de rotina ao sair com alteração não gravada. */
private val DISCARD_DIALOG: BySelector = inApp().text("Descartar alterações?")

/** A faixa da semana da Hoje: a área rolável mais baixa (a lista principal é a mais alta). */
private fun MacrobenchmarkScope.weekStrip(): UiObject2? =
    device.findObjects(inApp().scrollable(true))
        .filter { runCatching { it.visibleBounds.width() > it.visibleBounds.height() }.getOrDefault(false) }
        .minByOrNull { runCatching { it.visibleBounds.height() }.getOrDefault(Int.MAX_VALUE) }
        ?.takeIf { it != mainList() }

/**
 * Na Hoje: rola a linha do tempo e as seções e troca de semana pela faixa (ida e volta). A rolagem e
 * a faixa são opcionais: um dia curto não rola, e a Hoje vazia não mostra a faixa.
 */
fun MacrobenchmarkScope.browseToday() {
    openTab(Tab.TODAY)
    flingMainList()
    // A faixa rola junto com a lista (E3): no topo ela está visível.
    scrollToTop()
    weekStrip()?.let { strip ->
        val bounds = runCatching { strip.visibleBounds }.getOrNull() ?: return@let
        val y = bounds.centerY()
        device.swipe(bounds.right - bounds.width() / 8, y, bounds.left + bounds.width() / 8, y, 20)
        device.waitForIdle()
        device.swipe(bounds.left + bounds.width() / 8, y, bounds.right - bounds.width() / 8, y, 20)
        device.waitForIdle()
    }
    openTab(Tab.TODAY)
}

/**
 * "Todas as rotinas", pelo menu da Hoje, e o editor de rotina nos DOIS modos, com os dados que o
 * aparelho tiver (sem pm clear; a rotina de exemplo pode ou não existir):
 * - CRIAÇÃO: abre "Nova rotina". Sem a rotina de exemplo, digita o título e cria pelo "Criar rotina"
 *   (o editor fecha e volta à lista); com ela, troca o Tipo para Exercício e de volta para Nenhum
 *   (v1.10.0, 16.10.5: compõe a seção Exercícios com "Dos salvos") e sai pelo Voltar sem criar, para
 *   não duplicar a cada iteração. O rascunho volta a ser o da abertura, então sai sem "Descartar?".
 * - EDIÇÃO: abre a rotina de exemplo (garantida acima), abre e recolhe "Mais opções", regrava o título
 *   com o mesmo texto e volta.
 * O bloco vale todos os dias, então aparece também na linha do tempo da Hoje.
 */
fun MacrobenchmarkScope.browseRoutines() {
    openTab(Tab.TODAY)
    openAllRoutines()

    // CRIAÇÃO
    val sampleExists = findInList(SAMPLE_ROUTINE) != null
    requireClick(ALL_ROUTINES_MARKER, "browseRoutines: sem o botão 'Nova rotina' em 'Todas as rotinas'")
    // Marcador do editor novo: o "Criar rotina" (rodapé ou barra do topo); o título "Nova rotina" é
    // também o texto do FAB da lista.
    requireShown(inApp().text("Criar rotina"), "browseRoutines: o editor de rotina nova não abriu")
    if (sampleExists) {
        hideKeyboard()
        toggleKindToExerciseAndBack()
        backTo(listOf(ALL_ROUTINES_MARKER), "browseRoutines: o Voltar do editor novo não voltou a 'Todas as rotinas'")
    } else {
        typeAndConfirm(SAMPLE_ROUTINE, "browseRoutines: criar '$SAMPLE_ROUTINE'", confirm = "Criar rotina")
        requireShown(ALL_ROUTINES_MARKER, "browseRoutines: 'Criar rotina' não voltou a 'Todas as rotinas'")
    }

    // EDIÇÃO
    if (!clickInList(SAMPLE_ROUTINE)) fail("browseRoutines: sem a rotina '$SAMPLE_ROUTINE' na lista")
    requireShown(inApp().text("Editar rotina"), "browseRoutines: o editor da rotina não abriu")
    toggleMoreOptions()
    // O título é o primeiro campo, no topo; o requireTypeInFirstField ainda rola até ele aparecer.
    scrollToTop()
    editAndLeave(SAMPLE_ROUTINE, ALL_ROUTINES_MARKER, "browseRoutines: editor")

    backTo(Tab.TODAY.markers, "browseRoutines: o Voltar de 'Todas as rotinas' não voltou à Hoje")
    openTab(Tab.TODAY)
}

/**
 * No editor de rotina NOVA (v1.10.0, 16.10.5): toca em "Exercício" na seção Tipo, espera a seção
 * Exercícios ("Dos salvos"), e volta ao "Nenhum" da abertura, sem deixar mudança no rascunho. Termina
 * com a lista de volta ao topo.
 */
private fun MacrobenchmarkScope.toggleKindToExerciseAndBack() {
    val step = "browseRoutines: Tipo no editor novo"
    findInList("Exercício") ?: fail("$step: sem a opção 'Exercício'")
    if (!actOnFresh(inApp().text("Exercício")) { it.click() }) fail("$step: não tocou em 'Exercício'")
    device.waitForIdle()
    findInList("Dos salvos") ?: fail("$step: o tipo Exercício não mostrou a seção Exercícios")
    // O painel dos exercícios salvos (v1.10.0, T2): abre e fecha pelo Voltar, sem aplicar nada.
    if (!actOnFresh(inApp().text("Dos salvos")) { it.click() }) fail("$step: não tocou em 'Dos salvos'")
    requireShown(inApp().text("Exercícios salvos"), "$step: o painel 'Exercícios salvos' não abriu")
    pressBackInApp("$step: fechar o painel dos salvos")
    if (!device.wait(Until.gone(inApp().text("Exercícios salvos")), TIMEOUT_MS)) fail("$step: o painel dos salvos não fechou")
    findInList("Nenhum") ?: fail("$step: sem a opção 'Nenhum'")
    if (!actOnFresh(inApp().text("Nenhum")) { it.click() }) fail("$step: não tocou em 'Nenhum'")
    device.waitForIdle()
    scrollToTop()
}

/**
 * Da Hoje a "Todas as rotinas" pelo menu "Mais opções" (a DESCRIÇÃO do botão da barra). Se o toque
 * cair numa recomposição e o menu não abrir, tenta mais uma vez.
 */
private fun MacrobenchmarkScope.openAllRoutines() {
    val item = inApp().text("Todas as rotinas")
    var menuOpen = false
    for (attempt in 1..2) {
        requireClick(inApp().desc("Mais opções"), "browseRoutines: sem o menu 'Mais opções' na Hoje")
        menuOpen = device.wait(Until.hasObject(item), TIMEOUT_MS)
        if (menuOpen) break
    }
    if (!menuOpen) fail("browseRoutines: o menu da Hoje não mostrou 'Todas as rotinas'")
    requireClick(item, "browseRoutines: sem 'Todas as rotinas' no menu")
    requireShown(ALL_ROUTINES_MARKER, "browseRoutines: 'Todas as rotinas' não abriu")
}

/**
 * No editor de rotina: "Mais opções" começa recolhido (v1.9.0; abre já aberto se a rotina tem vigência
 * ou observações). Rola até o cabeçalho da seção (o TEXTO; o menu da barra usa a mesma frase como
 * descrição, então não se confundem), toca duas vezes, abrindo e recolhendo (ou o contrário), sem
 * mudar o estado de antes. Termina com a lista de volta ao topo (o título).
 */
private fun MacrobenchmarkScope.toggleMoreOptions() {
    val header = inApp().text("Mais opções")
    findInList("Mais opções") ?: fail("browseRoutines: sem a seção 'Mais opções' no editor")
    repeat(2) {
        if (!actOnFresh(header) { it.click() }) fail("browseRoutines: não tocou em 'Mais opções'")
        device.waitForIdle()
    }
    scrollToTop()
}

/**
 * A lista de compras é da tarefa (T3, v1.10.0: sem a aba Listas). Abre a segunda tarefa de exemplo,
 * cria a lista dela pelo "Adicionar lista" só se o cartão ainda não existe (rodar de novo não cria
 * outra: o app recusa a segunda lista, A1), abre a lista pelo cartão e volta ao detalhe e à aba
 * Tarefas. Perfila o cartão da lista no detalhe e a tela de uso da lista. Não adiciona itens.
 */
fun MacrobenchmarkScope.browseLists() {
    val task = SAMPLE_TASKS[1]
    openTab(Tab.TASKS)
    if (!clickInList(task)) fail("browseLists: sem a tarefa '$task' na lista")
    requireShown(TASK_DETAIL_MARKER, "browseLists: o detalhe da tarefa não abriu")
    findInList("Lista de compras") ?: fail("browseLists: o detalhe não mostrou a seção 'Lista de compras'")
    if (findListCard() == null) {
        findInList("Adicionar lista") ?: fail("browseLists: sem o cartão da lista e sem 'Adicionar lista'")
        if (!actOnFresh(inApp().text("Adicionar lista")) { it.click() }) fail("browseLists: não tocou em 'Adicionar lista'")
        device.waitForIdle()
        if (!waitForAny(LIST_CARD_MARKERS)) fail("browseLists: 'Adicionar lista' não mostrou o cartão")
    }
    findListCard() ?: fail("browseLists: o cartão da lista não está na tela")
    val card = LIST_CARD_MARKERS.firstOrNull { device.hasObject(it) } ?: fail("browseLists: o cartão da lista sumiu")
    if (!actOnFresh(card) { it.click() }) fail("browseLists: não tocou no cartão da lista")
    // Tela da lista (v1.7.0): o campo de adição rápida no rodapé, com a dica "Adicionar item".
    requireShown(inApp().text("Adicionar item"), "browseLists: a tela da lista não abriu")
    backTo(listOf(TASK_DETAIL_MARKER), "browseLists: o Voltar da lista não voltou ao detalhe")
    backTo(Tab.TASKS.markers, "browseLists: o Voltar do detalhe não voltou à aba Tarefas")
    openTab(Tab.TASKS)
}

/** O cartão da lista no detalhe, rolando até ele (vazio pelo texto; com itens, pelo progresso). */
private fun MacrobenchmarkScope.findListCard(): UiObject2? =
    findInList("Lista vazia") ?: device.findObject(LIST_CARD_MARKERS[1])

/**
 * Aba Treino (v1.13.0, ADR-0005 14.6: "perfil com a jornada do modo treino refeita"). A jornada CRIA e APAGA
 * os próprios dados ([WORKOUT_ROUTINE]), sem depender do que o aparelho tiver:
 * 1. descarta um treino em andamento e apaga um [WORKOUT_ROUTINE] que uma volta que caiu tenha deixado;
 * 2. cria o treino em "Todas as rotinas" (tipo Exercício, dois exercícios com guia, peso e descanso), passando
 *    pela linha "Guia ilustrado" do diálogo do exercício e pela lista de guias com a busca (sem escolher);
 * 3. na tela do treino, abre o guia completo pelo exercício, rola e fecha; inicia;
 * 4. na página 1: toca duas vezes no cartão do guia (passos 2 e 3), menos e mais nas repetições e no peso
 *    (o ajuste vai ao banco), "Editar pesos" e Cancelar, "Como fazer" (guia completo) e fecha;
 * 5. marca a série 1 (descanso), "Próximo" (página 2), "Anterior", "Pular";
 * 6. descarta o treino pelo menu e apaga a rotina pelo editor. Nada fica: nem treino, nem rotina, nem alarme.
 */
fun MacrobenchmarkScope.browseWorkout() {
    val step = "browseWorkout"
    openTab(Tab.WORKOUT)
    if (device.hasObject(inApp().text("Continuar"))) {
        requireClick(inApp().text("Descartar treino"), "$step: sem 'Descartar treino' no treino em andamento")
        confirmWorkoutDiscard(step)
        openTab(Tab.WORKOUT)
    }
    if (findInList(WORKOUT_ROUTINE) != null) {
        // Sobra de uma volta que caiu no meio: apaga antes de criar de novo.
        deleteWorkoutRoutine("$step: apagar a sobra")
    }
    createWorkoutRoutine("$step: criar '$WORKOUT_ROUTINE'")

    openTab(Tab.WORKOUT)
    if (!clickInList(WORKOUT_ROUTINE)) fail("$step: sem o treino '$WORKOUT_ROUTINE' na aba Treino")
    // O guia completo na tela do treino, antes de iniciar (o toque no exercício).
    requireClick(inApp().text(WORKOUT_EXERCISE), "$step: sem o exercício '$WORKOUT_EXERCISE' na tela do treino")
    browseFullGuide("$step: guia da tela do treino")

    val firstSet = inApp().descStartsWith("$WORKOUT_EXERCISE, série 1 de")
    startWorkout(firstSet, step)

    // Página 1: o cartão do guia (dois toques: passos 2 e 3).
    repeat(2) { tapGuideCard("$step: cartão do guia") }
    // Menos e mais nas repetições e no peso: o ajuste da série por fazer vai ao banco.
    for (label in listOf("Aumentar repetições", "Diminuir repetições", "Aumentar peso", "Diminuir peso")) {
        requireClick(inApp().desc("$label da série 1"), "$step: sem '$label da série 1'")
        device.waitForIdle()
    }
    // "Editar pesos": abre o diálogo e cancela (nada gravado).
    findInList("Editar pesos") ?: fail("$step: sem 'Editar pesos' na página")
    if (!actOnFresh(inApp().text("Editar pesos")) { it.click() }) fail("$step: não tocou em 'Editar pesos'")
    requireShown(inApp().text("Pesos de $WORKOUT_EXERCISE"), "$step: o diálogo 'Editar pesos' não abriu")
    requireClick(inApp().text("Cancelar"), "$step: sem 'Cancelar' no 'Editar pesos'")
    if (!device.wait(Until.gone(inApp().text("Pesos de $WORKOUT_EXERCISE")), TIMEOUT_MS)) fail("$step: o 'Editar pesos' não fechou")
    // "Como fazer": o guia completo a partir da página.
    findInList("Como fazer") ?: fail("$step: sem 'Como fazer' no cartão")
    if (!actOnFresh(inApp().text("Como fazer")) { it.click() }) fail("$step: não tocou em 'Como fazer'")
    browseFullGuide("$step: guia do 'Como fazer'")

    // Marca a série 1 (abre o descanso), vai à página 2 e volta, e pula o descanso.
    if (!device.wait(Until.hasObject(firstSet), TIMEOUT_MS)) scrollMainList(Direction.DOWN, 0.5f)
    if (!actOnFresh(firstSet) { it.click() }) fail("$step: não tocou na 1a série")
    requireShown(REST_SKIP, "$step: marcar a série não abriu o descanso")
    requireClick(inApp().text("Próximo"), "$step: sem 'Próximo'")
    requireShown(inApp().descStartsWith("$WORKOUT_EXERCISE_2, série 1 de"), "$step: 'Próximo' não levou à página de '$WORKOUT_EXERCISE_2'")
    requireClick(inApp().text("Anterior"), "$step: sem 'Anterior'")
    requireShown(firstSet, "$step: 'Anterior' não voltou à página de '$WORKOUT_EXERCISE'")
    requireClick(REST_SKIP, "$step: sem 'Pular' no descanso")
    device.waitForIdle()

    requireClick(inApp().desc("Mais opções"), "$step: sem o menu do modo treino")
    requireClick(inApp().text("Descartar treino"), "$step: sem 'Descartar treino' no menu")
    confirmWorkoutDiscard(step)
    backTo(Tab.WORKOUT.markers, "$step: o Voltar do modo treino não voltou à aba Treino")
    deleteWorkoutRoutine("$step: apagar '$WORKOUT_ROUTINE'")
    openTab(Tab.TODAY)
}

/**
 * Cria [WORKOUT_ROUTINE] em "Todas as rotinas": título, tipo Exercício e os dois exercícios ([addExercise]);
 * o primeiro passa também pela lista de guias. Termina na Hoje.
 */
private fun MacrobenchmarkScope.createWorkoutRoutine(step: String) {
    openTab(Tab.TODAY)
    openAllRoutines()
    requireClick(ALL_ROUTINES_MARKER, "$step: sem o botão 'Nova rotina' em 'Todas as rotinas'")
    requireShown(inApp().text("Criar rotina"), "$step: o editor de rotina nova não abriu")
    requireTypeInFirstField(WORKOUT_ROUTINE, step)
    hideKeyboard()
    findInList("Exercício") ?: fail("$step: sem a opção 'Exercício' no Tipo")
    if (!actOnFresh(inApp().text("Exercício")) { it.click() }) fail("$step: não tocou em 'Exercício'")
    device.waitForIdle()
    addExercise(WORKOUT_EXERCISE, browsePicker = true, step = step)
    addExercise(WORKOUT_EXERCISE_2, browsePicker = false, step = step)
    hideKeyboard()
    requireClick(inApp().text("Criar rotina"), "$step: sem 'Criar rotina'")
    requireShown(ALL_ROUTINES_MARKER, "$step: 'Criar rotina' não voltou a 'Todas as rotinas'")
    backTo(Tab.TODAY.markers, "$step: o Voltar de 'Todas as rotinas' não voltou à Hoje")
}

/**
 * No editor, "Adicionar exercício": o nome, o peso e o descanso pelos rótulos dos campos; com [browsePicker],
 * abre a linha "Guia ilustrado", busca na lista e volta sem escolher (o guia fica o automático). Salva.
 */
private fun MacrobenchmarkScope.addExercise(name: String, browsePicker: Boolean, step: String) {
    findInList("Adicionar exercício") ?: fail("$step: sem 'Adicionar exercício'")
    if (!actOnFresh(inApp().text("Adicionar exercício")) { it.click() }) fail("$step: não tocou em 'Adicionar exercício'")
    requireShown(EXERCISE_DIALOG, "$step: o diálogo do exercício não abriu")
    typeInLabeledField("Exercício", name, step)
    typeInLabeledField("Carga (opcional)", WORKOUT_LOAD, step)
    typeInLabeledField("Descanso em segundos (opcional)", WORKOUT_REST_SECONDS, step)
    if (browsePicker) {
        val search = inApp().text("Buscar exercício")
        requireClick(inApp().descStartsWith("Guia ilustrado,"), "$step: sem a linha 'Guia ilustrado'")
        requireShown(search, "$step: a lista de guias não abriu")
        typeInLabeledField("Buscar exercício", "rosca", step)
        // Volta sem escolher: o primeiro Voltar pode só fechar o teclado.
        repeat(2) {
            if (device.hasObject(search)) {
                pressBackInApp("$step: sair da lista de guias")
                device.wait(Until.gone(search), 1_000)
            }
        }
        if (device.hasObject(search)) fail("$step: a lista de guias não fechou")
        requireShown(EXERCISE_DIALOG, "$step: o Voltar da lista de guias fechou o diálogo do exercício")
    }
    hideKeyboard()
    requireClick(inApp().text("Salvar"), "$step: sem 'Salvar' no diálogo do exercício")
    if (!device.wait(Until.gone(EXERCISE_DIALOG), TIMEOUT_MS)) fail("$step: o diálogo do exercício não fechou")
}

/**
 * Escreve [text] no campo de texto com o rótulo [label]: o campo é o EditText que contém o rótulo (o mesmo texto
 * pode estar fora de um campo, como a opção "Exercício" do Tipo atrás do diálogo).
 */
private fun MacrobenchmarkScope.typeInLabeledField(label: String, text: String, step: String) {
    requireShown(inApp().text(label), "$step: sem o campo '$label'")
    repeat(3) {
        val field = labeledField(label) ?: fail("$step: o rótulo '$label' não está dentro de um campo")
        try {
            field.text = text
            device.waitForIdle()
            return
        } catch (_: StaleObjectException) {
            device.waitForIdle()
        }
    }
    fail("$step: o campo '$label' não recebeu o texto")
}

/** O EditText cujo retângulo contém o rótulo [label]; null se nenhum contém. */
private fun MacrobenchmarkScope.labeledField(label: String): UiObject2? {
    val fields = device.findObjects(FIRST_FIELD)
    for (labelNode in device.findObjects(inApp().text(label))) {
        val center = runCatching { labelNode.visibleCenter }.getOrNull() ?: continue
        fields.firstOrNull { f -> runCatching { f.visibleBounds.contains(center.x, center.y) }.getOrDefault(false) }
            ?.let { return it }
    }
    return null
}

/** O guia completo aberto: espera o passo 1, rola a lista e fecha pelo "Fechar". */
private fun MacrobenchmarkScope.browseFullGuide(step: String) {
    requireShown(FULL_GUIDE, "$step: o guia completo não abriu")
    flingMainList()
    requireClick(inApp().desc("Fechar"), "$step: sem 'Fechar' no guia completo")
    if (!device.wait(Until.gone(FULL_GUIDE), TIMEOUT_MS)) fail("$step: o guia completo não fechou")
}

/**
 * Toca no cartão do guia (a figura): a área tem a semântica limpa (um item só, com "Próximo passo"), então o
 * toque é pela posição, entre o resumo do exercício ("3 séries de ...") e o botão "Como fazer".
 */
private fun MacrobenchmarkScope.tapGuideCard(step: String) {
    requireShown(inApp().text("Como fazer"), "$step: sem o cartão do guia")
    val how = device.findObject(inApp().text("Como fazer"))?.let { runCatching { it.visibleBounds }.getOrNull() }
        ?: fail("$step: o cartão sumiu")
    val summary = device.findObject(inApp().textContains("séries de"))?.let { runCatching { it.visibleBounds }.getOrNull() }
    val top = summary?.bottom ?: (how.top - device.displayHeight / 4)
    device.click(device.displayWidth / 2, (top + how.top) / 2)
    device.waitForIdle()
}

/**
 * Apaga [WORKOUT_ROUTINE] pelo editor (da tela do treino, "Editar rotina"; no editor, o menu → "Excluir rotina")
 * e confere que saiu da aba Treino.
 */
private fun MacrobenchmarkScope.deleteWorkoutRoutine(step: String) {
    openTab(Tab.WORKOUT)
    if (!clickInList(WORKOUT_ROUTINE)) fail("$step: sem '$WORKOUT_ROUTINE' na aba Treino")
    requireShown(inApp().text("Iniciar treino"), "$step: a tela do treino não abriu")
    if (device.wait(Until.hasObject(inApp().desc("Editar rotina")), 1_000)) {
        requireClick(inApp().desc("Editar rotina"), "$step: sem 'Editar rotina'")
    } else {
        requireClick(inApp().desc("Mais opções"), "$step: sem o menu da tela do treino")
        requireClick(inApp().text("Editar rotina"), "$step: sem 'Editar rotina' no menu")
    }
    requireShown(inApp().text("Editar rotina"), "$step: o editor da rotina não abriu")
    requireClick(inApp().desc("Mais opções"), "$step: sem o menu do editor")
    requireClick(inApp().text("Excluir rotina"), "$step: sem 'Excluir rotina' no menu")
    device.wait(Until.gone(inApp().text("Excluir rotina")), TIMEOUT_MS)
    backTo(Tab.WORKOUT.markers, "$step: depois de excluir, não voltou à aba Treino")
    openTab(Tab.WORKOUT)
    if (findInList(WORKOUT_ROUTINE) != null) fail("$step: '$WORKOUT_ROUTINE' continua na aba Treino")
}

/**
 * "Iniciar treino" até o modo treino mostrar [firstSet] (correção da 1a geração da W5: o toque não abriu
 * o modo treino em 5 s, com a tela do treino ainda na frente). Espera o botão HABILITADO (ele fica
 * desabilitado enquanto um início está em curso), dá ao modo treino o tempo da abertura a frio e toca
 * de novo uma vez se ele não abriu. Se aparecer a pergunta de outro treino em andamento, descarta o
 * atual e inicia (o anterior era de uma volta que caiu).
 */
private fun MacrobenchmarkScope.startWorkout(firstSet: BySelector, step: String) {
    val start = inApp().text("Iniciar treino")
    val discardOther = inApp().text("Descartar o atual e iniciar")
    val finishOther = inApp().text("Concluir o atual e iniciar")
    repeat(2) { attempt ->
        if (!device.wait(Until.hasObject(start.enabled(true)), STARTUP_TIMEOUT_MS)) {
            fail("$step: a tela do treino não mostrou 'Iniciar treino' habilitado (tentativa ${attempt + 1})")
        }
        if (!actOnFresh(inApp().text("Iniciar treino").enabled(true)) { it.click() }) fail("$step: não tocou em 'Iniciar treino'")
        if (waitForAny(listOf(firstSet, discardOther, finishOther), STARTUP_TIMEOUT_MS)) {
            if (device.hasObject(firstSet)) return
            val choice = if (device.hasObject(discardOther)) discardOther else finishOther
            requireClick(choice, "$step: não respondeu à pergunta do treino em andamento")
            if (device.wait(Until.hasObject(firstSet), STARTUP_TIMEOUT_MS)) return
        }
    }
    fail("$step: o modo treino não mostrou a 1a série de '$WORKOUT_EXERCISE' depois de duas tentativas")
}

/**
 * Confirma o diálogo "Descartar o treino?". O botão de confirmar tem o MESMO texto do botão que abriu o
 * diálogo no cartão da aba: vale o mais baixo (o diálogo fica no meio, o cartão no topo).
 */
private fun MacrobenchmarkScope.confirmWorkoutDiscard(step: String) {
    requireShown(DISCARD_WORKOUT_DIALOG, "$step: o diálogo de descartar não abriu")
    val confirm = device.findObjects(inApp().text("Descartar treino"))
        .maxByOrNull { runCatching { it.visibleBounds.top }.getOrDefault(Int.MIN_VALUE) }
        ?: fail("$step: sem o botão de confirmar o descarte")
    runCatching { confirm.click() }.onFailure { fail("$step: não tocou no confirmar do descarte") }
    if (!device.wait(Until.gone(DISCARD_WORKOUT_DIALOG), TIMEOUT_MS)) fail("$step: o diálogo de descartar não fechou")
}

/** Abre o calendário e troca de mês para frente e para trás. */
fun MacrobenchmarkScope.browseCalendar() {
    openTab(Tab.CALENDAR)
    repeat(2) {
        requireClick(inApp().desc("Próximo mês"), "browseCalendar: sem 'Próximo mês'")
        device.waitForIdle()
    }
    repeat(2) {
        requireClick(inApp().desc("Mês anterior"), "browseCalendar: sem 'Mês anterior'")
        device.waitForIdle()
    }
}

/** Abre as configurações pela Hoje e volta. */
fun MacrobenchmarkScope.browseSettings() {
    openTab(Tab.TODAY)
    requireClick(inApp().desc("Configurações"), "browseSettings: sem o botão 'Configurações' na Hoje")
    // O título da tela (TEXTO; na Hoje é só a descrição do ícone) ou a primeira seção.
    if (!waitForAny(listOf(inApp().text("Configurações"), inApp().text("Resumo diário")))) fail("browseSettings: as configurações não abriram")
    backTo(Tab.TODAY.markers, "browseSettings: o Voltar não voltou à Hoje")
    openTab(Tab.TODAY)
}
