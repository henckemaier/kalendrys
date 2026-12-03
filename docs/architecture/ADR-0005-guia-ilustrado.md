# ADR-0005 — Guia ilustrado do exercício

- **Status:** aceito (2026-12-02; o usuário aceitou as recomendações P67 a P78)
- **Autor:** Esquadro (arquiteto)
- **Base:** `main` em 10db9a1 (v1.12.0), Room 13, backup `schemaVersion` 8
- **Entrega:** v1.13.0, branch `feat/guia-v1.13.0`, versão própria; o que estava previsto para a v1.13.0 (layout
  adaptativo, calendário, busca, target 36) passa para a v1.14.0
- **Revisa:** a P61 do ADR-0004 (guia do exercício só em texto, sem imagens)

## 1. Contexto

O usuário pediu: "Eu quero que monte imagens ilustrativas como um passo a passo e as coloque no
app em cada exercício, como um layout pré-pronto". Ele tem 24 exercícios em três treinos (A, B
e C). Hoje o guia do exercício é um texto livre que ele mesmo escreve (`guide`, ADR-0004 4.1).

Três restrições pesam no desenho:

- **Licença.** Nada pode ser copiado de sites ou de outros apps. O repositório é público.
- **O time é de código.** Não há ilustrador nem profissional de educação física no time.
- **Segurança.** Uma ilustração de postura errada é pior do que nenhuma.

## 2. Decisão

1. **Ilustração por boneco esquemático desenhado pelo próprio app,** a partir de poses descritas
   como dados (ângulos das articulações), e não por imagens prontas. Um estilo só, por construção.
2. **Catálogo embutido** de exercícios com guia: 2 a 4 passos, cada um com uma pose e uma frase;
   mais dicas e erros comuns. Começa com os 24 do usuário.
3. **Ligação do exercício do usuário ao catálogo** por uma coluna nova, com casamento automático
   pelo nome quando o usuário não escolheu nada. Migração 13 para 14, backup versão 9.
4. **O "Como fazer" do usuário continua,** mostrado abaixo do guia ilustrado.
5. **Estático nesta versão.** O modelo de poses deixa a animação possível depois.
6. **Portão antes do grosso do trabalho:** o usuário vê dois exercícios prontos e as 24 fichas de
   texto antes de o time desenhar os outros 22.

## 3. Ilustrações

### 3.1 Alternativas

| Alternativa | A favor | Contra |
|---|---|---|
| **Boneco por poses, desenhado em Canvas (recomendada)** | Estilo único garantido; segue o tema claro e escuro; pesa poucos KB; cada pose é dado revisável e testável; permite animar depois | Custo inicial do motor; esquemático não mostra detalhe fino (punho, escápula), que vai para o texto |
| VectorDrawable feito à mão, um por passo (72 ou mais) | Sem motor | Caminhos escritos à mão por gente de código saem desiguais; revisão é olhar desenho por desenho; cada correção de postura é redesenho; 150 a 300 KB estimados |
| Imagens prontas (banco com licença livre, ou encomendadas) | Qualidade de ilustrador | Depende de licença conferida imagem a imagem ou de o usuário contratar alguém; pesa 1 a 2 MB estimados em 72 imagens; não segue o tema |

### 3.2 O boneco

- **Modelo, em `domain/` (Kotlin puro, testável sem Android):** um esqueleto 2D com segmentos de
  comprimento fixo (cabeça, tronco, braço, antebraço, coxa, perna, pé, dos dois lados). Uma
  **pose** é a lista dos ângulos das articulações, a vista (de lado ou de frente), onde o corpo
  apoia (pés, joelho, quadril no banco, mãos na barra) e os **acessórios** presos a pontos do
  corpo ou do chão. A posição de cada ponto sai por conta (cinemática direta).
- **Acessórios, uma lista fechada:** halter, kettlebell, banco reto, banco inclinado, cadeira de
  máquina (assento, encosto e rolo), cabo com barra ou puxador, roda abdominal, barra fixa ou
  espaldar. Os 24 exercícios cabem nesses oito.
- **Desenho, em `ui/components`:** um componente que recebe a pose e desenha com as cores do
  tema: corpo na cor do texto, o membro que trabalha e o peso na cor primária, aparelho na cor
  de contorno. Uma seta opcional indica o sentido do movimento.
