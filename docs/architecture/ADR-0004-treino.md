# ADR-0004 — Treino: aba, modo treino, descanso e guia do exercício

- **Status:** aceito (2026-11-30; o usuário confirmou as recomendações P53 a P64)
- **Autor:** Esquadro (arquiteto)
- **Base:** `main` em 1f59736 (v1.10.0), Room 12, backup `schemaVersion` 7
- **Entrega:** v1.12.0, branch `feat/treino-v1.12.0`, depois da v1.11.0 (ADR-0002, seção 17)

## 1. Contexto

Desde a v1.10.0 a rotina tem tipo, e a do tipo Exercício tem a lista de exercícios dela (nome,
séries, repetições, carga, descanso). Há também os exercícios salvos, para reutilizar. Tudo isso
só é visto e editado dentro do editor de rotina; não há nada para a hora de treinar.

Pedido do usuário: uma aba Treino com os exercícios criados; ao escolher, um modo treino em que
ele marca o que concluiu, com um temporizador do descanso a cada marcação; e, se possível, um
mini guia de como fazer o exercício.

## 2. Decisão

1. **A aba Treino lista treinos**, não exercícios soltos. Um treino é uma rotina do tipo
   Exercício com os exercícios dela. Nenhuma entidade nova para "treino": é a rotina que já
   existe. A aba também dá acesso aos exercícios salvos.
2. **Modo treino** é uma tela sobre a aba, para um treino por vez, com uma caixa por série.
   Marcar uma série inicia o descanso daquele exercício.
3. **O descanso não usa serviço em primeiro plano.** Com o app na tela, o temporizador é da
   própria tela, que fica ligada. Com o app fora da tela, o fim do descanso é um alarme, pelo
   mesmo mecanismo dos lembretes. O aviso é uma notificação num canal próprio.
4. **O guia é um texto do usuário** por exercício. Sem catálogo, sem imagem, sem rede.
5. **O treino é gravado**: sessão e séries feitas, para retomar depois de o processo morrer e
   para o histórico.

### 2.1 Decisões do usuário (2026-11-30)

| # | Decisão |
|---|---------|
| P53 | A aba lista os treinos (rotinas do tipo Exercício); selecionar um mostra os exercícios e "Iniciar treino" |
| P54 | Os exercícios salvos são acessados também pela aba Treino (ver, editar, escrever o guia) |
| P55 | Iniciar treino em qualquer dia e hora |
| P56 | Uma caixa por série, só marcar; não se digita o que foi feito de verdade (revista na v1.13.0: repetições e peso por série, ADR-0005, seção 14) |
| P57 | Descanso é o cadastrado no exercício; sem descanso cadastrado, sem temporizador; "Pular" e "+30 s" |
| P58 | Fim do descanso com som e vibração por canal de notificação novo; tela ligada durante o treino |
| P59 | Concluir o treino conclui a rotina de hoje, quando ela ocorre hoje, com Desfazer |
| P60 | Com o app fora da tela o aviso vem por alarme; o ícone de despertador aparece enquanto o descanso corre |
| P61 | Guia = texto do usuário por exercício ("Como fazer"), sem imagens nem catálogo |
| P62 | Todo treino feito é gravado; a aba mostra só o último; tela de histórico e gráficos ficam para depois |
| P63 | Treino interrompido fica em andamento até concluir ou descartar; um treino por vez |
| P64 | v1.11.0 repetidas, v1.12.0 Treino, v1.13.0 adaptativo, calendário, busca e target 36 (depois renumerado: a v1.13.0 é o guia ilustrado, ADR-0005, e esses itens são da v1.14.0) |

## 3. Regras de produto

- **Aba:** quarta aba, "Treino", depois de Calendário. Lista os treinos (os de hoje primeiro),
  cada um com a quantidade de exercícios e o último treino feito. Se há um treino em andamento,
  ele aparece no topo com "Continuar".
- **Iniciar** é permitido em qualquer dia e hora, não só quando a rotina ocorre.
- **Um treino por vez.** Iniciar outro com um em andamento pergunta se encerra o atual.
- **Série:** uma caixa por série. Os exercícios podem ser feitos em qualquer ordem; dentro de um
  exercício as séries são marcadas em ordem. Marcar grava a série com o que estava cadastrado
  (repetições e carga). Desmarcar só a última série feita do exercício; se o descanso em curso
  veio dela, é cancelado.