- **Testes do modelo:** ângulo de cada articulação dentro do limite humano; pés apoiados quando a
  pose diz que apoiam; nenhum ponto fora do quadro; mão coincide com o acessório que ela segura.
  Esses testes pegam pose impossível, não pose errada para o exercício: isso é a ficha (3.3).

**Custo.** Não dou horas. Em proporção: o motor (modelo, desenho, oito acessórios, duas vistas) é
uma etapa inteira; depois cada exercício são 2 a 4 poses, cada pose umas duas dezenas de números,
mais o ajuste olhando a tela. Exercício em máquina ou visto de frente custa mais que peso livre
visto de lado. Exercício novo no futuro custa só as poses e o texto, sem código novo, enquanto
couber nos acessórios existentes.

### 3.3 Fidelidade do movimento

O time não tem autoridade técnica em exercício. O desenho da validação parte disso:

1. **Ficha antes do desenho.** Para cada exercício, uma ficha escrita: posição inicial, posição
   final, o que se move e o que fica parado, três pontos de postura, dois erros comuns. A ficha
   usa o que é consenso em material de referência público (fatos sobre o movimento não têm
   dono; texto e imagem dos outros não são copiados).
2. **O usuário aprova as fichas** antes de qualquer pose. Ele não tem instrutor (P68): a
   aprovação é dele, e é a única conferência de conteúdo que a versão tem. Por isso o texto é
   conservador e o aviso do item 5 é fixo.
3. **Pose contra ficha.** A revisão de cada exercício é a ficha ao lado da tela: cada ponto da
   ficha aparece na pose ou no texto.
4. **Folha de conferência.** No fechamento, uma página com os 24 exercícios, passo a passo, em
   tema claro e escuro, que o usuário aprova. Sem essa aprovação a versão não sai.
5. **O que o app diz.** Na tela do guia, fixo: "Ilustração esquemática. Não substitui a
   orientação de um profissional de educação física." O texto não promete resultado nem trata
   de dor ou lesão, além de "se sentir dor, pare".

**Critério de aceite de um exercício:** ficha aprovada pelo usuário; todos os pontos da ficha
visíveis na pose ou ditos no texto; testes do modelo passando; legível em 320dp com fonte 2.0,
nos dois temas.

## 4. Texto

Por exercício: uma frase por passo (a mesma quantidade das poses), até três dicas e até três
erros comuns. Frases curtas, no imperativo, sem jargão. **O texto tem de bastar sozinho:** quem
usa leitor de tela não vê o desenho.

Quem escreve: o time, a partir da ficha; a mesma validação da seção 3.3. Os textos ficam nos
recursos de texto do app (arquivo próprio, cerca de 200 itens para 24 exercícios), não no banco.

## 5. Catálogo e ligação com o exercício do usuário

- **Catálogo em `domain/`:** cada entrada tem uma chave estável (texto, por exemplo
  `agachamento_bulgaro_halteres`), o nome, os apelidos, as poses e as referências dos textos. A
  chave nunca muda depois de publicada.
- **Como um exercício do usuário acha o seu guia** (função pura no domínio):
  1. se o usuário escolheu uma entrada, é ela;
  2. se o usuário escolheu "sem ilustração", nenhuma;
  3. senão, casamento **exato** pelo nome normalizado (sem maiúsculas, sem acento, espaços
     simples) contra o nome e os apelidos do catálogo. Sem casamento aproximado: ilustração do
     exercício errado é o pior resultado.
- **Efeito para o usuário:** os exercícios que ele já tem e cujo nome bate ganham o guia sem ele
  fazer nada. Se renomear, a ilustração some até ele escolher à mão; por isso existe a escolha.
- **Ao criar ou editar** um exercício (rotina ou exercícios salvos): um campo "Guia ilustrado"
  mostra o que foi achado e abre a lista do catálogo, com busca por nome. Escolher do catálogo
  num exercício novo preenche o nome.
- **Exercício sem par:** continua como hoje, só com o "Como fazer" dele, e o campo oferece
  escolher.
- **"Como fazer" do usuário:** continua existindo e aparece abaixo do guia ilustrado, como
  "Minhas anotações".
- **Chave desconhecida** (backup de versão mais nova, entrada retirada): tratada como sem guia,
  e o valor é preservado.

## 6. Tela

Um conteúdo só, "guia do exercício", usado em três lugares: no modo treino (toque no nome do
exercício, como hoje), no editor de rotina e nos exercícios salvos. É um diálogo de tela cheia
sobre a tela atual, **sem rota nova:** o modo treino continua à frente para o sistema, então a
regra do aviso do descanso (ADR-0004 4.3) não muda.

```
+----------------------------------+
| X  Supino reto com halteres      |
+----------------------------------+
|  Passo 1 de 3                    |
|  +----------------------------+  |
|  |        o                   |  |
|  |   ====/|\====   (halteres) |  |
|  |  _____|_|_____  (banco)    |  |
|  +----------------------------+  |
|  Deite no banco com os pes no    |
|  chao e os halteres na altura    |
|  do peito.                       |
|                                  |
|  Passo 2 de 3                    |
|  +----------------------------+  |
|  |  (bracos estendidos)       |  |
|  +----------------------------+  |
|  Empurre os halteres para cima   |
|  ate estender os bracos.         |
|  ...                             |
|  Dicas                           |
|  - Ombros para tras e para baixo |
|  Erros comuns                    |
|  - Tirar o quadril do banco      |
|                                  |
|  Minhas anotacoes                |
|  (o Como fazer do usuario)       |
|                                  |
|  Ilustracao esquematica. Nao     |
|  substitui a orientacao de um    |
|  profissional de educacao fisica.|
+----------------------------------+
```

Escolher do catálogo, no diálogo do exercício:

```
+----------------------------------+
| Nome   [Supino reto c/ halter  ] |
| Series [4]  Repeticoes [10]      |
| Guia ilustrado                   |
|  ( ) Automatico: nenhum achado   |
|  [ Escolher do catalogo  >  ]    |
+----------------------------------+
        |
        v
+----------------------------------+
| <  Guia ilustrado                |
| [ Buscar exercicio            ]  |
|  Sem ilustracao                  |
|  Agachamento bulgaro c/ halteres |
|  Agachamento goblet c/ kettlebell|
|  Supino reto com halteres     ✓  |
|  ...                             |
+----------------------------------+
```

- **Estreito e fonte grande:** passos empilhados, desenho na largura toda com proporção fixa,
  texto embaixo. Nada lado a lado em 320dp.
- **Paisagem (altura compacta):** desenho à esquerda, texto à direita, por passo.
- **Tema escuro:** as cores vêm do tema; não há imagem com fundo próprio.
- **Leitor de tela:** o desenho é decorativo; cada passo é lido como "Passo 1 de 3: <frase>".
  Dicas e erros são listas com título.
- **Estático.** Sem animação nesta versão.

## 7. Dados

**Coluna nova, com migração** (P73 aceita).

- `exercise_item.catalogKey` e `saved_exercise.catalogKey`, texto, pode ser nulo. Nulo quer dizer
  "automático pelo nome"; um valor reservado quer dizer "sem ilustração"; qualquer outro é a
  chave do catálogo.
- Migração 13 para 14: duas colunas novas, sem tocar em linha existente. Backup versão 9: o
  campo novo nas duas tabelas; restaurar a versão 8 deixa nulo (automático). Versão antiga do
  app recusa o backup 9, como já acontece a cada mudança de versão do backup.
- Duplicar rotina e salvar exercício copiam a chave, como já copiam o guia.
- `workout_session` e `workout_set` não mudam.
- O catálogo, as poses e os textos **não vão para o banco nem para o backup:** são parte do app.

**Alternativa sem migração:** só o casamento pelo nome. Mais barata e sem backup novo, mas o
exercício com nome diferente do catálogo nunca ganha ilustração e renomear faz perdê-la, sem
saída para o usuário. Descartada com o aceite da P73.

## 8. Tamanho, offline

Tudo embutido; nada é baixado. **Estimativa, não medida:** motor de desenho mais poses de 24
exercícios, 20 a 40 KB; textos, cerca de 20 KB; telas, 10 a 20 KB. Total esperado entre 50 e
100 KB sobre os 3.454.475 B da v1.12.0. Cada exercício novo, 1 a 2 KB. Mede-se no fechamento.

## 9. Versão e etapas

**Versão própria, v1.13.0.** É pedido direto do usuário, tem migração e tem um risco próprio (a
fidelidade); misturar com layout adaptativo, que mexe em todas as telas, juntaria dois riscos
grandes e atrasaria os dois. O adaptativo, o calendário, a busca e o target 36 vão para a v1.14.0.