- **Descanso:** o cadastrado no exercício. Sem descanso cadastrado, não há temporizador. Durante
  o descanso: tempo restante, "+30 s" e "Pular". Marcar outra série troca o descanso em curso
  pelo novo. A série que completa o treino inteiro não inicia descanso.
- **Fim do descanso:** som e vibração pelo canal de notificação "Descanso do treino", que o
  usuário regula no sistema. Sem permissão de notificação, só o aviso na tela.
- **Tela ligada** enquanto o modo treino está aberto.
- **Concluir treino:** grava o fim da sessão. Se a rotina ocorre hoje e ainda não está concluída,
  é concluída junto, pelo mesmo caminho da Hoje, com o Desfazer de sempre. Sem nenhuma série
  feita não há o que concluir: só descartar.
- **Treino interrompido:** continua "em andamento" até ser concluído ou descartado. O descanso
  que venceu com o app fechado não é reexibido ao voltar.
- **Guia:** campo "Como fazer", texto livre, no exercício da rotina e no exercício salvo. Aplicar
  um salvo copia o guia junto. No modo treino, um toque no exercício abre o guia.

## 4. Desenho

### 4.1 Dados: banco 12 para 13

Nenhuma tabela recriada; a migração só acrescenta. Os nomes de tabela e coluna abaixo são os
**finais**, confirmados na revisão da W1 (5.1.1).

- `exercise_item.guide` e `saved_exercise.guide`: `TEXT NOT NULL DEFAULT ''`.
  `ExerciseFields` ganha `guide` (padrão vazio, aparado no `normalized()`), e é por ele que o
  guia passa do salvo para o exercício da rotina e de volta.
- **`workout_session`**: `id`, `routineId`, `routineName` (cópia), `startedAt`, `finishedAt`
  (nulo enquanto em andamento), `restExerciseId` e `restEndsAt` (nulos quando não há descanso em
  curso). Índice por `routineId`.
- **`workout_set`**: `id`, `sessionId`, `exerciseId`, `setNumber` (a partir de 1), `doneAt`,
  `exerciseName`, `reps`, `load` (cópias). Índice **único** em (`sessionId`, `exerciseId`,
  `setNumber`); a inserção ignora o conflito, e é isso que torna o toque duplo inofensivo.
- As cópias existem para o histórico não mudar quando a rotina ou o exercício for editado ou
  apagado.
- Sem chave estrangeira, como o resto do banco. Sessão de rotina apagada continua no histórico.
  Descartar uma sessão apaga a sessão e as séries dela, numa transação.
- "Só uma sessão em andamento" é garantido pelo repositório, sob a trava; o Room não declara
  índice parcial.

**Backup versão 8:** leva guias, sessões e séries. Backup da versão 7 ou anterior restaura sem
sessões e com guias vazios. A v1.10.0 e a v1.11.0 recusam o backup 8, como a v1.9.1 recusa o 7.
Sessão em andamento no backup: com séries, é restaurada como encerrada no instante da última
série e sem descanso em curso; sem séries, não é restaurada. Nenhuma sessão restaurada traz
descanso em curso. Arquivo adulterado: série sem sessão ou com número menor que 1 não entra, e
série repetida é ignorada pelo índice único. A regra é uma função pura (`domain/WorkoutRestore`).

### 4.2 Camadas

- `domain/`: a regra do treino, pura. Dado o treino (exercícios com séries e descanso) e as
  séries feitas: quantas faltam por exercício, qual é a próxima série de um exercício, qual pode
  ser desmarcada, se o treino acabou, se uma marcação inicia descanso. E a conta do descanso:
  instante de fim, quanto resta num instante (nunca negativo), "+30 s". Testável na JVM; o
  instante entra como parâmetro.
- `data/repository/WorkoutRepository`: iniciar, marcar e desmarcar série, pular e estender o
  descanso, concluir, desfazer a conclusão, descartar; observar a sessão em andamento e o último
  treino de cada rotina. Uma trava própria; cada operação numa transação.
  - Concluir chama `RoutineRepository.complete`, e desfazer chama `uncomplete` só se a conclusão
    foi gravada por este concluir (o retorno do `complete` já diz). Não repete a regra dele nem a
    de "ocorre hoje", que é do `RoutineSchedule`.
  - Ordem das travas: a do treino por fora, a das rotinas por dentro. O `RoutineRepository` não
    conhece o treino.
- `ui/workout/`: a aba, o treino (lista de exercícios com "Iniciar") e o modo treino. A tela não
  guarda cópia da sessão; mostra o banco.