| Etapa | Entrega | Aceite |
|---|---|---|
| G0 | As 24 fichas e os textos; motor mínimo com **dois** exercícios prontos (um peso livre de lado, um de máquina ou de frente) | **Portão:** o usuário aprova as fichas e o estilo vendo os dois na tela. Se não aprovar o estilo, a versão para aqui e a decisão 3.1 é reaberta |
| G1 | Motor completo: modelo, duas vistas, oito acessórios, testes do modelo | Testes do modelo; os dois exercícios do portão sem mudança visual |
| G2 | Dados: colunas, migração 13 para 14, backup 9, regra de casamento no domínio | Teste de migração, de backup nos dois sentidos, e da regra (escolhido, sem ilustração, automático, chave desconhecida) |
| G3 | Telas: guia ilustrado nos três lugares, escolha do catálogo | 320dp com fonte 2.0, paisagem, dois temas, leitor de tela |
| G4 | Os outros 22 exercícios, pose contra ficha | Critério da 3.3 para cada um |
| G5 | Fechamento: folha de conferência aprovada pelo usuário, perfil, tamanho do APK, matriz, atualização real da v1.12.0 | Aprovação da folha |

**Ordem de corte, se o prazo apertar:** primeiro a busca na lista do catálogo; depois os erros
comuns; depois publicar com menos exercícios (os aprovados), deixando os outros só com texto.
Não se corta a ficha, a folha de conferência nem o aviso.

## 10. Riscos

| Risco | Tratamento |
|---|---|
| Postura errada desenhada ou escrita | Ficha aprovada antes; pose contra ficha; folha final aprovada pelo usuário; aviso fixo; texto conservador |
| O estilo esquemático não agradar | Portão na G0, com dois exercícios, antes do resto |
| Boneco 2D não mostra o detalhe que importa | O detalhe vai para o texto; a ficha diz o que precisa aparecer |
| Escopo crescer (mais exercícios, animação, músculos trabalhados, vídeo) | Catálogo fechado em 24 nesta versão; animação e o resto ficam registrados como futuros |
| Ilustração do exercício errado | Casamento só exato; o usuário pode trocar ou tirar |
| Manutenção | Exercício novo é dado e texto, com a mesma ficha; chave estável; acessório novo é código e pede parecer |
| Máquinas variam de academia para academia | Aparelho desenhado genérico; o texto diz "ajuste o aparelho ao seu corpo" |

## 11. Decisões do usuário (2026-12-02)

O usuário aceitou todas as recomendações.

| # | Decisão |
|---|---|
| P67 | Ilustração por boneco esquemático desenhado pelo próprio app, não imagens prontas |
| P68 | Não há instrutor. O próprio usuário aprova as 24 fichas e a folha final |
| P69 | Aviso fixo no guia: "Ilustração esquemática. Não substitui a orientação de um profissional de educação física." |
| P70 | Além dos passos, dicas e erros comuns, até três de cada, escritos pelo time e aprovados por ele |
| P71 | Os exercícios que ele já tem ganham o guia sozinhos quando o nome bate; ele pode escolher ou tirar à mão |
| P72 | O "Como fazer" dele continua, abaixo do guia, como "Minhas anotações" |
| P73 | Banco 14 e backup versão 9; o backup novo não abre em versão antiga |
| P74 | Passos parados, sem animação nesta versão |
| P75 | A v1.13.0 é o guia ilustrado; layout adaptativo, calendário, busca e target 36 vão para a v1.14.0 |
| P76 | O catálogo começa só com os 24 exercícios dele |
| P77 | Os nomes que ele mandou são exatamente os cadastrados no app: são os nomes do catálogo, sem apelidos por ora |
| P78 | Portão: ele vê dois exercícios prontos na tela e as 24 fichas antes de o time seguir |

## 12. Fora deste ADR

Animação; músculos trabalhados; vídeo; catálogo aberto para o usuário desenhar poses; exercícios
além dos 24; tradução.

## 13. Detalhe da G0

A G0 existe para o usuário decidir cedo, com pouco gasto. **Não toca em banco, backup, navegação
nem em tela de produção.**

### 13.1 Fichas

- **Onde:** `docs/exercicios/`, um arquivo por exercício, com a chave no nome
  (`supino_reto_halteres.md`), e um `README.md` com a lista dos 24, o treino de cada um (A, B ou
  C) e o estado (pendente ou aprovada, com a data).