- `reminder/`: o alarme e o receiver do fim do descanso, no padrão dos que já existem.
- Tempo: só pelo relógio único do app (ADR-0002, 16.3). O instante de fim do descanso é gravado;
  a tela mostra o que falta até ele. Não se conta segundo a segundo em variável.

### 4.3 Descanso com o app fora da tela

- Ao sair da tela com descanso em curso, agenda-se um alarme para o instante de fim, pelo mesmo
  mecanismo de alarme no horário certo dos lembretes; ao voltar, o alarme é cancelado.
- O receiver mostra a notificação "Descanso terminou", que abre o modo treino.
- Processo morto no meio: o alarme continua valendo, e o receiver lê a sessão do banco.
- **Por que não serviço em primeiro plano:** exige permissão nova e um tipo de serviço declarado
  no manifesto, e nenhum dos tipos do Android é "temporizador"; o que sobra é o tipo de uso
  especial. O alarme já existe no app, já funciona no aparelho do usuário e não pede nada novo.
  Custo aceito (P60): o ícone de despertador aparece enquanto um descanso corre com o app fora
  da tela.

### 4.4 Navegação

- Aba nova com rota própria; não há estado antigo a preservar.
- Rotas: treino (por rotina) e modo treino (por sessão). Link interno para o modo treino, usado
  pela notificação; voltar cai na aba Treino, nunca fora do app.
- Sem atalho estático novo nesta versão.
- Quatro abas de novo: o rótulo "Treino" é curto e não piora a barra em 320dp com fonte 2.0.
  Para o trilho lateral do adaptativo (v1.14.0, pela seção 18 do ADR-0002), é só mais um destino.

### 4.5 Acessibilidade

- Cada série é um nó: exercício, número da série, repetições, estado.
- O tempo restante **não** é anunciado a cada segundo. O leitor anuncia o início do descanso com
  a duração e o fim; no meio, lê o que falta só quando o foco está no temporizador.
- "+30 s" e "Pular" com nome próprio e alvo de 48dp.

## 5. Etapas

| Etapa | Conteúdo |
|-------|----------|
| W1 | Dados: migração 13, entidades, DAOs, backup 8 e restauro. Revisão do arquiteto linha a linha antes dos testes |
| W2 | Regra do treino no domínio e o repositório, sem tela |
| W3 | Aba Treino, tela do treino, modo treino, guia no editor e no modo treino |
| W4 | Aviso do descanso: canal, alarme com o app fora da tela, receiver, link |
| W5 | Fechamento: jornadas e perfil, APK, matriz, atualização por cima da versão anterior |

Primeiro corte: o histórico visível (fica só o dado gravado). Depois: "+30 s".

### 5.1 W1 — dados

**Entrega:**

- `Migration12To13` em arquivo próprio, como a `Migration11To12`; `AppDatabase` na versão 13;
  esquema `13.json` exportado.
- Coluna `guide` nas duas tabelas e em `ExerciseFields`; `ExerciseRepository` e
  `SavedExerciseRepository` passam o guia adiante (salvar, atualizar, aplicar). O editor ainda
  não mostra o campo: é da W3.
- Entidades e DAOs de `workout_session` e `workout_set`.
- `BackupManager` na versão 8, com a regra da sessão em andamento da 4.1.

**Aceite:**

- Um banco 12 com rotinas, exercícios e salvos migra sem perder linha, com guia vazio em tudo.
- O esquema depois da migração é igual ao de uma instalação nova (validação do Room).
- Exportar e restaurar na versão 8 devolve os mesmos guias, sessões e séries.
- Restaurar um backup 7 dá um banco igual ao da migração: sem sessões, guias vazios.
- Um arquivo de versão 9 é recusado sem tocar nos dados.
- Segunda inserção da mesma série (mesma sessão, exercício e número) não cria linha nem falha.

**Testes esperados:** migração 12 para 13 com banco real; cadeia completa a partir da versão
mais antiga coberta hoje; ida e volta do backup 8; restauro do 7 comparado com a migração;
restauro com sessão em andamento, com e sem séries; recusa de versão futura; DAO: índice único,
descartar apaga sessão e séries, consulta do último treino por rotina.

#### 5.1.1 Revisão da W1 (2026-11-30)

Lida linha a linha em `dev/brasa` (commits a5462a6, b994282, 778a372): **aprovada com um
ajuste** (o restauro limpa o descanso em curso também da sessão já encerrada). O SQL da migração
é igual ao do esquema 13 exportado. Decisões fechadas na revisão:

- Nomes de tabela e coluna da 4.1 ficam como estão.
- Enquanto o diálogo do exercício não tem o campo do guia (W3), **editar preserva o guia**, na
  rotina, no rascunho da rotina nova e no salvo; e **Duplicar rotina copia o guia**. O guia viaja
  sempre por `ExerciseFields`.
- Restauro de arquivo adulterado: as três regras da 4.1.

Fica para as etapas seguintes:

- **W2:** concluir e descartar limpam o descanso em curso; a regra conta as séries de um
  exercício pelo número da série, não pela ordem dos instantes (o relógio pode andar para trás).
- **W3:** o diálogo passa o guia que o usuário vê; deixa de valer o padrão "o guia do item que a
  tela tinha", que pode estar velho.

### 5.2 W2 — domínio e repositório

**Entrega:**

- Em `domain/`, a regra do treino e a conta do descanso (4.2), sem Android e sem Room.
- `WorkoutRepository` com as operações da 4.2, registrado no `KalendrysApp`.
- Nada de tela, canal, alarme ou receiver. O repositório expõe a sessão em andamento com o
  descanso em curso; é a W4 que liga isso ao alarme.

**Aceite:**

- Iniciar com outro treino em andamento não cria a segunda sessão: devolve a que existe.
- Duas marcações simultâneas da mesma série gravam uma série e um descanso.
- Marcar em exercício sem descanso cadastrado não abre descanso; a série que completa o treino
  também não.
- Desmarcar só vale para a última série feita do exercício, e cancela o descanso que veio dela.
- "+30 s" e "Pular" só agem sobre descanso em curso; restante nunca é negativo.
- Concluir: rotina que ocorre hoje e não está concluída é concluída uma vez só; rotina já
  concluída, pausada, arquivada, apagada ou que não ocorre hoje não é tocada. Desfazer reabre a
  sessão e só remove a conclusão que este concluir gravou.
- Concluir sem série feita é recusado. Descartar não conclui nada.
- Exercício editado ou apagado no meio da sessão: as séries já feitas mantêm a cópia, e a regra
  não quebra com série de exercício que não existe mais.
- Nenhuma leitura de relógio fora do relógio único (`SourceClockReadsTest` continua verde).

**Testes esperados:** unitários da regra, por caso da lista acima, com exercício de uma série,
sem descanso e com descanso zero; conta do descanso com relógio falso, inclusive relógio que
anda para trás; repositório com banco em memória e relógio falso: concorrência na marcação,
concluir e desfazer nos cinco estados da rotina, descartar, virada de dia entre iniciar e
concluir (vale o dia do concluir).

#### 5.2.1 Revisão da W2 (2026-11-30)

Lida linha a linha em `dev/brasa` (commits 873a7cb, 8c0907b, 8d3d38a; integrada em ee656f7):
**aprovada com dois ajustes,** este e o do desfazer, mais abaixo. Os dois entraram no commit
87a1506 e foram conferidos contra esta nota:

- **Iniciar recusa** rotina excluída e rotina que não é do tipo Exercício, como recusa a que não
  existe. Uma rotina de outro tipo guarda os exercícios escondidos (ADR-0002, 16.10.5), e sem a
  recusa dá para abrir sessão nela. Rotina pausada pode treinar (P55).

Decisões fechadas na revisão:

- **Concluir e a rotina de hoje.** "Ocorre hoje" é do `RoutineSchedule`, com as exceções
  pontuais: ocorrência pulada hoje não é concluída, remarcada para hoje é. Além disso a rotina
  não pode estar pausada, excluída nem já concluída no dia. O dia é o do concluir, não o do
  iniciar.
- **Marcação que não inicia descanso encerra o descanso em curso** (exercício sem descanso, ou a
  série que completa o treino): a série seguinte já começou.
- **Marcar recebe o número da série mostrado** e só grava se for a próxima do exercício. É o que
  torna inofensivo o toque numa tela atrasada, além do índice único.
- **Desfazer o concluir não reabre** se outro treino já começou; devolve que não desfez e não
  mexe na rotina.
- **Treino sem exercício nunca "acaba";** como concluir exige série feita, ele só pode ser
  descartado.
- **Restauro** (complemento da 5.1.1): falha de inserção por arquivo adulterado desfaz a
  transação e sobe como falha de leitura do backup, em vez de derrubar o app; série repetida sai
  antes da conta do fim da sessão.