- **Chave:** o nome em minúsculas, sem acento, sem as palavras de ligação (com, de, no, na),
  com as palavras separadas por sublinhado. Não muda depois de publicada.
- **Formato, igual para as 24, nesta ordem:** nome (exatamente o do app, P77); chave; vista (de
  lado ou de frente); acessórios, da lista fechada da 3.2; posição inicial; posição final; o que
  se move e o que fica parado; pontos de postura (três); passos (2 a 4, uma frase cada); dicas
  (até três); erros comuns (até três).
- **Passos, dicas e erros da ficha são o texto final:** vão para o app palavra por palavra. Quem
  aprova a ficha aprova o texto.
- **Regras do texto:** imperativo, frase curta, sem jargão; sem promessa de resultado; nada sobre
  dor ou lesão além de "se sentir dor, pare"; exercício de um lado só descreve um lado e termina
  com "repita do outro lado"; exercício em máquina inclui "ajuste o aparelho ao seu corpo".
- **O que a revisão de arquitetura confere na ficha é o formato e as regras do texto.** A
  correção do movimento é conferida pelo usuário, e por mais ninguém.

### 13.2 Textos no app

- Arquivo próprio de recursos de texto, `res/values/exercise_guides.xml`.
- Nomes: `guide_<chave>_step_1` em diante, `guide_<chave>_tip_1`, `guide_<chave>_error_1`. O nome
  do exercício não é recurso: é o da ficha, no catálogo.
- **Na G0 entram só os textos dos dois exercícios do portão.** Os outros 22 entram na G4, depois
  de as fichas serem aprovadas, para não haver texto no app que o usuário não leu.
- O aviso da P69 e os títulos ("Passo 1 de 3", "Dicas", "Erros comuns") entram agora.

### 13.3 Motor mínimo

Pacote novo `domain/guide`, Kotlin puro:

- **Esqueleto:** medidas em fração da altura do corpo. Cabeça, pescoço, tronco (um segmento só),
  braço, antebraço, coxa, perna e pé, dos dois lados. Comprimentos fixos, num lugar só.
- **Pose:** posição do quadril, inclinação do tronco e do pescoço e, por lado, os ângulos de
  ombro, cotovelo, quadril, joelho e tornozelo, **relativos ao segmento anterior** (é o que
  permite conferir o limite humano). Mais os apoios declarados (pés no chão, costas no banco) e
  os acessórios.
- **Geometria:** função pura que dá a posição de cada ponto a partir da pose.
- **Limites:** a faixa aceita de cada articulação, num lugar só, e a função que confere uma pose.
- **Catálogo:** as duas entradas do portão, com chave, nome, vista e passos (pose mais
  referência do texto).
- **Na G0, só o que os dois exercícios pedem:** vista de lado; acessórios halter e banco reto.
  Vista de frente e os outros seis acessórios são da G1.

Em `ui/components`:

- **A figura:** um componente que recebe a pose e desenha em Canvas. Proporção fixa do quadro.
  Cores do tema: corpo na cor do texto, lado de trás do corpo mais apagado, peso e membro que
  trabalha na cor primária, banco na cor de contorno. Traço proporcional ao tamanho, pontas
  arredondadas. Decorativa para o leitor de tela.
- **O conteúdo do guia:** passos (figura e frase), dicas, erros comuns e o aviso, na forma final
  da seção 6. "Minhas anotações" e a escolha do catálogo são da G3.

**Como ver na tela sem tocar na produção:** uma atividade só do build de depuração
(`app/src/debug`), aberta por comando com a chave do exercício. Não existe no APK de release.

### 13.4 Os dois exercícios do portão

- **Supino reto com halteres:** deitado no banco, com halteres. Mostra banco, apoio das costas e
  dos pés, e os dois braços sobrepostos na vista de lado.
- **Levantamento terra romeno com halteres:** em pé. É o mais exigente dos 24 para um boneco de
  traços, porque o que importa é a dobra no quadril com as costas retas. Se o estilo comunica
  isso, comunica o resto.

**O que o portão não cobre:** vista de frente e máquinas. O primeiro exercício de frente
(elevação lateral) e o primeiro de máquina (cadeira extensora) são os primeiros da G4, e as
capturas deles vão ao usuário antes dos demais.

### 13.5 Testes