**Travas: não há caminho para deadlock.** A do treino fica por fora e a das rotinas por dentro,
e o `RoutineRepository` não conhece o treino, então o caminho inverso não existe. Com a trava do
treino tomada só se chama `complete` e `uncomplete`, e nenhuma transação do banco fica aberta
enquanto se espera a trava das rotinas. A trava do treino não é reentrante: nenhuma operação do
repositório chama outra.

**Aceito:** concluir o treino e concluir a rotina são duas gravações, não uma. Se o processo
morrer entre elas, o treino fica encerrado e a rotina aberta, e o usuário a conclui na Hoje. A
alternativa seria segurar a transação esperando a trava das rotinas.

Regras para as etapas seguintes:

- **W3 e W4:** o fim de um descanso vencido **fica gravado** na sessão até a próxima marcação.
  Tela e alarme perguntam sempre à conta do descanso se ele está em curso; fim gravado não é
  descanso em curso.
- **W3:** "encerrar o treino atual" ao iniciar outro (regra da seção 3) é concluir, se há série
  feita, ou descartar, se não há.

**Segundo ajuste, achado nos testes da W2 (obrigatório):** o desfazer do concluir removia a
conclusão da rotina pelo dia, sem conferir se ela ainda era a que aquele concluir gravou.
Concluir o treino, desfazer e refazer a conclusão na Hoje, e então desfazer o treino, apagava a
conclusão feita à mão. Regra:

- A ficha do concluir leva o instante de fim gravado na sessão e o **id da linha** da conclusão
  da rotina que ele gravou (lido logo depois do `complete`; nulo se não gravou).
- O desfazer confere tudo no banco, sob a trava do treino: a sessão existe, está encerrada e com
  **aquele** instante de fim (ficha velha de uma sessão reaberta e encerrada de novo não vale); a
  rotina é a da sessão lida, não a da ficha; e a conclusão só sai se a linha atual daquele dia
  tem **aquele** id. Linha ausente ou com outro id: a sessão é reaberta e a rotina não é tocada.
- A remoção continua pelo `RoutineRepository.uncomplete`, que não muda. O treino só ganha uma
  **leitura** nova no DAO das conclusões (a linha de uma rotina num dia).

#### 5.2.2 Revisão da W3 (2026-11-30)

Revisão de aderência em `dev/brasa`, commit 02d996c: **aprovada com um ajuste,** entregue no
commit 086187b e conferido contra esta nota. As telas leem o banco pelos repositórios e pela regra do domínio,
sem cópia da sessão; o tempo vem do relógio único; a lista da 5.3 não foi tocada.

- **Ajuste:** o anúncio de início do descanso é guardado por exercício e quantidade de séries
  feitas. Desmarcar uma série e marcá-la de novo inicia um descanso novo com a mesma chave, e o
  leitor de tela não anuncia. A marca do que já foi anunciado é limpa quando o descanso acaba ou
  é cancelado.

Decisões fechadas na revisão:

- **Iniciar com outro treino em andamento:** a tela pergunta. Continuar o atual, ou encerrá-lo e
  iniciar o novo; encerrar é concluir, se há série feita, ou descartar, se não há. Esse concluir
  **não oferece Desfazer:** o novo treino já começou, e o desfazer não reabre com outro em
  andamento (5.2.1).
- **Rotina pausada** aparece em "Outros treinos", marcada como pausada, e pode treinar (P55).
- **Leitor de tela:** o início é anunciado a cada descanso novo, não a cada "+30 s"; o fim, só
  quando o descanso acaba sozinho ("Pular" não anuncia).
- **Rotas:** aba, treino por rotina, modo treino por sessão e exercícios salvos. Abrir o modo
  treino tira a tela do treino da pilha, para o voltar cair na aba.
- **Guia:** o diálogo do exercício mostra e devolve o guia, no editor e nos salvos; não existe
  mais o padrão "o guia do item que a tela tinha" (5.1.1).

Para a W4: o link da notificação abre o modo treino **com a aba Treino por baixo**; e o alarme
do descanso é agendado ao sair da tela só se a conta do descanso diz que ele está em curso.

No mesmo commit 086187b: a chave do anúncio passou a ser o exercício do descanso mais as séries
feitas **desse** exercício; a tela só fica ligada com a sessão aberta; e "encerrar o atual"
relê as séries na hora e avisa se não conseguiu.

#### 5.2.3 Revisão da W4 (2026-11-30)

Lida linha a linha em `dev/brasa`, commit ade9280: **aprovada com um ajuste.** Sem serviço em
primeiro plano e sem permissão nova: o manifesto ganhou só o receiver, não exportado. O receiver
lê o banco e só avisa se a sessão está em andamento e o fim gravado ainda é o que o alarme
levou; pulado, trocado por outro, estendido, concluído ou descartado, fica calado. Em
`reminder/` há só arquivos novos: agendador, receiver, catch-up e boot de tarefa e de rotina não
foram tocados.