- **Pose impossível** (toda pose do catálogo passa por eles): cada articulação dentro da faixa;
  nenhum ponto abaixo do chão nem fora do quadro; pé declarado no chão está no chão; ponto
  declarado no banco está no tampo do banco; exercício dos dois lados tem os dois lados iguais.
- **Geometria:** comprimento de cada segmento igual ao do esqueleto em qualquer pose; pose de pé
  e pose deitada com os pontos onde se espera.
- **Catálogo:** chave única e no formato; 2 a 4 passos por exercício; cada passo, dica e erro tem
  o seu texto.
- **Tela:** cada passo é lido como "Passo 1 de 3" mais a frase; a figura fica fora da leitura; o
  aviso está presente; nos dois temas e em 320dp com fonte 2.0 nada é cortado.

Esses testes pegam pose que um corpo não faz. Não pegam pose errada para o exercício.

### 13.6 Aceite da G0 e material do portão

Aceite: 24 fichas no formato; os dois exercícios na tela pela atividade de depuração; testes
passando; nada de banco, backup, navegação ou tela de produção alterado; sem dependência nova.

Material que vai ao usuário:

1. As 24 fichas, legíveis, na ordem dos treinos A, B e C.
2. Capturas dos dois exercícios no emulador: tema claro e escuro, em 360dp com fonte normal e
   em 320dp com fonte 2.0 (oito capturas, com a tela rolada o que for preciso).
3. O que o portão não cobre (13.4), dito a ele.

As capturas não entram no repositório.

**Respostas possíveis:** segue; segue com correções de ficha ou de estilo; ou não serve, e a
versão para e a decisão da 3.1 é reaberta.

### 13.7 Revisão da G0 (2026-12-02)

Lida em `dev/forja` (commits 0941c13, d39d0d3, daa14f2, 4296faa e d095a30): **aprovada com um
ajuste,** pequeno.

**Fichas.** As 24 estão no formato: seções na ordem, nome igual ao do app, chave igual ao nome do
arquivo, três pontos de postura, 2 a 4 passos, até três dicas e três erros. As cinco de máquina
têm "ajuste o aparelho ao seu corpo"; as três de um lado só terminam com "repita do outro lado";
nenhuma fala de dor ou lesão. A conferência foi de formato e de regra de texto; **o movimento
não foi conferido por esta revisão.**

**Chave sem palavras de ligação:** aceita, e passa a valer na 13.1. As chaves só ficam
congeladas quando a v1.13.0 for publicada.

**Motor.** Conforme a 13.3: esqueleto com as medidas num lugar só, ângulos relativos ao segmento
anterior, geometria em função pura, limites num lugar só, catálogo com as duas entradas. Só
vista de lado, halter e banco reto. Os textos são ligados à chave um a um, e não por nome
montado na hora, porque o build de release apaga recurso que só um nome montado alcança: fica
como regra para a G4. A atividade de depuração só existe no build de depuração. Nada de banco,
backup, navegação ou tela de produção foi tocado, e não há dependência nova.

**Ajuste: o passo 3 do terra romeno.** A ficha diz "pare quando os halteres passarem dos
joelhos"; a pose põe os halteres na altura dos joelhos. A pose segue a ficha: halteres um pouco
abaixo dos joelhos. É o critério da 3.3 (cada ponto da ficha aparece na pose), e é justamente o
exercício que o usuário vai julgar no portão.

**Escolhas feitas nas fichas por falta de dado,** que vão ao usuário no portão: rosca direta com
halteres; desenvolvimento no banco inclinado quase reto; tríceps francês sentado no banco reto;
roda abdominal ajoelhado; panturrilha no chão com a mão na espaldar; crucifixo invertido em pé;
elevação de joelhos de costas para a espaldar. Nenhuma fere este ADR: todas cabem nos oito
acessórios. São decisões de conteúdo, do usuário.

**Regra nova para a G1: a vista de frente precisa de encurtamento.** Três fichas pedem vista de
frente. Na elevação lateral o corpo todo está no plano do desenho. No crucifixo invertido o
tronco inclina na direção de quem olha, e na abdutora as coxas apontam para quem olha: um
segmento de comprimento fixo não desenha isso. Na vista de frente, cada segmento passa a ter um
comprimento aparente, declarado na pose, entre zero e o comprimento do esqueleto; o teste de
geometria deixa de exigir comprimento igual e passa a exigir "nunca maior". O desenho dessa
parte do modelo volta para parecer antes das poses de frente.