- **Ajuste: a decisão de agendar não usa a cópia da tela.** O gesto natural do treino é marcar a
  série e apagar a tela. Como estava, a decisão lia o último estado que a tela recebeu; saindo
  antes de a marcação voltar pelo fluxo, ou nada era agendado, ou era agendado o fim do descanso
  anterior, que o receiver descarta. Nos dois casos o aviso não chegava, em silêncio. Regra: ao
  sair, lê-se a sessão pelo repositório, numa leitura que passa pela trava do treino (ela espera
  a marcação em andamento), no escopo do app (o da tela morre quando ela fecha), e só se agenda
  se a tela **continua** fora quando a leitura volta. Entregue no commit f44fd9f e conferido
  contra esta nota.

Decisões fechadas na revisão:

- **O alarme é agendado ao sair do modo treino,** inclusive para outra tela do próprio app: quem
  saiu da tela do descanso não está vendo o temporizador. Voltar a ela cancela o alarme e tira o
  aviso já mostrado.
- **"+30 s" só existe na tela.** O alarme leva sempre o fim gravado; estender grava outro fim, e
  o alarme antigo, se tocar, é descartado pelo receiver.
- **Reinício do aparelho e troca de hora não reagendam** o alarme do descanso. Risco aceito: um
  descanso dura um ou dois minutos, e o descanso vencido é visto ao abrir o app. Na troca de
  hora o alarme e o fim gravado andam juntos, o que a seção 6 já aceita.
- **A pilha do link** (aba Treino por baixo do modo treino) não tem teste automático; é conferida
  no emulador na W5, com o app morto, com o app em outra aba e com o modo treino já aberto.

Entraram no mesmo commit as duas recomendações: sem permissão de notificação nada é agendado (o
ícone de despertador apareceria à toa), e o alarme é cancelado quando o treino é descartado pela
aba ou encerrado ao iniciar outro.

**Achado do teste, depois da revisão: a marca de visibilidade era de cada tela.** A marca "a
tela está fora" e a trava dela ficavam no ViewModel da sessão; com duas instâncias da tela (a
antiga saindo e a nova entrando), cada uma tinha a sua. Regra: a marca e a trava são **uma só no
app,** no próprio agendador do descanso; a tela só avisa que saiu e que apareceu, e quem aparece
cancela o alarme e invalida a leitura em andamento. Entregue no commit 095530e e conferido:
conforme. A marca é um sim ou não, então a ordem dos avisos importa; hoje o único caminho que
troca uma tela do modo treino por outra é o toque no aviso com o modo treino aberto, e aí o
descanso já venceu. Se surgir outro caminho com descanso correndo, a marca vira um contador de
telas à frente. Caso de emulador na W5: tocar no aviso com o modo treino aberto e conferir que
não fica ícone de despertador.

Para o fechamento: com alarmes no horário exato negados no sistema, o aviso do descanso vira
aproximado e pode atrasar minutos, como os lembretes. Entra no CHANGELOG e num caso de emulador.

#### 5.2.4 Achados da matriz no emulador (2026-11-30)

A matriz foi aprovada no emulador (atualização real da v1.11.0 sem perda, modo treino, aviso do
descanso em todos os caminhos, backup versão 8 e restauro da 7), com três defeitos e três
achados menores. Decisão:

**Entram na v1.12.0:**

- **O anúncio do início do descanso dizia a duração errada** (25 s anunciados como 30 a 53). O
  "agora" da tela só anda enquanto um descanso corre; no primeiro quadro de um descanso novo ele
  ainda é o do descanso anterior, e o anúncio fazia a conta com ele. Regra: **o número anunciado
  é o tempo restante lido do relógio no momento de anunciar,** nunca o "agora" que a tela guarda
  para desenhar. O mesmo vale para qualquer texto calculado uma vez só. Teste: com o relógio
  falso, passar um minuto sem descanso, marcar uma série com descanso de 25 s e conferir "25 s".
- **Painel do descanso em 320dp com fonte 2.0:** o rótulo e o tempo ficavam numa coluna de um
  caractere e o painel escondia as séries. Regra: quando os dois botões não cabem ao lado do
  texto, **eles descem para a linha de baixo.** Ficam ao lado só se sobra para o texto a largura
  inteira do tempo e a do botão mais largo (exigir a soma dos dois botões fazia o painel crescer
  já num aparelho comum com fonte normal). O nome do exercício ocupa uma linha, com reticências.
- **Painel do descanso com pouca altura (paisagem):** painel e "Concluir" tomavam dois terços da
  tela. Regra: com altura compacta, **painel e "Concluir" cabem numa faixa só** (tempo em letra
  menor, sem a linha do nome do exercício, que continua na leitura do leitor de tela; os três
  botões na mesma linha). A altura é lida da janela, sem dependência nova.
- **Aceite dos dois casos de painel:** durante o descanso, pelo menos um exercício inteiro, com a
  linha de séries, fica visível e marcável, em 320dp com fonte 2.0 e em paisagem.
- **Contorno do "+30 s" no tema escuro:** quase sumia sobre o fundo do painel. O contorno passa a
  usar a cor de conteúdo do painel. Entra junto porque o painel já está sendo mexido.

Entregue em `dev/brasa`, commit 95da845, só na tela do modo treino, e **conferido: conforme.**
Há teste de layout em 320dp com fonte 2.0, em 411dp com fonte normal e em paisagem. Fica sem
cobertura a janela ao mesmo tempo baixa e estreita (tela dividida) com fonte grande, onde a
faixa única pode apertar o tempo; o tempo é cortado, não empilhado.

**Viram limite conhecido da v1.12.0** (aparência, nada fica ilegível nem inalcançável):

- Barra de abas em 320dp com fonte 2.0, agora com quatro abas: um rótulo sai em letra menor e
  outro encosta na borda. Fica para a versão do layout adaptativo.
- "Descartar treino" quebra no meio da palavra em 320dp com fonte 2.0.

**Confirmado, não é defeito:** ao iniciar outro treino com um em andamento que já tem série
feita, a pergunta só oferece concluir o atual (5.2.2). Quem quer descartar usa o menu do modo
treino.

### 5.3 O que a v1.12.0 não toca enquanto a v1.11.0 está aberta

As duas branches saem de 1f59736 e a v1.11.0 é publicada primeiro; a do Treino é atualizada
sobre ela. Para a atualização não ter conflito de regra:

- **Não tocar:** estado e repetição de tarefa (`TaskSchedule`, `TodayOverview`, `TaskFiltering`,
  `ReminderRecurrence`, `ReminderCatchUp`), `TaskRepository`, registros de conclusão de tarefa
  (entidade e DAO), agendador e receiver de lembrete de tarefa, widgets, resumo diário, as telas
  Hoje e Tarefas, e o módulo das jornadas do Baseline Profile (é a E0 da v1.11.0).
- **`RoutineRepository`:** só chamar `complete` e `uncomplete`; não alterar.
- **Só a v1.12.0 mexe em** `AppDatabase`, migrações, esquemas e `BackupManager`. Se a v1.11.0
  precisar de qualquer um deles, é parecer novo antes.
- **Pontos de encontro esperados,** com mudança de poucas linhas: `KalendrysApp`, navegação e
  barra de abas (W3), manifesto (W4). `CHANGELOG` e número de versão só no fechamento.

## 6. Riscos

| Risco | Mitigação |
|-------|-----------|
| Aviso do descanso atrasado com o app fora da tela | Alarme de despertador, o mesmo dos lembretes; teste com soneca forçada no emulador |
| Bateria com a tela ligada | Só enquanto o modo treino está aberto; sai ao concluir ou ao sair da tela |
| Sessão órfã em andamento para sempre | Uma por vez; a aba sempre a mostra com continuar ou descartar |
| Duas marcações do mesmo toque | Trava e transação no repositório; índice único por sessão, exercício e número |
| Relógio do aparelho alterado no meio do descanso | O fim é um instante gravado; mudar a hora muda o que falta. Aceito |
| Treino editado durante a sessão | A sessão lê os exercícios atuais; a série já feita guarda a cópia |
| Migração com dados reais | Só acrescenta colunas e tabelas; backup antes de atualizar continua recomendado |
| Duas versões abertas ao mesmo tempo | 5.3 |

## 7. Plano de testes

- Unitários e de repositório: 5.1 e 5.2.
- Semântica (W3): aba, série, temporizador (sem anúncio a cada segundo).
- Emulador (W3 a W5): treino inteiro com descansos curtos; sair do app no meio do descanso e
  receber o aviso; matar o processo e continuar; girar; soneca forçada; notificações negadas;
  320dp com fonte 2.0; leitor de tela; atualização por cima da v1.11.0.

## 8. Fora deste ADR

Registrar repetições e carga realmente feitas em cada série; tela de histórico, gráficos e
evolução; catálogo de exercícios com imagens; cronômetro de treino total; treino sem rotina (só
com salvos); atalho estático; widget.

## 9. Melhorias registradas

- **Memória do JVM dos testes.** Com 193 classes de teste, a suíte usa cerca de 345 MB dos 512 MB
  do JVM de teste e passa por 9 coletas completas de lixo. Ainda cabe, mas a folga encolhe a cada
  versão e o sintoma, quando faltar, é teste lento ou falha por memória sem relação com o código.
  Melhoria possível: subir o limite do JVM de teste para 1 GB (`maxHeapSize` nas opções de teste
  do Gradle). Custo: cerca de 0,5 GB a mais na máquina de build enquanto a suíte roda, na mesma
  máquina cuja vigia de memória interrompeu a geração do perfil da v1.11.0 (ADR-0002, 17.9). Não
  é dependência nova nem muda o app. Números medidos pelo time, não por esta revisão.
  **Feito na v1.12.0** (commit 1827c65): o JVM dos testes passou a 1 GB.

## 10. Fechamento da v1.12.0 (2026-11-30)

Commit final `a929ba8` (versionCode 11200). CI verde nesse commit: 194 suítes, 1625 testes, 0
falhas; lint sem erro. Banco 13 e backup versão 8.

**O que entrou.** W1 (dados), W2 (domínio e repositório), W3 (telas) e W4 (aviso do descanso),
todas aprovadas na revisão, com os ajustes entregues e conferidos (5.1.1 a 5.2.4). Nada foi
cortado. Sem serviço em primeiro plano, sem permissão nova e sem dependência nova.

**Testes.** Os dois testadores aprovaram. A matriz no emulador foi no commit 3bdb572, com
**atualização real do APK de release da v1.11.0 para a v1.12.0, sem perda de dados** e com os
alarmes iguais; o reteste dos achados da 5.2.4 foi no commit 1c56bf0. Sem falha fatal nem
aplicativo sem resposta.

**Migração e backup conferidos no emulador.** Restaurar um backup da versão 7 dá o mesmo
resultado da migração. A v1.11.0 recusa o backup da versão 8 sem tocar nos dados.

**Baseline Profile: regerado,** com a jornada do Treino (commits a2f73b4 e 1c56bf0), como a 17.9
do ADR-0002 pedia. Linhas: `ui/workout` de 0 para 576; `ui/today` com 520; total de 4907 para
6050. Para não repetir a interrupção da v1.11.0, a geração foi feita com o projeto já compilado,
o que evita o pico de memória na máquina de build. Regra que fica: gerar o perfil sempre assim.
Fora do perfil: a linha de fim de bloco da trilha da Hoje (`BlockEndRow`).

**APK de release com R8.** 3.454.475 B, contra 3.379.531 B da v1.11.0: 74.944 B a mais (2,22%).
Verificação do R8 sem erro.

**Também entraram no fechamento:** o JVM dos testes com 1 GB (seção 9, commit 1827c65) e a
duração do descanso numa regra só para a tela e para o anúncio (commit 440e2c7, conferido).

**Abertura a frio: NÃO MEDIDA,** pela quinta versão seguida. O aparelho do usuário não foi
liberado e no emulador não se tenta.

**Limites conhecidos, com que a versão sai:**

- **Aviso do descanso com alarmes no horário exato negados** no sistema: vira aproximado; no
  emulador atrasou cerca de 18 s (5.2.3).
- **Reiniciar o aparelho no meio de um descanso** não reagenda o aviso; o descanso vencido é
  visto ao abrir o app (5.2.3).
- **Concluir o treino e concluir a rotina não são uma operação só** (5.2.1): uma falha entre as
  duas deixa o treino concluído e a rotina sem a marca do dia.
- **Barra de quatro abas em 320dp com fonte 2.0:** um rótulo em letra menor e outro encostado na
  borda. Fica para a versão do layout adaptativo (5.2.4).
- **"Descartar treino"** quebra no meio da palavra em 320dp com fonte 2.0 (5.2.4).
- **Modo treino em 320dp com fonte 2.0:** durante o descanso, sem rolar, só o primeiro exercício
  fica inteiro à vista. É o aceite da 5.2.4, no mínimo dele.
- **Janela baixa e estreita ao mesmo tempo** (tela dividida) com fonte grande: sem teste e sem
  conferência no emulador (5.2.4).
