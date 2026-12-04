# ADR-0005 — Guia ilustrado do exercício

- **Status:** aceito (2026-12-02; o usuário aceitou as recomendações P67 a P78)
- **Autor:** Esquadro (arquiteto)
- **Base:** `main` em 10db9a1 (v1.12.0), Room 13, backup `schemaVersion` 8
- **Entrega:** v1.13.0, branch `feat/guia-v1.13.0`, versão própria; o que estava previsto para a v1.13.0 (layout
  adaptativo, calendário, busca, target 36) passa para a v1.14.0
- **Revisa:** a P61 do ADR-0004 (guia do exercício só em texto, sem imagens)
- **Emenda aceita (seção 14, 2026-12-02):** boneco caprichado e modo treino por páginas, que
  revisa a P56 do ADR-0004; o usuário aprovou o protótipo da página e as recomendações P79 a P87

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

## 14. Emenda de 2026-12-02 — resposta ao portão da G0: boneco caprichado e modo treino por páginas

O usuário viu os dois exercícios e as 24 fichas e respondeu **segue com correções:** "quero um
boneco mais caprichado, quero que cada exercício tenha uma página própria com as repetições,
desenho e peso; e não fique só numa lista, conforme for concluindo os exercícios, passa para a
próxima página com o próximo exercício, quero poder editar as repetições na própria página
desse exercício, deixe mais intuitivo pra isso".

As fichas não tiveram correção de texto, e as sete escolhas da 13.7 ficam.

São duas mudanças, as duas aceitas. A primeira (14.1) é de desenho. A segunda (14.2 em diante)
redesenha a tela do modo treino da v1.12.0 e revisa a P56 do ADR-0004 ("só marcar, sem digitar
repetições e carga").

### 14.1 Boneco caprichado

O esqueleto e a pose por ângulos **continuam** sendo a verdade do modelo: as articulações saem da
mesma conta. O que muda é o que se desenha em volta delas, e três regras novas de conferência.

**Formas, no lugar de traços.**

- Cada segmento passa a ter **largura nas duas pontas** (coxa mais larga no quadril que no joelho,
  e assim por diante), e é desenhado como forma cheia, arredondada. Um círculo em cada
  articulação une as formas sem emenda.
- Tronco como forma própria (mais largo nos ombros que na cintura), pescoço, cabeça em oval,
  **mão** na ponta do antebraço e **pé** com calcanhar e ponta.
- As larguras ficam no domínio, junto das medidas do esqueleto, **uma tabela por vista** (o tronco
  de frente é mais largo que de lado). Precisam estar no domínio porque as regras de contato e de
  travessia abaixo usam a largura.
- Proporções revistas contra a figura humana de sete cabeças e meia a oito.
- **Cores opacas.** O lado de trás do corpo deixa de ser a cor do corpo com transparência (formas
  cheias sobrepostas com transparência escurecem na emenda) e passa a ser uma cor sólida, a
  mistura da cor do corpo com a do fundo. O realce do que trabalha continua na cor primária.
- **Camadas na vista de lado:** membros do lado de trás, depois o aparelho, depois tronco e
  cabeça, depois membros do lado da frente. É o que faz o braço da frente passar na frente do
  banco, como passa de verdade, em vez de parecer atravessá-lo.
- Halter desenhado como halter (pegada e anilhas), com a mão por cima.

**Três regras novas, com teste, para toda pose do catálogo.**

1. **Equilíbrio.** Em pose cujo único apoio declarado são os pés, a projeção do centro de massa
   do corpo no chão cai entre o calcanhar e a ponta do pé. O centro de massa sai dos segmentos,
   com as frações de massa usuais de cada um, num lugar só. Foi o defeito do terra romeno do
   portão (a cabeça passava dos pés). Não se aplica a pose deitada, sentada, pendurada ou com a
   mão apoiada.
2. **Travessia.** Tronco, cabeça e pernas não atravessam o aparelho além do contato declarado.
   Braços podem se sobrepor ao aparelho na projeção, porque passam ao lado dele; para eles vale
   a ordem das camadas.
3. **Enquadramento.** O quadro deixa de ser fixo. Cada exercício tem o seu, calculado no domínio:
   a caixa que contém todos os passos dele (o mesmo quadro em todos os passos, para o boneco não
   pular), com o chão e uma margem, e proporção limitada entre quadrada e duas vezes mais larga
   que alta. Acaba o espaço vazio acima de quem está deitado.

**Vista de frente e encurtamento (complementa a 13.7).** Com formas, o segmento encurtado é a
mesma forma, mais curta e com a mesma largura; o que aponta para quem olha vira o círculo da sua
largura. A vista de frente precisa, além do comprimento aparente por segmento, da **ordem de
profundidade** declarada na pose (o que fica na frente). A elevação lateral não precisa de
encurtamento, só da tabela de larguras de frente; por isso ela pode ir ao portão antes de o
encurtamento existir. O desenho do encurtamento continua voltando para parecer antes do
crucifixo invertido e da abdutora.

**Tronco em um segmento:** mantido. As costas ficam retas por construção, o que é o lado seguro.

**Novo portão visual (substitui o da 13.6 no que é desenho).** Quatro exercícios na tela, antes
dos outros vinte: os dois refeitos (supino reto e terra romeno), a **elevação lateral** (vista de
frente) e a **cadeira extensora** (máquina). Mesmas capturas: tema claro e escuro, 360dp com
fonte normal e 320dp com fonte 2.0. Para isso o motor precisa, antes do portão, da vista de
frente sem encurtamento e do acessório cadeira de máquina.

### 14.2 Modo treino por páginas

O usuário aprovou um protótipo de desenho da página (três telas: série em andamento, descanso e
avanço automático) e as recomendações P79 a P87 (14.7). **O protótipo aprovado é a referência
visual;** esta seção fixa as regras.

Hoje o modo treino é uma lista de exercícios, cada um com as caixas das séries. Passa a ser **uma
página por exercício,** na mesma tela e na mesma rota: as regras do aviso do descanso (ADR-0004,
4.3 e 5.2.3) não mudam em nada, porque quem sai e volta da frente continua sendo a mesma tela.

**Topo:** fechar, nome do treino, "Exercício n de 8" e "Concluir". Fechar **sai da tela e deixa o
treino em andamento,** como o voltar de hoje. "Concluir" continua oferecendo desfazer. Abaixo, a
barra de progresso por exercício.

**A página:**

- nome do exercício e a meta (séries e repetições da rotina);
- cartão do guia: o desenho, "Passo n de 3", a frase do passo; **o toque troca o passo;** o botão
  "Como fazer" abre o guia completo (passos, dicas, erros, as anotações do usuário e o aviso), no
  diálogo de tela cheia da seção 6. Exercício sem ilustração tem o cartão sem desenho, só com
  "Como fazer";
- tabela de séries: em cada linha, menos e mais de **repetições,** menos e mais de **peso** (de 1
  em 1 kg) e o botão redondo "Feito". A série da vez fica em destaque.

**Embaixo, preso à tela e fora da página que desliza:** o cartão de descanso (tempo, "+30 s",
"Pular" e a barra do tempo), que aparece ao marcar uma série, e "Anterior" e "Próximo". O
descanso continua quando a página muda, por isso não pertence a nenhuma página.

**Séries, em ordem (P85).** Só a próxima série do exercício pode ser marcada, e só a última feita
pode ser desmarcada: é a regra da v1.12.0, e é ela que mantém certos o descanso (que é de uma
série) e o histórico. O "Feito" das séries seguintes fica desligado. Repetições e peso de uma
série já feita podem ser corrigidos.

**Repetições (P80).** O número é o que foi feito naquela série, gravado no treino do dia. A
rotina não muda.

**Peso (P81).** O peso continua sendo texto livre no banco ("20 kg", "corporal", "banda"). Quando
o texto é um número, com ou sem unidade, a linha mostra menos e mais; quando não é, mostra o
texto e um editar. Não há coluna nova.

**De onde vêm os números ao abrir (P87).** Repetições: da rotina. Peso de cada série: do que foi
usado na mesma série no último treino concluído dessa rotina; sem treino anterior, o da rotina.
**O modo treino nunca altera a rotina.**

**Avanço (P82).** Ao marcar a última série de um exercício, a tela passa sozinha para o próximo
exercício que ainda tem série a fazer (procurando para a frente e dando a volta), com o aviso
"X concluído", e o descanso continua. Se não falta nenhum, fica onde está. A ordem é livre:
"Anterior", "Próximo" e deslizar levam a qualquer exercício a qualquer hora. Não há lista para
pular direto (P84).

### 14.3 Dados e camadas

- **Nenhuma coluna nova além da já prevista.** `workout_set` já guarda repetições e carga por
  série (ADR-0004, 4.1). A migração 13 para 14 continua sendo só a `catalogKey`; backup 9 igual.
- **Repositório do treino:** marcar passa a aceitar repetições e peso informados; operação nova
  para corrigir série feita; leitura das séries do último treino concluído da rotina. Detalhe na
  14.8.
- **Domínio, funções puras:** o menos e mais sobre o texto do peso; os valores de partida de uma
  série; o próximo exercício com série a fazer.
- **Estado só de tela** (guardado para sobreviver à recriação): a página atual, o passo do
  desenho em cada página e os números ainda não gravados das séries por fazer. Ao abrir, a
  página inicial é a do primeiro exercício com série a fazer.
- **O repositório das rotinas e o dos exercícios não são tocados** pelo modo treino.
- **Sem dependência nova:** o componente de páginas já vem na biblioteca de interface do projeto.

### 14.4 Acessibilidade e tamanhos

- **Leitor de tela:** ao mudar de página, anuncia "Exercício 2 de 8" e o nome. A barra de
  progresso é decorativa. O cartão do guia tem uma ação com nome ("Próximo passo") e anuncia
  "Passo 2 de 3" e a frase: só o gesto de tocar não basta. Menos e mais dizem o que fazem
  ("Diminuir repetições da série 3") e o valor é lido depois de cada toque. **Com o leitor de
  tela ligado a tela não avança sozinha:** anuncia que o exercício terminou e deixa o foco onde
  está.
- **Área de toque:** 48dp no mínimo. O "Feito" pode ser desenhado com 44dp, como no protótipo; a
  área tocável tem 48dp.
- **Animação:** com as animações do sistema desligadas, a troca de página é seca.
- **320dp com fonte 2.0:** a página rola na vertical; o desenho tem altura máxima; se a linha da
  série não cabe numa linha só, repetições e peso quebram em duas, com o "Feito" ao lado. O
  cartão de descanso encolhe para uma faixa.
- **Paisagem:** desenho à esquerda, séries à direita; descanso, "Anterior" e "Próximo" numa
  faixa só.
- **Tema escuro:** cores do tema.
- **Aceite, que substitui o da 5.2.4 do ADR-0004:** durante o descanso, a série da vez e o seu
  "Feito" ficam visíveis e tocáveis, em 320dp com fonte 2.0 e em paisagem. As regras de layout
  da 5.2.4 são refeitas para o conjunto novo de baixo (cartão de descanso, "Anterior" e
  "Próximo"), com este aceite.

### 14.5 Esboço

O protótipo aprovado é a referência. Este esboço só registra a estrutura.

```
+------------------------------------+
| X   Treino A   Exercicio 2 de 8    |
|                        [ Concluir ]|
| ====== ====== ------ ------ ------ |  barra de progresso
+------------------------------------+
|  Supino reto com halteres          |
|  4 series de 10                    |
|  +------------------------------+  |
|  |     (desenho do passo 1)     |  |
|  |  Passo 1 de 3                |  |
|  |  Deite no banco com os pes   |  |
|  |  no chao...     [Como fazer] |  |
|  +------------------------------+  |
|  1   [-] 10 [+]   [-] 20 kg [+] (ok)|
|  2   [-]  9 [+]   [-] 20 kg [+] (ok)|
|  3   [-] 10 [+]   [-] 21 kg [+] ( ) |  serie da vez
|  4   [-] 10 [+]   [-] 21 kg [+]  .  |
+------------------------------------+
|  Descanso  0:42   [ +30 s ] [Pular]|
|  ==========--------                |
|  [ Anterior ]         [ Proximo ]  |
+------------------------------------+
```

```
 Feito numa serie que nao e a ultima
     -> grava, comeca o descanso, fica na pagina
 Feito na ultima serie do exercicio
     -> grava, comeca o descanso, aviso "X concluido"
     -> ha outro exercicio com serie a fazer?
          sim -> vai para a pagina dele (o descanso continua embaixo)
          nao -> fica
 Anterior, Proximo ou deslizar
     -> qualquer pagina, a qualquer hora
 Leitor de tela ligado
     -> nao avanca sozinho; anuncia o fim do exercicio
 X no topo
     -> sai da tela; o treino fica em andamento
```

### 14.6 Versão e etapas

**Tudo na v1.13.0, em duas frentes paralelas, com uma saída combinada (P79).** A página funciona
sem desenho (exercício sem ilustração), e o boneco não depende da página. **A saída:** se o novo
portão visual não for aprovado na primeira apresentação, a v1.13.0 sai com as páginas e a
edição, sem ilustração, e o guia ilustrado passa a ser a v1.14.0, levando junto a migração e o
backup novo. Para a saída ser barata, a `catalogKey` fica na frente do boneco.

| Frente | Etapa | Entrega |
|---|---|---|
| Boneco | B1 | Motor com formas, larguras por vista, camadas, equilíbrio, travessia e enquadramento; vista de frente sem encurtamento; cadeira de máquina |
| Boneco | **Portão 2** | Os quatro exercícios da 14.1 na tela, para o usuário |
| Boneco | B2 | Encurtamento e ordem de profundidade (com parecer antes); os outros acessórios |
| Boneco | B3 | Os outros vinte exercícios, pose contra ficha, e os textos deles |
| Boneco | B4 | Dados: `catalogKey`, migração 13 para 14, backup 9, regra de casamento; escolha do catálogo no editor |
| Páginas | T1 | Repositório e domínio (14.8) |
| Páginas | T2 | A tela por páginas: topo, barra, tabela de séries, descanso, avanço, acessibilidade |
| Páginas | T3 | O cartão do guia com o desenho e o guia completo (depende de B1) |
| As duas | Fechamento | Folha de conferência aprovada, perfil com a jornada do modo treino refeita, APK, matriz, atualização real da v1.12.0 |

As etapas G1 a G5 da seção 9 ficam substituídas por estas.

**Riscos novos.**

| Risco | Tratamento |
|---|---|
| Redesenhar uma tela publicada há dias, com a lógica do descanso e do aviso dentro | Mesma rota e mesmo ViewModel de sessão; os testes do descanso, do aviso e do anúncio da v1.12.0 continuam passando sem mudança de regra; só muda o teste de layout, pelo aceite da 14.4 |
| "Mais caprichado" é gosto, e pode pedir mais de uma volta | Portão 2 com quatro exercícios; a saída combinada |
| Formas cheias feitas por código ficarem piores que os traços | Formas simples (segmento afilado e círculo na junta); o portão decide |
| Texto de peso que parece número e não é ("2x10 kg") | O menos e mais só aparece quando o texto é um número seguido, no máximo, de uma unidade só de letras; o resto fica com editar |
| Tabela de séries apertada em tela estreita | Quebra em duas linhas (14.4); teste de layout em 320dp com fonte 2.0 |
| Avanço automático desorientar | Não avança com leitor de tela; "Anterior" sempre à mão |

### 14.7 Decisões do usuário (2026-12-02)

O usuário aprovou o protótipo e todas as recomendações.

| # | Decisão |
|---|---|
| P79 | Boneco caprichado e páginas juntos na v1.13.0; se o boneco novo não for aprovado de primeira, as páginas saem antes, sem desenho |
| P80 | Repetições com menos e mais em cada série: o número é o que foi feito, gravado no treino do dia; a rotina não muda |
| P81 | Peso com menos e mais de 1 kg em cada série quando o texto é um número; quando não é, o texto com um editar. O peso continua texto livre no banco |
| P82 | Ao marcar a última série, a tela vai sozinha para o próximo exercício com série a fazer, com o aviso "X concluído" e o descanso continuando; com leitor de tela ligado, não avança sozinha |
| P83 | No cartão do guia o toque troca o passo; "Como fazer" abre o guia completo |
| P84 | Sem lista para pular direto: "Anterior", "Próximo", deslizar e a barra de progresso |
| P85 | Só a próxima série é marcada e só a última feita é desmarcada; repetições e peso de série feita podem ser corrigidos |
| P86 | Novo portão com quatro exercícios (supino reto, terra romeno, elevação lateral, cadeira extensora) antes dos outros vinte |
| P87 | Ao abrir a página, as repetições vêm da rotina e o peso de cada série vem do último treino concluído da rotina; o modo treino nunca altera a rotina |

Também decidido com o protótipo: o fechar do topo sai da tela e deixa o treino em andamento.

Revisa a P56 do ADR-0004 ("só marcar, sem digitar repetições e carga").

### 14.8 Detalhe da T1: repositório e domínio

A T1 **não tem tela.** A tela atual continua funcionando sobre ela, sem edição de regra.

**Domínio, Kotlin puro.**

1. **Texto do peso.** Uma função diz se o texto é numérico e outra soma ou subtrai.
   - É numérico o texto que, aparado, é um número (inteiro ou com uma vírgula ou um ponto
     decimal) seguido de nada ou de uma unidade **só de letras,** com ou sem espaço antes: "20",
     "20kg", "20 kg", "12,5 kg", "45 lb". Não é numérico: vazio, "corporal", "banda", "2x10 kg",
     "20 kg cada", "20-25 kg".
   - Somar ou subtrair devolve o texto **no mesmo formato:** mesma unidade, mesmo espaço, mesmo
     separador decimal e as mesmas casas ("12,5 kg" mais 1 dá "13,5 kg"). Conta em decimal exato,
     não em ponto flutuante.
   - Limites: não desce abaixo de zero e não passa de 999; no limite, o texto volta igual.
   - Texto que não é numérico não tem soma: a função devolve "não se aplica", e a tela mostra o
     editar.
2. **Valores de partida de uma série.** Dados o exercício, o número da série e as séries do
   último treino concluído da rotina: repetições, as do exercício na rotina; peso, o da mesma
   série do mesmo exercício no último treino; se lá houve menos séries, o da última feita desse
   exercício; se o exercício não aparece lá, o da rotina. **Série gravada sem peso no último treino
   não conta como peso:** a partida cai para o da rotina.
3. **Próximo exercício com série a fazer.** Dados os exercícios em ordem, as séries feitas e o
   índice atual: o primeiro índice diferente do atual, para a frente e dando a volta, que ainda
   tem série a fazer; ou nenhum.
4. **Normalização dos valores de uma série,** num lugar só e igual à do editor: repetições entre
   1 e 999; peso aparado, e em branco vira sem peso.

**Repositório do treino** (mesma trava, cada operação numa transação).

1. **Marcar** ganha os valores informados (repetições e peso), opcionais. Sem eles, o repositório
   grava os **valores de partida** do item 2, que ele mesmo calcula sob a trava: quem marca sem
   informar grava o mesmo que a página mostraria. Com eles, grava os informados, normalizados.
   Continua valendo tudo o mais: só a próxima série, descanso pela regra de sempre, um registro
   só para dois toques.
2. **Corrigir série feita** (operação nova): troca repetições e peso de uma série que existe,
   num treino **em andamento.** Não mexe na hora em que a série foi feita, nem no descanso, nem
   em outra série. Recusa: treino concluído ou inexistente, série que não existe.
3. **Séries do último treino concluído de uma rotina** (leitura nova, sobre a consulta que a aba
   Treino já usa para o último treino).
4. Desmarcar, descanso, concluir, desfazer o concluir e descartar: sem mudança.

No banco entra só uma atualização de repetições e peso de uma série. **Nenhuma mudança de
esquema;** `AppDatabase`, migrações e `BackupManager` não são tocados na T1.

**Mudança de comportamento que a T1 já traz, antes da tela nova:** marcar pela tela atual passa a
gravar o peso do último treino, e não o da rotina, quando há treino anterior. É a P87. Os testes
da v1.12.0 que afirmam "a série copia a carga da rotina" continuam valendo sem treino anterior;
os que mudarem por essa regra são listados na entrega.

**Testes.**

- Texto do peso: cada exemplo acima, nos dois sentidos; zero menos um; 999 mais um; decimal com
  vírgula e com ponto; unidade colada e separada; texto com espaços nas pontas; os não numéricos.
- Valores de partida: mesma série no último treino; menos séries no último treino; exercício
  ausente do último treino; sem último treino; repetições sempre da rotina.
- Próximo exercício: para a frente; dando a volta; nenhum; o atual é o único com série a fazer.
- Marcar: com valores, grava os informados e normalizados; sem valores, grava os de partida, com
  e sem treino anterior; dois toques na mesma série com valores diferentes gravam um registro.
- Corrigir: troca só repetições e peso; hora da série e descanso iguais antes e depois; recusa
  em treino concluído e em série inexistente; corrigida, a série aparece corrigida depois de
  concluir o treino e no backup exportado.
- Regressão: a suíte do repositório e das regras do treino da v1.12.0 passa, com as mudanças
  listadas.

**Aceite da T1:** os testes acima; nenhum arquivo de tela, de navegação, de banco ou de backup
alterado, fora a consulta nova no acesso ao banco do treino; sem dependência nova.

**Limite conhecido, aceito no desenho:** mudar o peso numa série não muda o valor de partida das
séries seguintes do mesmo treino; cada uma parte do que foi usado nela da última vez. Na vez
seguinte, todas partem do que foi feito hoje.

### 14.9 Revisão da B1 (2026-12-02)

Lida em `dev/forja` (commits 15450b5, 9b019fd e 0dbb285): **aprovada para o portão 2,** sem
ajuste que o segure, com um ajuste para a B2.

**Conforme a 14.1.** Larguras por segmento no domínio, uma tabela por vista; cabeça oval, mão,
pé com calcanhar; proporção de 7,7 cabeças. Formas cheias afiladas com círculo nas articulações,
cores opacas (o lado de trás é mistura sólida com o fundo), camadas na ordem pedida, halter com
anilhas e a mão por cima. Quadro por exercício, calculado no domínio, o mesmo em todos os passos,
com proporção entre 1 e 2. Vista de frente sem encurtamento, e o modelo recusa pose de frente que
não seja em pé. A cadeira de máquina entrou como acessório e como apoio: quadril no assento,
costas no encosto e joelho no eixo do aparelho, que é um ponto de postura da ficha.

**As três regras têm teste.** Equilíbrio: com os pés como único apoio, o centro de massa cai
entre o calcanhar e a ponta. Travessia: tronco, pescoço, cabeça e pernas, com a largura da forma,
não entram no banco, no assento nem no encosto além da folga de contato. Enquadramento.

**Terra romeno, passo 3.** A cabeça continua à frente dos pés, e isso está certo: com o tronco
inclinado e o quadril para trás, é o que acontece num corpo de verdade. O que não podia era o
corpo cair para a frente, e não cai: pela conta refeita nesta revisão, o centro de massa fica
sobre os pés nos três passos, e no passo 3 perto do calcanhar. Se o usuário voltar a estranhar,
a resposta é inclinar menos o tronco, não mexer na regra.

**Ajuste para a B2, antes de qualquer outro exercício de frente: limites por vista.** Na vista de
frente os mesmos campos da pose mudam de sentido (o ângulo do ombro e o do quadril passam a ser
abertura para o lado), mas os limites conferidos são os da vista de lado; a abertura do quadril
aceita hoje vai muito além do que um corpo faz. Os limites passam a ser uma tabela por vista,
como as larguras. Não segura o portão porque a elevação lateral está dentro de qualquer faixa
razoável.

**Para o parecer do encurtamento (B2):** decidir se a pose de frente ganha campos próprios em vez
de reaproveitar os da vista de lado com outro sentido.

**Não cobertos pela regra de travessia,** por decisão: braços, mãos, pés e halteres contra o
aparelho, e o braço da máquina contra o corpo. Ficam para a conferência visual de cada exercício.

### 14.10 Revisão da T1 (2026-12-02)

Lida linha a linha em `dev/forja` (commits 894848c, aa8600b, 2ef532b e e6d0770): **aprovada com
um ajuste,** que é a decisão abaixo.

**Conforme a 14.8.** Texto do peso em decimal exato, devolvendo o mesmo formato, entre 0 e 999,
e "não se aplica" para texto que não é número. Valores de partida e normalização em funções
puras. Próximo exercício com série a fazer, para a frente e dando a volta. No repositório: marcar
aceita os valores e, sem eles, grava os de partida, calculados sob a trava; corrigir série feita
troca só repetições e peso, em treino em andamento; leitura das séries do último treino
concluído. No acesso ao banco entrou uma atualização de duas colunas. Sem esquema, migração,
backup ou tela alterados, e sem dependência nova. Nenhum teste da v1.12.0 mudou pela P87.

**Ajuste e decisão: série sem peso no último treino.** Como entregue, a série de hoje partia sem
peso, sem olhar a rotina. Decisão: **parte do peso da rotina.** Todo treino feito na v1.12.0
gravou o peso que a rotina tinha na hora; quem treinou sem peso cadastrado e depois cadastrou o
peso na rotina abriria a página nova e veria a série vazia, com o peso que acabou de cadastrar
ignorado. O caso contrário (apagar o peso de propósito na página e querer que ele continue vazio
na vez seguinte, com peso na rotina) é raro e se resolve apagando na rotina. O teste que afirma
o comportamento antigo passa a afirmar o novo.

**Observação, sem pedido.** Um texto com número acima de 999 conta como numérico, mas o menos e
mais não sai do lugar. Na tela (T2), esse caso mostra o editar, como texto que não é número.

### 14.11 Capturas do portão 2: regras de desenho para a B2 (2026-12-02)

Vistas as capturas da cadeira extensora e do terra romeno (tema claro, 360dp). O supino e a
elevação lateral não têm sobreposição a corrigir. Regras:

**Aparelho de máquina.**

- **Nenhuma peça da estrutura nasce de uma articulação do corpo.** O eixo onde o braço do
  aparelho gira é sustentado por uma peça que sai da armação do assento, e não por uma coluna
  que desce do joelho ao chão. A base e a coluna central seguram o assento.
- **Camadas:** toda a estrutura (base, colunas, assento, encosto, suporte do eixo e o braço que
  leva o rolo) fica na camada do aparelho, atrás do tronco e dos membros da frente. Na frente da
  perna só aparece o **rolo.**
- **Rolo encostado, sem entrar:** o rolo fica tangente à frente da perna, perto do tornozelo; a
  distância do centro dele ao eixo da perna é a meia-largura da perna naquele ponto mais o raio
  do rolo. Vale nos três passos.
- **Alça:** desenhada na frente, com a mão por cima e um pedaço dela aparecendo além da mão, para
  ler como "segurando". O braço da frente passar por cima da coxa está certo: é a ordem das
  camadas.

**Contato sem sobreposição, regra geral, com teste.** O que a ficha diz que encosta no corpo ou
passa rente a ele (rolo, halter rente à perna) fica tangente à forma do corpo, sem cobri-la:
distância igual à soma das meias-larguras, com a folga de contato. A regra de travessia da 14.1
passa a incluir o rolo contra a perna.

**Terra romeno.** Não há travessia: o braço da frente passa na frente da perna, o que está
certo. O que se corrige é o halter por cima do joelho nos passos 2 e 3: "rente às pernas" é à
frente delas e encostado, não em cima. A mão com o halter inteiro (as duas anilhas) fica à
frente da linha da perna, tangente a ela ou com folga pequena. O equilíbrio é conferido de novo
depois da mudança.

### 14.12 Revisão da T2: a tela por páginas (2026-12-02)

Lida em `dev/forja` (commits 6917b42, aa10d81 e a1ffab4): **aprovada com dois ajustes.** O
ViewModel e a tabela de séries foram lidos linha a linha; da tela, o topo, a página, a barra de
progresso e o começo da parte presa embaixo.

**Aderente à 14.2 e à 14.4.** Mesma rota e mesmo ViewModel de sessão; o aviso do descanso com a
tela fora, o anúncio do descanso e o relógio do descanso passaram para a tela nova sem mudança
de regra. Topo com sair (deixa o treino em andamento), posição, "Concluir" com desfazer e
"Descartar" no menu. Uma página por exercício; o descanso, o aviso "X concluído" e "Anterior" e
"Próximo" presos embaixo, fora da página. Só a série da vez marca e só a última feita desmarca.
Peso com menos e mais só quando o texto é número e algum passo muda algo; senão, editar. Área de
toque de 48dp com desenho menor. Avanço só sem leitor de tela; com as animações do sistema
desligadas, troca seca. O que a pessoa ajustou e não gravou fica só na tela e sobrevive à
recriação. O cartão do guia está sem desenho, como previsto para antes da T3.

**Ajuste 1: marcar grava o que a pessoa ajustou, não a última cópia da tela.** O ajuste de uma
série por fazer é guardado na hora, mas o toque em "Feito" lia os números da última cópia que a
tela recebeu, que pode estar um toque atrás: mais um no peso e "Feito" em seguida podia gravar o
peso antigo. A marcação lê primeiro o ajuste guardado. É a mesma classe de defeito do aviso do
descanso na v1.12.0 (ADR-0004, 5.2.3): decisão tomada pela cópia da tela.

**Ajuste 2, e decisão sobre a largura da tabela.** Com 48dp de toque nos quatro menos e mais, a
tabela só cabia numa linha a partir de cerca de 380dp; em 360dp, com "20 kg", quebrava em duas.
O protótipo aprovado tem 390 de largura e mostra uma linha. Decisão:

- **A área de toque fica em 48dp e as áreas não se sobrepõem.** Sobrepor o toque de 48 a um
  desenho de 40 faria o mais das repetições e o menos do peso, que são vizinhos, disputarem o
  mesmo dedo.
- **A tabela tem de caber numa linha em 360dp com fonte normal,** com repetições de dois
  algarismos e peso como "20 kg": 360dp é a largura mais comum de telefone. O caminho é
  encolher o texto, não o toque: a unidade do peso vai embaixo do número, em letra menor, em vez
  de ao lado. Nenhuma informação sai da tela.
- **As duas linhas continuam** como saída para tela mais estreita ou fonte maior (14.4).
- Teste de layout em 360dp com fonte normal afirmando uma linha.

**Não conferido por esta revisão:** se o leitor de tela anuncia de fato "Exercício 2 de 8" ao
trocar de página (a região viva está dentro de um título agrupado) e o aviso "X concluído". Não
há passagem com leitor de tela de verdade neste projeto; fica registrado como risco.

### 14.13 Teste da T2 no emulador: regras de correção (2026-12-03)

O comportamento foi aprovado no emulador (páginas, tabela, partida do peso, avanço, descanso,
aviso com a tela fora, paisagem, tema escuro, regressão da v1.12.0). O leitor de tela de verdade
anuncia a troca de página e o aviso de exercício concluído: o risco registrado na 14.12 não se
confirmou. **Reprovado o layout em 320dp com fonte 2.0.** Regras, vistas as capturas:

**Tela estreita com fonte grande (320dp com fonte 2.0).** Princípio: nada é cortado e nenhuma
palavra quebra no meio; quando não cabe, o elemento desce de linha ou vira ícone.

- **Topo em duas linhas:** em cima, sair, "Concluir" e o menu; embaixo, na largura toda, o nome
  da rotina (uma linha, com reticências) e "Exercício 2 de 6" inteiro.
- **Descanso:** o tempo nunca é cortado. O tempo tem a sua largura garantida; se "+30 s" e
  "Pular" não cabem ao lado, descem para a linha de baixo (a regra da 5.2.4 do ADR-0004).
- **"Anterior" e "Próximo":** se algum rótulo não cabe inteiro numa linha, os dois viram só a
  seta, com 48dp e o nome para o leitor de tela.
- **Tabela em duas linhas:** sem o cabeçalho das colunas, que deixa de corresponder a elas. Cada
  valor leva a sua legenda embaixo, em letra menor: "repetições" sob o número de repetições, e a
  unidade (ou "peso") sob o do peso.

**O anúncio do descanso não ocupa lugar na tela.** A linha "Descanso de 25 s começou" existe
para o leitor de tela e não está no protótipo; deixa de ser visível, e o anúncio do início e do
fim continua, conferido de novo com o leitor de tela de verdade.

**O número anunciado é a duração do descanso pelos dados,** e não o que falta no relógio: o fim
gravado menos a hora em que a série que o abriu foi marcada. Com a troca de página entre a
marcação e o anúncio, o relógio já tinha andado e o anúncio dizia 24 s para um descanso de 25.
Isto refina a regra da 5.2.4 do ADR-0004: continua proibido usar o "agora" que a tela guarda, e
o dado gravado é melhor que o relógio. Descanso que já não corre continua sem anúncio.

**"Concluir" em destaque quando não falta série:** passa de botão de texto a botão cheio.

**Aviso de exercício concluído sem gênero:** "Concluído: `<nome>`".

**Cartão do guia sem ilustração:** sem o título repetido; só o começo do texto e o botão "Como
fazer", com o ícone de informação. Os pontos de passo entram com o desenho, na T3.

**Menos e mais.** O número do peso deixa de ser tocável (o toque na borda dele diminuía o peso).
Para mudanças grandes, **segurar o menos ou o mais repete o passo.** Peso que não é número
continua com o editar. No limite (1 repetição, 0 kg, 999) o botão fica desligado de verdade: não
responde, aparece apagado e é dito como desligado.

**Leitor de tela.** O peso é lido com o que é e de qual série ("Peso da série 2: 22 kg"), nunca
só o valor. Depois de trocar de página, o foco não para num elemento chamado só "Página".

**Diferenças para o protótipo.** As cores continuam vindo do tema, para o tema escuro funcionar.

| Diferença | Decisão |
|---|---|
| Azul mais acinzentado que o do protótipo | Fica o primário do tema |
| Cartão de descanso azul-marinho com rótulo e barra azul-claros | Fundo no papel escuro neutro do tema; **rótulo e barra no azul claro do tema** (o primário invertido); rótulo só "DESCANSO", sem o nome do exercício, que vai na leitura do leitor de tela |
| "Pular" branco com texto escuro | Entra, com as cores invertidas do tema |
| Linha do anúncio acima do cartão | Sai da vista (acima) |
| "Como fazer" sem ícone e sem pontos de passo | Ícone entra agora; pontos na T3 |
| Faixa de baixo com fundo diferente do da página | Passa a ter o fundo da página |
| Linhas da tabela mais altas (58dp contra 52dp) | A unidade vai ao lado do número quando cabe numa linha (largura a partir de cerca de 380dp) e embaixo quando não cabe (360dp); a linha mais alta em 360dp é o preço dos 48dp de toque |
| Nome da rotina no topo, e não "Treino A · Segunda" | Fica o nome da rotina, que é o dado do usuário |
| Menu no topo | Fica: é onde está "Descartar treino" |

**Conferência da entrega da 14.13 (2026-12-03).** Lida em `dev/forja`, commits ff4a189, 2b2b6ca e
761c5ba: **conforme.** A tabela escolhe entre três formas medindo o texto (unidade ao lado,
unidade embaixo, duas linhas sem cabeçalho e com legendas); o número do peso não é tocável;
segurar o menos ou o mais repete o passo e para no limite, onde o botão é desligado também para
o leitor de tela. O topo passa a duas linhas quando a posição não cabe; "Anterior" e "Próximo"
viram setas quando um rótulo não cabe; "Concluir" fica cheio quando não falta série. A duração
anunciada sai do fim gravado menos a hora da série que abriu o descanso. O anúncio do descanso
ficou fora da vista, numa área mínima com texto transparente: **se o leitor de tela de verdade
continua anunciando início e fim é o que o reteste no emulador tem de confirmar.** As duas
ressalvas da 14.12 (marcar pelo ajuste guardado e a largura em 360dp) já tinham entrado antes.

**Reteste com o leitor de tela de verdade (2026-12-03).** Confirmado: o foco depois de trocar de
página vai ao cabeçalho nos dois sentidos; o anúncio do descanso, fora da vista, continua
falado; o ruído de valores soltos acabou. Três decisões:

1. **O nome do exercício é dito duas vezes na troca de página** (o anúncio da troca e o foco no
   cabeçalho, cerca de 4 s). Aceito; limite conhecido. Mexer arriscaria o foco que ficou certo.
2. **O valor depois de menos e mais** passou a ser estado do botão, lido com o botão em foco. O
   emulador não dá o foco do leitor por comando, e não houve teste com dedo: **não confirmado.**
   Aceito como risco registrado, sem anúncio explícito, que tenderia a falar duas vezes. É o
   primeiro item a conferir quando houver aparelho com dedo.
3. **Teclado:** menos e mais não recebiam foco próprio. Pedido, pequeno: cada um aceita foco de
   teclado e dá um passo com Enter ou Espaço, sem mudar o toque nem o segurar. Se a mudança
   mexer no gesto ou no foco do leitor de tela já aprovado, não entra e vira limite conhecido.

### 14.14 Decisões do usuário (2026-12-03)

| # | Assunto | Decisão |
|---|---|---|
| Portão 2 | Os quatro exercícios com o boneco novo | **Segue.** A saída combinada da P79 não é usada: o guia ilustrado fica na v1.13.0 |
| P88 | Peso alterado numa série, no mesmo treino | **Fica como está:** não é copiado para as séries seguintes |
| R6 (14.13) | Número do peso | **Fica como está:** não é tocável; segurar o menos ou o mais repete o passo |

Liberado até o fechamento: correções da 14.11, T3, B3, B4, testes, lint e fechamento. Merge, tag
e publicação continuam só com aprovação do usuário.

**A etapa B2 da 14.6 deixa de existir como etapa.** O que era dela se reparte: as correções da
14.11 vão sozinhas; cada acessório novo entra no lote da B3 que precisa dele; o encurtamento
entra antes do último lote (14.17).

### 14.15 Detalhe da B4: dados e escolha do catálogo

**B4a, regra de casamento, primeiro e sozinha.** É domínio puro, não toca no banco, e a T3
depende dela. Entra antes da T3.

`domain/guide/GuideMatch` (nome sugerido):

- `NO_ILLUSTRATION = "-"`: o valor reservado. **Não cabe no formato da chave** (`KEY_FORMAT`), então
  nunca coincide com uma entrada; um teste afirma isso.
- `normalize(nome)`: minúsculas sem depender do idioma do aparelho, sem acento, sem espaço nas
  pontas, espaços seguidos viram um.
- `resolve(nome, catalogKey): GuideEntry?`

| `catalogKey` | Resultado |
|---|---|
| nulo | a entrada cujo nome normalizado é **igual** ao nome normalizado do exercício; sem igual, nenhuma |
| `"-"` | nenhuma |
| chave que existe no catálogo | essa entrada, qualquer que seja o nome |
| qualquer outro valor | nenhuma, **e o valor fica guardado** (não cai para o nome) |

- `state(nome, catalogKey)`, para o editor: automático com entrada, automático sem entrada,
  escolhido, sem ilustração, chave desconhecida.
- **Sem apelidos nesta versão.** A seção 5 previa nome e apelidos; não há lista de apelidos
  aprovada, e os nomes do catálogo são os do app (P77). Quem usa outro nome escolhe à mão.
- Testes: as quatro linhas da tabela; maiúsculas, acentos e espaços; nome parecido não casa
  ("Supino reto" não acha "Supino reto com halteres"); dois nomes do catálogo nunca normalizam
  para o mesmo texto; nenhuma chave do catálogo é o valor reservado.

**Colunas.** `catalogKey`, texto, pode ser nulo, sem valor padrão, em `exercise_item` e em
`saved_exercise`. Nulo quer dizer automático pelo nome.

**Migração 13 para 14.** `Migration13To14`, manual, no molde da 12 para 13: dois
`ALTER TABLE ... ADD COLUMN catalogKey TEXT`. Nenhuma linha muda, nenhuma tabela é recriada.
Banco na versão 14, com o `14.json` exportado. Testes, no molde dos da 12 para 13: as linhas
existentes continuam iguais e com a coluna nula; o formato resultante é o `14.json`; a cadeia
inteira desde a versão 1; banco migrado e banco restaurado de um backup 8 dão o mesmo resultado.

**Backup 9.** `SCHEMA_VERSION = 9`, `DATABASE_VERSION = 14`. O campo `catalogKey` nos exercícios
da rotina e nos salvos, seguindo o que já se faz com a carga, que também pode ser nula.

- Ler a versão 8 ou anterior deixa nulo. **O campo só é lido quando a versão do arquivo é 9 ou
  mais:** um arquivo 8 com o campo posto à mão é ignorado.
- Valor aceito na leitura: o reservado, ou um texto no formato da chave com até 64 caracteres,
  **exista ou não no catálogo** (chave desconhecida é preservada). Qualquer outra coisa vira
  nulo.
- A versão anterior do app recusa o arquivo 9, como já acontece a cada mudança.
- Testes: ida e volta com chave, com o reservado, com nulo e com chave desconhecida; leitura da
  8; a 8 adulterada; valor fora do formato; arquivo 10 recusado.

**Cópia.** `ExerciseFields` ganha `catalogKey: String? = null` **depois de `guide`** (há chamadas
por posição; o campo novo é sempre passado pelo nome). `of(item)`, `of(saved)` e `toItem` levam o
campo, e `normalized()` o limpa (vazio vira nulo). Com isso a chave acompanha os mesmos caminhos
do "Como fazer": duplicar a rotina, salvar para reutilizar, aplicar um salvo e o exercício de
uma rotina ainda não gravada. Os `updateFields` dos dois DAOs e o `add` e o `update` dos
repositórios passam a gravar o campo. Um teste por caminho.

**Renomear não apaga a chave.** Com chave escolhida, o guia continua depois de trocar o nome; é
para isso que a coluna existe. Com nulo, trocar o nome refaz o casamento.

**Escolha no editor.** O exercício é editado no diálogo que já existe (`ExerciseItemDialog`),
usado para o exercício da rotina e para o salvo. **Sem rota nova.**

- **No diálogo,** abaixo do "Como fazer": uma linha "Guia ilustrado" com o estado e a ação de
  escolher. Textos do estado: "Automático: `<nome da entrada>`", "Automático: nenhum encontrado",
  "`<nome da entrada>`", "Sem ilustração", "Sem ilustração (guia indisponível nesta versão)" para
  a chave desconhecida. O estado automático acompanha o nome enquanto ele é digitado. A escolha
  é guardada com os outros campos do diálogo e sobrevive a girar a tela. **Confirmar sem abrir a
  lista devolve a chave que o exercício tinha,** inclusive a desconhecida.
- **A lista:** diálogo de tela cheia por cima (`GuidePickerDialog`, em `ui/components`), com
  voltar, título "Guia ilustrado", campo de busca e as opções: "Automático (pelo nome)", "Sem
  ilustração" e as entradas do catálogo em ordem alfabética. A busca usa a mesma normalização e
  procura o trecho no nome; sem resultado, "Nenhum exercício encontrado". Tocar numa opção
  escolhe e fecha. O voltar do sistema fecha só a lista.
- **Escolher uma entrada com o campo do nome vazio preenche o nome.** Com nome já escrito, o nome
  não muda.
- **Acessibilidade:** a linha do diálogo é um nó só, lido "Guia ilustrado, `<estado>`", com a ação
  "Escolher guia ilustrado" e 48dp. Na lista, cada opção é de escolha única, com o estado
  "selecionado" dito pelo leitor, 48dp de altura mínima, nome inteiro em quantas linhas precisar
  (nada cortado em 320dp com fonte 2.0). O título é cabeçalho. O campo de busca tem rótulo.
- **Ver o guia a partir do editor e dos salvos fica fora da v1.13.0.** A seção 6 previa o guia em
  três lugares; ele entra no modo treino e na tela da rotina (14.16). No editor a pessoa vê o
  nome da entrada escolhida, não o desenho.
- **Primeiro corte, se apertar:** a busca (são 24 linhas).

**Arquivos prováveis.** `domain/guide/GuideMatch.kt`; `domain/ExerciseFields.kt`;
`data/local/entity/ExerciseItem.kt` e `SavedExercise.kt`; `data/local/Migration13To14.kt`;
`AppDatabase.kt`; `app/schemas/.../14.json`; `dao/ExerciseItemDao.kt` e `SavedExerciseDao.kt`;
`ExerciseRepository.kt`, `SavedExerciseRepository.kt`; `BackupManager.kt`;
`ui/routineeditor/RoutineEditorControls.kt`, `RoutineEditorViewModel.kt` e
`RoutineEditorScreen.kt`; `ui/components/GuidePickerDialog.kt`; textos num arquivo de recursos;
os testes correspondentes.

**Aceite.**

1. Atualizar da v1.12.0 com dados: nada some; os exercícios cujo nome é igual ao de uma entrada
   mostram o guia sem a pessoa fazer nada.
2. As quatro linhas da tabela de casamento, na regra e na tela.
3. Migração e backup com os testes acima passando.
4. Duplicar, salvar e aplicar levam a chave.
5. Editar outro campo de um exercício com chave desconhecida não apaga a chave.
6. Lista e linha do diálogo em 320dp com fonte 2.0, paisagem, dois temas e leitor de tela.
7. `workout_session` e `workout_set` sem mudança; nenhuma dependência nova.

### 14.16 Detalhe da T3: o desenho na página e o guia completo

Depende da B4a. Enquanto as colunas não chegam, a tela resolve o guia com a chave nula (só pelo
nome); quando a B4 entra, passa a chave do exercício, sem outra mudança.

**De onde vem.** O ViewModel da sessão resolve o guia de cada exercício pela regra da 14.15 e o
põe no estado da página (`guide: GuideEntry?`). A tela não consulta o catálogo.

**Cartão com desenho** (exercício com entrada):

- em cima, a figura do passo atual, no quadro do exercício (o mesmo em todos os passos), com
  **altura máxima** (partida: 160dp em pé);
- "Passo n de N" e a frase do passo, **inteira,** sem reticências;
- embaixo, numa linha só: os **pontos de passo** à esquerda (um por passo, o atual cheio na cor
  primária) e o botão "Como fazer" à direita. Os pontos são decorativos;
- **tocar na figura ou no texto passa ao passo seguinte,** e do último volta ao primeiro. O
  botão "Como fazer" é um alvo à parte, fora da área que troca o passo;
- o passo de cada página é estado só de tela, guardado: sobrevive a girar e a ir e voltar entre
  as páginas. Começa no 1.

**Leitor de tela.** A área que troca o passo é um nó só: lê "Passo 2 de 3" e a frase, com a ação
"Próximo passo". A figura e os pontos ficam fora da leitura. O novo passo é dito como estado
do nó, **sem região viva** (a 14.13 mostrou que região viva na página gera ruído). Fica o mesmo
risco do menos e mais: a leitura depois do toque não se confirma sem dedo no aparelho.

**Sem ilustração** (sem entrada, "sem ilustração" ou chave desconhecida): o cartão da T2, sem
mudança: o começo do "Como fazer" do usuário e o botão. Sem pontos.

**Guia completo** (botão "Como fazer"):

- com entrada: diálogo de tela cheia, **sem rota nova** (`ExerciseGuideDialog`, em
  `ui/components`): fechar e o nome do exercício no topo; o conteúdo que já existe
  (`GuideContent`: passos com figura, dicas, erros comuns); **"Minhas anotações"** com o "Como
  fazer" do usuário, quando houver; o aviso fixo por último. Rola na vertical;
- sem entrada: o diálogo pequeno da v1.12.0, como está;
- o mesmo componente passa a abrir na **tela da rotina** (a lista antes de iniciar o treino), que
  hoje abre o diálogo pequeno;
- **o descanso continua visível:** o guia cobre a tela, então, enquanto um descanso corre, o guia
  mostra o tempo que falta (só o tempo, sem botões), com a mesma leitura de relógio da tela.
  O diálogo pertence à mesma tela: as regras do aviso do descanso com a tela fora não mudam, e
  os testes delas continuam passando sem alteração.

**Tamanhos.**

- **360dp, fonte normal, três séries, sem descanso:** a figura inteira e a tabela inteira cabem
  sem rolar. Se não couber com 160dp, volta para mim com a medida.
- **320dp com fonte 2.0:** nada cortado; a frase quebra em quantas linhas precisar; se pontos e
  botão não cabem na mesma linha, o botão desce. A página rola, e **a série da vez continua
  sendo trazida para a vista** (o aceite da 14.4 vale: durante o descanso, a série da vez e o
  "Feito" visíveis e tocáveis, mesmo que a figura saia da vista).
- **Paisagem:** o cartão à esquerda e as séries à direita, como já está; a figura limitada pela
  altura. No guia completo, figura à esquerda e texto à direita em cada passo.
- **Dois temas:** cores do tema; nada com fundo próprio.

**Desempenho.** A geometria da pose é calculada uma vez por passo mostrado, não a cada quadro; as
páginas vizinhas que o componente de páginas mantém prontas não recalculam ao deslizar.

**Arquivos prováveis.** `ui/workout/WorkoutSessionViewModel.kt` (o guia no estado);
`ui/workout/WorkoutSessionScreen.kt` (o cartão); `ui/components/GuideStepCard.kt`;
`ui/components/ExerciseGuideDialog.kt`; `ui/components/GuideContent.kt` (anotações, paisagem);
`ui/workout/WorkoutRoutineScreen.kt`; textos em `strings_workout_pages.xml`; os testes.

**Aceite.**

1. Exercício com entrada: desenho, "Passo 1 de N", frase e pontos; o toque avança e dá a volta;
   girar mantém o passo.
2. Exercício sem entrada: cartão e diálogo iguais aos da T2 (os testes da T2 passam sem mudança).
3. Guia completo: todos os passos, dicas, erros, anotações do usuário e o aviso; tempo do
   descanso visível enquanto corre.
4. Os quatro tamanhos acima, em captura, e o leitor de tela de verdade (página, cartão, guia
   completo, e o anúncio do fim do descanso com o guia aberto; se este último não for dito,
   volta para mim e pode virar limite conhecido).
5. Testes do descanso, do aviso e do anúncio da v1.12.0 e da T2 sem mudança de regra.
6. Toda entrada do catálogo tem os seus textos ligados (teste), para o cartão nunca aparecer com
   frase vazia.

### 14.17 Parecer da B3: os outros vinte exercícios

**Aprovado, em seis lotes, com o encurtamento só na vista de frente e só antes do último lote.**

**Encurtamento: entra, na forma mínima.** Dos vinte, só dois são de frente (crucifixo invertido e
abdutora), e nos dois há segmento apontando para quem vê: o tronco inclinado no primeiro, as
coxas no segundo. Sem encurtamento os dois saem errados. Os dezoito de lado não precisam.

- **Modelo.** Na vista de frente os ângulos que já existem continuam no plano do desenho
  (abertura para os lados). A pose ganha, opcional, o **ângulo de profundidade** do tronco e de
  cada segmento de braço e de perna: quanto ele sai do plano, positivo para perto de quem vê.
  Padrão zero.
- **Comprimento aparente:** comprimento vezes o cosseno do ângulo de profundidade. **A largura
  não muda.** Segmento com comprimento aparente menor que a própria largura aparece como a
  junta: é a coxa vista de ponta na abdutora.
- **Ordem de profundidade:** cada segmento tem a profundidade do seu meio (soma dos comprimentos
  vezes o seno, a partir do quadril). Na vista de frente desenha-se do mais longe para o mais
  perto; empate mantém a ordem fixa de hoje. A camada do aparelho continua declarada.
- **Só na vista de frente.** Na vista de lado a profundidade não existe, e um teste afirma que
  nenhuma pose de lado a declara.
- **Limites por vista** (a pendência da 14.9). De lado, os de hoje. De frente: o ângulo no plano
  é conferido contra os limites de abertura (ombro e quadril para o lado), e a diferença de
  profundidade entre um segmento e o anterior contra os limites de flexão que a vista de lado
  já usa.
- **Testes:** com profundidade zero, os pontos e a ordem são **idênticos** aos de hoje (a
  elevação lateral não muda um ponto); a regra do cosseno; a ordem (no crucifixo invertido, a
  cabeça à frente do tronco); os limites de frente; equilíbrio e enquadramento valem com o
  comprimento aparente.
- **Risco, e a saída.** Tronco inclinado visto de frente é a pose mais difícil de ler num boneco
  esquemático. Se a captura do crucifixo invertido não se ler, volta para mim antes de qualquer
  outra tentativa: a alternativa é mudar a vista na ficha, e ficha é do usuário.

**Critérios de aceite por exercício** (a 3.3, com o que a 14.1 e a 14.11 acrescentaram):

1. Chave, nome, vista e acessórios **iguais aos da ficha;** o número de passos da pose é o da
   ficha e o dos textos.
2. Textos do app iguais aos da ficha, palavra por palavra, e ligados à chave.
3. **Posição inicial e final** da ficha reconhecíveis no primeiro e no último passo de ida.
4. **O que fica parado, parado por construção:** a função que monta as poses do exercício recebe
   como parâmetro só as articulações que a ficha diz que se movem; o resto é igual em todos os
   passos.
5. **Os três pontos de postura:** cada um visível na pose ou dito no texto; o comentário da
   entrada diz qual, ponto por ponto.
6. O destaque (cor primária) é o membro que a ficha diz que trabalha.
7. Testes do modelo passando: limites da vista, apoios declarados, equilíbrio quando os pés são
   o único apoio, travessia, contato sem sobreposição (14.11), mão no acessório, enquadramento.
8. Exercício de um lado só ou alternado: os dois lados declarados separados, e o lado parado
   igual em todos os passos.
9. Captura na tela de conferência em 360dp e em 320dp com fonte 2.0, nos dois temas: o membro
   que trabalha não fica escondido por outro nem pelo aparelho.

A lista das 24 chaves fica presa por teste quando o último lote entrar: chave publicada não muda.

**Acessório e apoio novos entram com o lote que precisa deles,** cada um com a sua regra de
apoio testada, e os de máquina seguem a 14.11 (estrutura atrás, só a almofada na frente e
tangente, nada nasce de articulação).

| Lote | Exercícios | O que o motor ganha |
|---|---|---|
| 1 | Rosca direta; rosca martelo; rosca alternada; supino com halteres, pegada neutra; tríceps testa com halteres; tríceps francês com halter | Só o apoio "sentado no banco". Sem mexer no desenho |
| 2 | Remada unilateral no banco; agachamento búlgaro com halteres; elevação de quadril com halter no banco | Apoios no banco: mão e joelho; pé de trás; costas na borda |
| 3 | Supino inclinado com halteres; desenvolvimento sentado com halteres; agachamento goblet com kettlebell | Banco inclinado; kettlebell |
| 4 | Elevação de joelhos pendurado no espaldar; panturrilha unilateral com halter; roda abdominal | Barra fixa ou espaldar, com o apoio "pendurado pelas mãos"; roda; apoio num pé só; joelhos no chão |
| 5 | Flexora sentada; puxada frontal; remada baixa sentada | Cadeira com o rolo atrás da perna; cabo com barra ou puxador. **Depois das correções da 14.11** |
| 6 | Crucifixo invertido com halteres; abdutora | Encurtamento e limites de frente; cadeira vista de frente |

A ordem vai do que reaproveita tudo ao que mais pede do motor: os primeiros lotes rendem
exercícios cedo e o risco maior fica para o fim, onde uma volta custa dois exercícios e não
vinte. Cada lote é entregue inteiro e passa por mim (pose contra ficha, pela leitura) e pela
captura antes do seguinte ser juntado.

### 14.18 Sequência entre as duas frentes

Um Gradle por vez. O que se ganha em paralelo vem de **não mexer nos mesmos arquivos** e de
**turnos curtos.**

**Separação de arquivos, antes de tudo.**

- Os exercícios novos entram em **arquivos novos** do catálogo, um por lote; o `GuideCatalog`
  só soma as listas. As quatro entradas atuais ficam onde estão enquanto as correções da 14.11
  mexem nelas.
- A ligação dos textos (`GuideTexts`) sai do arquivo do `GuideContent` para um arquivo próprio,
  no primeiro commit da B3: a T3 mexe no `GuideContent` e a B3 na ligação.
- Lote que mexe no desenho ou nas regras (do 2 em diante) só começa depois de as correções da
  14.11 estarem juntadas.

**Ondas.**

| Onda | Frente das páginas e dos dados | Frente do boneco | Teste |
|---|---|---|---|
| 1 | Correções da 14.11; B4a | Separação dos arquivos; lote 1 | |
| 2 | T3 | Lotes 2 e 3 | Reteste da 14.11; captura do lote 1 |
| 3 | B4 (colunas, migração, backup, escolha) | Lotes 4 e 5 | T3 nos tamanhos e com o leitor; captura dos lotes 2 e 3; testes extras de migração e backup |
| 4 | Correções dos testes; preparo do fechamento | Encurtamento; lote 6 | B4; captura dos lotes 4, 5 e 6 |
| Fechamento | Folha de conferência dos 24 nos dois temas para o usuário; perfil; tamanho do APK; matriz; atualização real da v1.12.0 | | |

**Turnos.** Durante o trabalho, cada frente roda só os testes do que mexeu (os do boneco são de
JVM e rápidos); a suíte inteira e o lint, uma vez por entrega. Quem está ajustando pose olhando
a tela agrupa os ajustes antes de pedir a vez.

**O que não se paraleliza.** A B4 depois da T3 na mesma frente, porque as duas mexem no estado
do exercício; e o lote 6 por último.

### 14.19 Revisão da entrega da 14.11 (2026-12-03)

Lida em `dev/forja`, commits 0e208b7 e 6f918e1, e vistas cinco capturas (extensora no tema
claro, passos 1 a 3, e no escuro, passos 1 e 2; terra romeno no claro, passos 2 a 4).
**Aprovada, sem correção obrigatória.**

- **Cadeira extensora.** Nenhuma peça nasce do joelho: o eixo é sustentado por uma peça que sai
  da armação, sob a frente do assento. Base, coluna, assento, encosto, suporte do eixo, braço do
  rolo e haste da alça estão na camada do aparelho; na frente da perna só o rolo, e a alça na
  frente com um pedaço além da mão. O rolo é tangente: a meia-largura da perna no ponto mais o
  raio. O eixo fica escondido atrás do joelho, e está certo: é o joelho alinhado com o eixo.
- **Terra romeno.** Nos passos 2 e 3 as duas anilhas ficam à frente da linha da perna, rentes,
  e não mais por cima do joelho.
- **Regra de contato, com teste.** A pose declara os contatos (o rolo; o halter marcado como
  rente às pernas) e a conferência exige: à frente da forma, sem entrar (tolerância de 0,002) e
  com folga de no máximo 0,01. O rolo entrou também na travessia das pernas.

**Observações, sem pedido.**

1. **O pé encosta de leve no rolo** no passo dobrado. O pé continua fora da regra de travessia
   (limite já registrado na 14.9); na captura lê-se como rolo no tornozelo. Aceito.
2. **Terra, passos 1 e 4 (em pé):** o halter aparece em parte sobre a coxa. A 14.11 pedia os
   passos 2 e 3, e o texto diz "à frente das coxas". Fica como está; se o usuário reparar na
   folha de conferência, a correção é marcar o halter como rente também em pé e conferir o
   equilíbrio.
3. **Para o lote 5:** o contato do rolo é sempre conferido como "à frente da perna". A flexora
   tem o rolo atrás; a cadeira vai precisar dizer de que lado o rolo fica, e a regra passa a
   conferir o lado declarado.
4. **Equilíbrio sem margem:** o centro de massa do passo 3 fica a 0,023 do calcanhar. Dentro da
   regra, que continua sem margem (limite da 14.9).

### 14.20 Revisão da B4a (2026-12-03)

Lida em `dev/forja`, commit 1a64a16 (`GuideMatch` e o teste dele): **conforme a 14.15, sem
correção.** A tabela de casamento, o valor reservado fora do formato da chave, a normalização
sem depender do idioma do aparelho e os cinco estados do editor estão como descritos, cada um
com teste.

Duas notas para a B4, que grava e lê a coluna:

1. **Texto vazio na chave é tratado como chave desconhecida** pela regra. Quem grava (o
   `normalized()` do `ExerciseFields`) e quem lê o backup têm de transformar vazio em nulo antes,
   como a 14.15 já pede.
2. **Espaço que não quebra linha no meio do nome** não é tratado como espaço pela normalização.
   Não vem do teclado; nome colado com ele não casa sozinho, e a pessoa escolhe à mão. Aceito.

### 14.21 Três defeitos de gravidade baixa achados por teste (2026-12-03)

| # | Defeito | Decisão |
|---|---|---|
| N1 | "Feito" seguido de mais um perde o mais um | Corrigir |
| N2 | Com o relógio do aparelho posto para trás entre duas séries, a hora que abre o descanso sai da série de maior hora, e não da última série feita | Corrigir: **a série que abriu o descanso é a de maior número do exercício do descanso** (é o que a 14.13 quis dizer), não a de maior hora |
| N3 | Com o relógio posto para trás entre dois treinos, "o último treino concluído" da rotina é o de maior hora de conclusão, e não o concluído por último | **Limite conhecido; não se corrige nesta versão** |

**Por que a N3 fica.** A regra é a da v1.12.0, publicada, e vale em dois lugares: a partida do
peso (P87) e o "último treino" da aba. Só erra se o relógio do aparelho voltar mais do que o
intervalo entre dois treinos da mesma rotina, que é de dias: na prática, só com a data mexida à
mão. O efeito é o peso de partida vir de um treino mais antigo, que a pessoa corrige no menos e
mais; nada se perde. **Nenhum dado novo na migração 13 para 14** por causa disto.

**Se um dia importar, a correção é barata e sem migração:** ordenar pelo id do treino em vez da
hora de conclusão. Só existe um treino em andamento por vez, então um treino novo só nasce
depois de o anterior estar concluído ou descartado, e a ordem de criação é a de conclusão. O
único caso em que diferem é desfazer o "Concluir" de um treino depois de já ter feito outro, que
a tela quase não permite. Não entra agora porque troca uma regra publicada, com os testes dela,
por um ganho que ninguém vai ver.

### 14.22 Revisão da onda 1: T3, N1 e N2, lote 1 (2026-12-03)

Lido em `dev/forja` até c3ddc33.

**T3 (17ea789, f4ab75e): aprovada, com um ajuste pequeno e a regra de tamanho decidida.**

Conforme a 14.16: o guia é resolvido no ViewModel (na sessão e na tela da rotina) e a tela não
consulta o catálogo; cartão com figura, passo, frase inteira, pontos e "Como fazer" numa linha,
com o botão descendo quando não cabe; o toque avança e dá a volta; passo guardado por página;
um nó só para o leitor, com a ação "Próximo passo" e sem região viva; sem entrada, o cartão e o
diálogo da T2; guia completo em tela cheia, com as anotações antes do aviso e o tempo do
descanso no topo; geometria calculada uma vez por pose.

- **Regra de tamanho, que substitui a da 14.16.** A medida mostrou que a figura e a tabela
  inteira não cabem juntas (faltam cerca de 19dp em 360 por 800 e 116dp em 360 por 640), e a
  altura do cartão depende do número de linhas da frase: nenhuma altura fixa da figura garante
  a tabela inteira. **O que tem de estar à vista sem rolar é a série da vez, com o "Feito",** e
  não a tabela toda. A figura fica em 160dp.
  - Em 360 por 800, fonte normal, ao abrir a página sem série feita e sem descanso: a figura
    inteira e a série da vez inteira estão à vista. O teste passa a **afirmar** isto.
  - Em 360 por 640: a série da vez inteira está à vista (a página se ajusta sozinha para isso,
    como já faz); a figura pode perder o topo. O teste afirma a série.
  - As outras séries aparecem rolando, e cada uma é trazida à vista quando chega a sua vez.
- **Ajuste.** Com o guia completo aberto no tema claro, os ícones da barra de status ficam
  brancos sobre fundo claro e somem (hora, bateria). A janela do diálogo tem de seguir o tema.
- **Observações.** O casamento é refeito para cada exercício a cada mudança de estado da tela
  (inclusive a cada passo do menos e mais segurado); é barato, mas dá para guardar os nomes do
  catálogo já normalizados. Em paisagem, o nome do exercício e a frase do passo saem da vista
  quando a página se ajusta à série da vez: aceito, a página rola. A leitura do passo depois do
  toque e o anúncio do fim do descanso com o guia aberto continuam por conferir com o leitor de
  tela de verdade (aceite 4 da 14.16).

**N1 e N2 (7b1b20a): conformes a 14.21.** A hora que abre o descanso vem da série de maior número
do exercício do descanso. O mais um tocado enquanto a série é gravada vai para o rascunho e
vira correção logo depois da gravação; daí em diante, ajuste nessa série é correção do gravado,
mesmo antes de a tela mostrá-la feita.

**Lote 1 (fd4c79c, 1effed9): aprovado.** Seis exercícios, chave, nome, vista e acessórios como
nas fichas; cada função de pose recebe só as articulações que a ficha diz que se movem; os três
pontos de postura comentados um a um; o apoio "sentado no banco" com a sua conferência; a
rosca alternada com os dois lados declarados e o de trás igual em todos os passos. A separação
dos arquivos está como a 14.18 pediu. Decisões sobre as quatro escolhas:

| Escolha | Decisão |
|---|---|
| Destaque por segmento: na rosca alternada o braço parado também fica na cor primária, apagada | Aceito. Os dois braços trabalham, um de cada vez; o de trás já aparece apagado por ser o de trás |
| Nenhum halter marcado como rente às pernas | Aceito. Nas roscas o halter fica ao lado do corpo, e de lado aparece sobre a coxa; rente é só onde a ficha diz |
| Tríceps francês sentado na ponta do banco, braço a 170 graus, passando na frente da cabeça | Aceito. O braço da frente cobrir parte da cabeça é a ordem das camadas, e lê-se como "perto da cabeça"; o halter desce atrás dela |
| Tríceps testa com o braço a 95 graus | Aceito. O braço fica parado e para cima, e o halter desce ao lado da cabeça |

### 14.23 Revisão da B4: banco 14, backup 9 e escolha do guia (2026-12-03)

Lida em `dev/forja`, commits 7da8ec3, b48bf23 e 6b696a2: **aprovada, sem correção.** O ajuste da
14.22 (ícones das barras do sistema seguindo o tema no guia completo) entrou em b3b3433 e foi
reaproveitado na lista.

- **Banco.** `catalogKey` texto, nulo, sem valor padrão, nas duas tabelas; `Migration13To14` com
  os dois `ALTER TABLE` e nada mais; versão 14 com o `14.json`. Testes presentes: linhas
  preservadas com a chave nula, formato igual ao de instalação nova, cadeia desde a versão 1, e
  banco migrado igual ao restaurado de um backup 8.
- **Backup 9.** A chave só é lida de arquivo 9 ou mais; entra o reservado ou um texto no formato
  da chave com até 64 caracteres, exista ou não no catálogo; o resto, vazio inclusive, vira nulo
  (`GuideMatch.storableKey`). Testes presentes para os cinco casos da 14.15.
- **Cópia.** `ExerciseFields.catalogKey` depois de `guide` e sempre passado pelo nome; `of`,
  `toItem` e `normalized` (vazio vira nulo, a nota 1 da 14.20). Duplicar, salvar para reutilizar,
  aplicar um salvo e a rotina ainda não gravada passam todos por ele; há um teste por caminho, e
  os de "renomear não apaga" e "editar outro campo não apaga a chave desconhecida".
- **Leitura.** O modo treino e a tela da rotina passam a chave do exercício à regra de casamento.
- **Escolha.** Sem rota nova: a linha "Guia ilustrado" no diálogo do exercício, um nó só com a
  ação "Escolher guia ilustrado", e a lista em diálogo de tela cheia com "Automático (pelo
  nome)", "Sem ilustração", as entradas em ordem alfabética e a busca pela mesma normalização.
  A escolha é guardada com os outros campos; confirmar sem abrir a lista devolve a chave que
  havia; escolher com o nome vazio preenche o nome.

**Falta, e não é do código:** as capturas da linha e da lista (320dp com fonte 2.0, paisagem,
dois temas) e a passagem com o leitor de tela, que são o aceite 6 da 14.15.

**Observação.** Com chave desconhecida, nenhuma opção da lista aparece selecionada; a linha do
diálogo já diz "Sem ilustração (guia indisponível nesta versão)". Aceito.

### 14.24 Revisão do lote 2, pelo código (2026-12-03)

Lido em `dev/forja`, commit 6ba874f: remada unilateral no banco, agachamento búlgaro com halteres
e elevação de quadril com halter no banco. **Código aprovado; o lote só fecha com as capturas,**
que ficaram pendentes (o emulador estava em uso).

Chave, nome, vista e acessórios como nas fichas. O desenho não mudou. Onde a ficha prende uma
ponta (pé no chão, pé no banco, costas na borda) e move o quadril, os ângulos do meio saem de
uma conta de alcance de dois segmentos (`Reach`), e não de números soltos: é o critério 4 da
14.17 cumprido por construção, e passa a ser o jeito de fazer nos lotes seguintes.

**Apoios novos,** cada um com a sua conferência: um pé só no chão; joelho e mão de trás no
tampo; peito do pé de trás no tampo; parte de cima das costas na borda do banco, esta pela
regra de contato da 14.11 (tangente, sem entrar, na metade de cima do tronco, do lado das
costas).

**Duas mudanças em regra existente, aceitas.**

1. **Equilíbrio: pé no banco conta como pé.** No búlgaro o pé de trás carrega parte do peso; a
   base vai dele à ponta do pé da frente. Com os dois pés no chão o resultado é o de antes.
2. **Travessia: com joelho e mão de trás no banco, a perna da frente não é conferida contra o
   banco.** Ela fica ao lado dele, mais perto de quem vê, e é desenhada na frente. A exceção
   vale só com esse apoio declarado e só para essa perna; sem o apoio, a perna é pega (há teste).

**Escolhas.**

| Escolha | Decisão |
|---|---|
| Remada com o tronco a 70 graus da vertical; braço de apoio na cor apagada | Aceito: é o "quase paralelo ao chão" da ficha, e o apagado é o do lado de trás |
| Búlgaro com o pé de trás a 62 graus para trás e para baixo | Aceito. É a direção do pé, escolhida para a **articulação** do tornozelo ficar dentro do limite; a tabela de limites não mudou |
| Elevação de quadril com o banco visto da ponta e o tronco girando sobre a borda; destaque nas coxas | Aceito: a ficha diz "lateral do banco", e de lado isso é o banco visto da ponta. O boneco não tem segmento de quadril; a coxa é o mais próximo |

**O que olhar nas capturas** (não dá para saber pelo código):

- búlgaro: a ponta do pé de trás pode descer até dentro da tábua do banco; o pé é do lado de
  trás e fica coberto pelo banco, mas tem de se ler como pé apoiado, não como pé atravessado;
- remada: a perna da frente passando por cima do banco tem de se ler como "ao lado";
- elevação de quadril, embaixo: a forma do quadril encostada no chão não pode aparecer abaixo
  da linha do chão; e o banco, mais baixo que nos outros exercícios (0,22 contra 0,25), não deve
  parecer outro aparelho.

### 14.25 Revisão do lote 3, pelo código (2026-12-03)

Lido em `dev/forja`, commit b95629c: supino inclinado com halteres, desenvolvimento sentado com
halteres e agachamento goblet com kettlebell. **Código aprovado; o lote só fecha com as
capturas,** pendentes como as do lote 2.

Chave, nome, vista e acessórios como nas fichas. Dois acessórios novos, cada um com regra e
desenho:

- **Banco inclinado,** com o apoio "sentado no banco inclinado" (quadril no assento, costas no
  encosto). Segue a 14.11: a estrutura toda na camada do aparelho, e a escora do encosto sai da
  armação do assento, não do corpo. Entrou na travessia (assento e encosto) e no enquadramento.
- **Kettlebell,** preso à mão e pendurado ao longo do tronco, conferido pela regra de contato da
  14.11 contra a frente do tronco (tangente, sem entrar), e desenhado na camada do braço.

**Mudança em regra existente, aceita:** o contato passa a dizer contra o que encosta ("na perna",
"no peito"). Só muda o texto da mensagem; os limites são os mesmos.

**Escolhas.**

| Escolha | Decisão |
|---|---|
| Supino inclinado com o encosto a 30 graus do chão e o cotovelo a 5 graus em cima | Aceito: "encosto pouco inclinado" e "sem travar os cotovelos" |
| Desenvolvimento com o encosto a 10 graus da vertical e, embaixo, o cotovelo abaixo da mão, um pouco à frente do ombro | Aceito. De lado, o braço aberto para o lado não tem comprimento; mostrar o cotovelo sob a mão é a leitura possível sem encurtamento, e é o que a ficha diz |
| Goblet com o kettlebell tangente ao peito e, embaixo, o tornozelo a 28 graus | Aceito: dentro do limite de 30, e é o que deixa o calcanhar no chão com o joelho à frente |

**O que olhar nas capturas.**

- **Supino inclinado:** a cabeça apoiada no encosto (a regra confere o ombro, não a cabeça);
  embaixo, o braço deitado ao longo do tronco tem de se ler como cotovelo dobrado ao lado do
  peito, e não como braço sumido dentro do corpo.
- **Desenvolvimento:** embaixo, o halter na altura do ombro sem cobrir o rosto; em cima, o braço
  passando pela cabeça tem de se ler como "acima da cabeça".
- **Goblet:** para onde aponta o cotovelo (a conta de alcance o põe para trás e para baixo; tem
  de se ler como cotovelo junto ao corpo); o kettlebell no peito, sem subir ao queixo; a alça e a
  mão legíveis em 320dp; embaixo, calcanhar no chão e o boneco sem parecer cair para trás.
- **Banco inclinado:** tem de parecer da mesma família do banco reto, e a escora não pode parecer
  atravessar o corpo.

### 14.26 Teste da onda 1 no emulador: decisões (2026-12-03)

Aprovado no emulador: o cartão e o guia completo no treino e na tela da rotina; os aceites de 360
por 800 e 360 por 640 da 14.22; 320dp com fonte 2.0, paisagem e os dois temas; a regressão da T2;
o lote 1 sem travessia. **Com o leitor de tela de verdade, o passo é lido depois da ação,** e o
foco vai a "Fechar" ao abrir o guia e volta a "Como fazer" ao fechar: o risco registrado na
14.16 para o cartão não se confirmou.

| # | Achado | Decisão |
|---|---|---|
| D1 | O passo do cartão se perde ao girar quando a página não está à vista | Corrigir: o passo de cada exercício é guardado **fora da página,** num estado da tela por exercício (14.3: estado só de tela, guardado) |
| F1 | O fim do descanso não é dito com o guia completo aberto: o anúncio mora na janela da tela, coberta pela do diálogo | **Corrigir, uma tentativa.** O guia completo, quando aberto no treino, leva dentro dele o mesmo anúncio fora da vista (o mesmo texto, a mesma regra da 14.13). Só a janela à frente fala, então não há anúncio dobrado. Se o leitor de verdade continuar sem falar, vira limite conhecido, sem segunda tentativa. Fechar o guia depois do fim não anuncia nada: o cartão de descanso já sumiu, e isso fica |
| O-a | No diálogo pequeno do "Como fazer" (o da v1.12.0), ícones brancos na barra de status | **Não entra.** Vista a captura: os ícones estão sobre o véu escuro do diálogo e se leem. É o comportamento de todos os diálogos pequenos do app desde antes; não é o caso da 14.22, que era ícone branco sobre fundo claro |
| O-b | Ao abrir, o guia completo é anunciado como "Kalendrys" | Corrigir: o diálogo de tela cheia diz o seu título ao leitor (o nome do exercício no guia; "Guia ilustrado" na lista de escolha) |
| O-c | A altura do cartão muda com o número de linhas da frase, e a tabela sobe e desce a cada toque | Corrigir: o cartão reserva a altura da **frase mais longa do exercício;** a tabela não se mexe ao trocar de passo. Vale em qualquer tamanho de fonte |
| O-d | Trocar o tamanho da tela com a página aberta deixa a série da vez cortada até rolar | Limite conhecido. Girar não tem o problema; o caso é redimensionar a janela, que é assunto do layout adaptativo da v1.14.0 |
| O-e | Rosca martelo idêntica à rosca direta nos três passos | **Corrigir no motor: a pegada do halter passa a ser desenhada** (abaixo) |
| O-f | Na rosca alternada, o halter do braço parado some atrás da coxa | Corrigir: o braço de trás fica levemente à frente (até 10 graus), igual em todos os passos, para os dois halteres aparecerem. Continua "ao lado do corpo" |

**Pegada do halter.** De lado, o halter com a palma para a frente ou para cima é visto de ponta
(o desenho de hoje). Com a pegada neutra, a haste fica no plano do desenho: vê-se a haste, com
uma anilha em cada ponta, atravessada em relação ao antebraço. É geometria certa, e é a única
diferença visível entre os pares que hoje saem iguais.

- O halter ganha a pegada: de ponta (padrão, nada muda nos exercícios já aprovados) ou de lado.
- De lado: rosca martelo; supino com halteres pegada neutra (hoje **idêntico ao supino reto,**
  pelo código); tríceps testa. Na rosca alternada, de lado no passo 1 e de ponta no passo 2: é
  o "virando a palma para cima" da ficha aparecendo no desenho.
- Enquadramento, contato e travessia passam a usar o tamanho do halter visto de lado.
- Teste: nenhum par de exercícios do catálogo tem todos os passos iguais.
- Entra numa entrega própria da frente do boneco, antes do lote 6.

### 14.27 Lote 4, correções da 14.26 e capturas dos lotes 2 e 3 (2026-12-03)

**Lote 4, pelo código** (`dev/forja` 48d56ac: elevação de joelhos pendurado na espaldar,
panturrilha unilateral com halter, roda abdominal): **aprovado; fecha com as capturas.**

Chave, nome, vista e acessórios como nas fichas. Dois acessórios novos, na camada certa: o
espaldar (coluna e barras vistas de ponta, na camada do aparelho) e a roda (na camada do braço,
com o eixo na mão e encostada no chão). Apoios novos, cada um com conferência: pendurado pelas
mãos, costas no espaldar, ponta de um pé no chão, mão numa barra, joelhos no chão. O espaldar
entrou na travessia.

- **A barra de pendurar sai do alto da coluna, para o lado do corpo,** presa por um braço da
  própria coluna. Aceito: com as costas encostadas nas barras, a mão na barra de cima pediria o
  braço além do limite do ombro; a barra saliente é peça comum do aparelho e segue a 14.11 (não
  nasce do corpo).
- **Altura do mundo de 1,05 para 1,30.** Aceito: é só o limite de "fora do quadro" (quem está
  pendurado passa de 1,05); o quadro desenhado continua saindo do conteúdo de cada exercício. A
  consequência é que a conferência de "fora do quadro" ficou mais folgada para os outros.
- **Destaque no tronco** na elevação de joelhos e na roda (é o abdômen que trabalha) e **na
  perna** na panturrilha: aceito, pela mesma razão da coxa na elevação de quadril.
- **Roda, passo 3:** o desenho volta à posição inicial (roda sob os ombros), e o texto diz "até
  perto dos joelhos". É a posição inicial da ficha; aceito.

O que olhar nas capturas:

- **elevação de joelhos:** a barra saliente tem de se ler como parte do espaldar; pés
  claramente fora do chão; o corpo não cobre as barras a ponto de sumirem; e, como o quadro é
  mais alto, a figura fica menor no cartão: tem de continuar legível em 160dp;
- **panturrilha:** a diferença entre os passos é pequena (o corpo sobe poucos centésimos): o
  calcanhar levantado tem de se notar; a perna dobrada de trás e a mão na barra visíveis; o
  halter sem esconder a perna que trabalha;
- **roda:** encostada na linha do chão, com as mãos no eixo; no passo 2, corpo alongado sem
  nada abaixo do chão e sem a barriga parecer afundar.

**Correções da 14.26** (974beaa): **conformes.** O passo de cada exercício fica num estado da
tela por exercício, acima das páginas; o guia completo aberto no treino leva o anúncio do
descanso numa região fora da vista e só fala o que muda com ele aberto; os dois diálogos de tela
cheia dizem o título ao leitor; o cartão empilha as frases dos passos e reserva a altura da
mais longa. O anúncio dentro do guia ainda depende do leitor de tela de verdade (tentativa
única, 14.26).

**Capturas dos lotes 2 e 3** (relato de quem as tirou; não as vi): os pontos da 14.24 e da 14.25
se leem. **Goblet em 320dp com fonte 2.0: a mão cobre quase todo o aro da alça. Aceito.** O
corpo do kettlebell, junto ao peito, é o que identifica o acessório, e "mão na alça" é
justamente a mão por cima dela. Os lotes 2 e 3 ficam fechados, com a folha de conferência do
usuário como conferência final.

### 14.28 Lote 5, pegada do halter e a figura alta no cartão (2026-12-03)

**Lote 5, pelo código** (`dev/forja` d4819f1: flexora sentada, puxada frontal, remada baixa
sentada): **aprovado com dois ajustes obrigatórios, os dois na puxada.**

Conforme: chave, nome, vista e acessórios como nas fichas; a cadeira de máquina declara o lado
do rolo, e o contato confere o lado declarado (a nota 3 da 14.19); encosto e eixo passam a ser
opcionais, com a extensora sem mudança; rolo das coxas conferido como contato; plataforma dos
pés com o apoio próprio; cabo reto da polia às mãos, com a regra nova de que **o cabo não passa
pela cabeça, pelo pescoço nem pelo tronco,** que é o "barra sempre à frente do rosto" da ficha
virando teste. Os dois consertos na conta de alcance (braço todo estendido sem resto de
arredondamento; ângulo da junta sempre entre menos e mais 180 graus) são correções, não mudança
de regra.

- **Ajuste 1: a coluna do cabo da puxada atravessa as coxas.** A coluna fica a 0,12 à frente da
  polia; pela conta, a polia fica perto de x = 0,52 e a coluna em x = 0,64, e as coxas vão do
  quadril (0,55) ao joelho (0,79) na altura de 0,3. A coluna sobe do chão à polia passando pelo
  colo. A regra de travessia não pega porque só confere o cabo, não a coluna. **Correção:** a
  posição da coluna passa a ser declarada pelo exercício e fica fora do corpo (na puxada, à
  frente, além dos joelhos, com o braço da polia vindo dela até a polia); e a travessia passa a
  conferir a coluna do cabo contra tronco, cabeça e pernas, com teste. A remada baixa já tem a
  coluna além da plataforma.
- **Ajuste 2: o poste do rolo das coxas fica solto na puxada.** Ele nasce na altura da armação,
  no x do rolo; na puxada o rolo fica 0,08 além da frente do assento, então o poste começa no
  ar. É a regra da 14.11 ao contrário: nenhuma peça do aparelho fica sem ligação com a armação.
  **Correção:** o poste liga à armação ou à coluna (com a coluna à frente, o rolo das coxas sai
  dela, como no aparelho de verdade). Na flexora o rolo cai na frente do assento e está ligado.

O que olhar nas capturas do lote 5: na flexora, passo 2, o rolo de baixo e o braço dele sob o
assento, sem se embolar com a coluna e a base; na puxada, a barra na altura do queixo à frente
do rosto, o cabo sem cruzar o rosto e a coluna nova sem parecer encostar nos joelhos; na remada
baixa, o cabo passando entre os joelhos (está na camada do aparelho, atrás da perna da frente) e
os pés de pé na plataforma.

**Pegada do halter e braço de trás da alternada** (d7b3115): **conformes à 14.26.** O halter
ganha a pegada, de ponta por padrão; de lado na rosca martelo, no supino pegada neutra e no
tríceps testa; na rosca alternada, de lado embaixo e de ponta em cima, com o braço de trás 10
graus à frente. Há o teste de que nenhum par de exercícios tem todos os passos iguais. Vista a
captura da rosca alternada: lê-se.

**Figura alta no cartão.** Na elevação de joelhos o quadro tem a altura de quem está pendurado
(cerca de 1,3 contra 1,0 de quem está em pé), e com o teto de 160dp o boneco sai uns três
quartos do tamanho dos outros; vista a captura, lê-se no limite. **Corrigir: a altura máxima da
figura no cartão acompanha a altura do quadro,** para o boneco ter a mesma escala do boneco em
pé: 160dp vezes a altura do quadro sobre a altura do quadro de quem está em pé, nunca menos que
160dp e com teto de 210dp. Em paisagem continua valendo o limite pela altura da janela. O aceite
de 360 por 800 da 14.22 (figura inteira e série da vez inteira à vista) é reconferido com este
exercício; se não couber, volta para mim.

**Lote 4, capturas vistas** (elevação de joelhos e panturrilha, tema claro): lêem-se na tela de
conferência. Observação: na panturrilha, a perna dobrada de trás também aparece na cor de
destaque, apagada, porque o destaque é por segmento; aceito, pela mesma razão da rosca alternada.

**Para a folha de conferência.** O nome na ficha é "Elevação de joelhos pendurado na espaldar";
o nome é o do usuário (P77) e fica como está até ele dizer outra coisa.

### 14.29 Capturas do lote 5, vistas depois da 14.28 (2026-12-03)

Vistas as capturas do lote 5 (tema claro, 360dp, passos 1 e 2 dos três exercícios). **Os dois
ajustes da 14.28 se confirmam na tela:** na puxada, a coluna do cabo sobe por trás do tronco e
atravessa o colo, logo à frente do quadril; e o poste do rolo das coxas aparece como um toco
solto, abaixo da coxa, depois da frente do assento.

O resto se lê: na flexora, o rolo de baixo atrás da perna, perto do calcanhar, o rolo das coxas
por cima e o braço do aparelho por baixo da perna; na puxada, a barra à frente do rosto na
altura do queixo, com o cabo sem cruzar a cabeça; na remada baixa, os pés de pé na plataforma,
o tronco reto e o puxador indo da linha do cabo até a barriga.

### 14.30 Fechamento do lote 5, da pegada e da figura alta (2026-12-03)

Lidos em `dev/forja` os commits 959c051 e 53dd8a0 e vistas cinco capturas (tema claro).

- **Puxada: fechada.** A coluna do cabo passou a ser declarada pelo exercício e fica à frente,
  além das pontas dos pés, com o braço até a polia por cima da cabeça; a travessia confere a
  coluna e o braço dela contra todas as formas do corpo, e o teste pega a coluna no lugar
  antigo. O rolo das coxas prende-se à coluna do cabo quando há cabo, e à armação sob o assento
  quando não há. Na captura, o aparelho lê-se como um pórtico à frente da pessoa, sem nada
  cruzando o corpo.
- **Lote 5: fechado.** Flexora, passo 2: o rolo de baixo fica encostado na coluna central do
  aparelho. Aceito: são duas peças do aparelho, uma ao lado da outra, e a perna e o rolo se
  leem. Remada baixa: o cabo logo acima das coxas, aceito.
- **Pegada do halter: fechada.** Vistas a rosca martelo, o supino pegada neutra e o tríceps
  testa: a haste atravessada com as duas anilhas lê-se, e os pares deixam de ser iguais. No
  tríceps testa, passo 2, uma anilha fica por cima do alto da cabeça; lê-se como "ao lado da
  cabeça", do lado de quem vê. Aceito.
- **Figura alta no cartão: conforme.** A altura máxima sai do quadro do exercício, entre 160 e
  210dp, com o limite da janela em paisagem; a elevação de joelhos fica perto de 206dp e o
  aceite de 360 por 800 passa com 19dp de folga, pelo teste.

Da frente do boneco faltam o encurtamento e o lote 6.

### 14.31 Revisão do encurtamento (2026-12-03)

Lido em `dev/forja`, commit 908a266: **aprovado, sem correção.** É o desenho da 14.17, na forma
mínima.

- **Modelo.** A profundidade é opcional, com padrão zero, no tronco e em cada segmento de braço
  e de perna, em parâmetros com nome no fim: nenhuma pose existente muda de escrita. Pescoço e
  cabeça seguem o tronco.
- **Geometria.** Só a vista de frente usa a profundidade: comprimento vezes o cosseno, largura
  igual. Segmento com profundidade e comprimento aparente menor que a própria largura é
  desenhado como a junta.
- **Ordem.** De frente, as partes do corpo são desenhadas da mais longe para a mais perto, pela
  profundidade do meio de cada uma; a lista das partes está na ordem fixa de antes, e a
  ordenação preserva essa ordem no empate. Com profundidade zero, a ordem é a de antes.
- **Limites.** De frente com profundidade: a abertura que sobra no plano contra os limites de
  abertura, e a diferença de profundidade entre um segmento e o anterior (tronco e braço, braço
  e antebraço, tronco e coxa, coxa e perna) contra os limites de flexão da vista de lado. A
  profundidade do tronco contra o limite de inclinação de lado. Profundidade numa pose de lado
  é erro.
- **Testes presentes** (seis): pontos e ordem idênticos com profundidade zero; o cosseno; a
  ordem com o tronco inclinado para quem vê; os limites; nenhuma pose de lado com profundidade;
  equilíbrio e enquadramento com o comprimento aparente.

**Notas para o lote 6.**

1. **Aparelho na vista de frente.** O desenho de frente ainda não tem camada de aparelho (a
   elevação lateral não tem nenhum). A abdutora precisa da cadeira vista de frente: a estrutura
   atrás de tudo, e só as almofadas à frente das pernas, tangentes a elas, pela regra de contato
   da 14.11. A ordem por profundidade vale para o corpo; o aparelho continua declarado.
2. **Cotovelo e joelho no plano não são conferidos quando o membro tem profundidade;** só a
   diferença de profundidade é. Aceito: as faixas são largas, e a conferência é de pose
   impossível, não de pose errada.
3. **O crucifixo invertido continua sendo o risco** registrado na 14.17: se a captura não se
   ler, volta para mim antes de outra tentativa.

### 14.32 Lote 6: abdutora aprovada; crucifixo invertido não se lê de frente (2026-12-03)

Lido em `dev/forja` o commit ea1d109 e vistas duas capturas (tema claro, passos 1 e 2 de cada).

**Motor e abdutora: aprovados.** A cadeira vista de frente fica na camada do aparelho, desenhada
antes de todo o corpo e fora da ordem por profundidade; as almofadas entram depois das pernas e
são conferidas pela regra de contato (tangentes, do lado de fora do joelho); as alavancas saem
de um eixo sob o assento, e nada nasce de articulação. Dois apoios novos, com conferência. A
regra "de frente só em pé" passa a "de frente só os apoios que existem de frente". Na captura a
abdutora se lê: sentado, as coxas vistas de ponta com as pernas juntas, e abertas para os lados
no passo 2, com as almofadas acompanhando. As 24 chaves e a igualdade entre fichas e catálogo
ficam presas por teste.

Observação: a coxa aberta 40 graus, vista de frente, aparece na horizontal; é a projeção certa,
mas o olho lê uma abertura maior que a real. O texto diz "até onde for confortável". Aceito.

**Crucifixo invertido: o risco da 14.17 se confirmou.** O tronco inclinado 60 graus para quem vê
aparece só mais curto. O passo 1 parece uma pessoa em pé; o passo 2 parece a elevação lateral.
O encurtamento funciona (a abdutora prova), mas não resolve este caso: **os três pontos de
postura da ficha são do tronco e do pescoço, e de frente nenhum deles aparece.**

Alternativas:

| | Alternativa | A favor | Contra | O que pede ao usuário |
|---|---|---|---|---|
| A | **Mudar a vista para de lado (recomendada)** | A inclinação do tronco, as costas retas e o pescoço em linha, que são os três pontos de postura, aparecem todos; reaproveita a pose de dobra no quadril do terra romeno, já equilibrada; a pegada neutra aparece | De lado, o braço que abre para o lado vem para quem vê: no passo 2 ele aparece de ponta, com o halter na altura do ombro, e "abrir para os lados" fica por conta do texto. Pede estender o encurtamento aos braços na vista de lado | Aceitar que a ficha passe de "de frente" a "de lado". Os textos não mudam |
| B | Pista visual de frente (seta, sombra, costas à mostra) | Não mexe na ficha | É linguagem de desenho nova, só para um exercício, sem garantia de leitura; mais uma volta | Nada |
| C | Publicar sem ilustração | Não arrisca desenho errado | O exercício fica só com texto; e o guia só com texto de uma entrada do catálogo ainda não existe, é trabalho novo | Aceitar o crucifixo sem desenho na v1.13.0 |

**Recomendação: A, com a captura mostrada ao usuário junto da pergunta,** para ele decidir vendo.

Desenho da alternativa A, se aprovada:

- o encurtamento passa a valer **também para os dois segmentos do braço na vista de lado**
  (abertura para o lado, que de lado é profundidade), com a mesma conta e a mesma regra de
  virar a junta. Tronco e pernas de lado continuam sem profundidade. A abertura declarada é
  conferida contra os limites de abertura da vista de frente;
- pose: a dobra no quadril do terra romeno (tronco inclinado, joelhos levemente dobrados,
  equilíbrio conferido), braços na vertical com os halteres de lado (pegada neutra) no passo 1;
  braços abertos até a altura dos ombros no passo 2;
- **uma tentativa.** Se a captura da A também não se ler, o crucifixo vai para a alternativa C,
  e aí o guia só com texto é detalhado.

Enquanto o usuário não responde, a entrada de frente fica como está em `dev/forja` e não vai
para a folha de conferência.

### 14.33 Crucifixo invertido de lado: resultado da tentativa (2026-12-03)

Vista a comparação (tema claro, passos 1 e 2, de frente e de lado), feita numa branch de
experiência, fora de `dev/forja`.

- **Passo 1, de lado: lê-se bem.** A dobra no quadril, as costas retas, o pescoço em linha, os
  braços pendurados e o halter de lado. Os três pontos de postura da ficha aparecem.
- **Passo 2, de lado: só se lê com o texto.** O braço aberto vem para quem vê e vira a junta no
  ombro; o halter fica desenhado sobre as costas, na altura do ombro. Sem a frase, pode parecer
  um halter apoiado nas costas. A postura continua visível.

**Decisão: a tentativa vai ao usuário como está, com a limitação dita na pergunta.** Não é um
"lê-se" pleno, e por isso não é o time que fecha: quem aprova o conteúdo é o usuário (P68), e
ele escolhe vendo, entre a vista de lado e o crucifixo sem desenho. Razões para levar a de lado
em vez de ir direto ao "sem desenho":

- de lado, o desenho mostra nos dois passos o que a ficha pede de postura, e é o erro de postura
  que machuca; de frente não mostrava nada disso, e sem desenho também não;
- a frase do passo fica sempre logo abaixo da figura, no cartão e no guia completo, e diz "Abra
  os braços para os lados até a altura dos ombros";
- não há variação barata que resolva o passo 2 sem inventar: mostrar o braço mais baixo para o
  halter aparecer sob o tronco desenharia uma abertura menor que a da ficha.

**Não entra mais nenhuma volta de desenho neste exercício.** Se o usuário escolher a vista de
lado: a experiência é juntada, a ficha muda de "de frente" para "de lado" (só a vista; nenhum
texto), a entrada de frente sai, e fica valendo que **na vista de lado só os dois segmentos do
braço podem ter profundidade.** Se escolher sem desenho: detalha-se o guia só com texto de uma
entrada do catálogo, e a entrada de frente sai do mesmo jeito.

### 14.34 Decisões do usuário, crucifixo de lado e "Editar pesos" (2026-12-03)

| # | Assunto | Decisão do usuário |
|---|---|---|
| Crucifixo invertido | Vista | **De lado** (alternativa A da 14.32). A ficha passa de "de frente" para "de lado"; nenhum texto muda |
| Peso numérico | Editar com texto livre | **Incluir.** O menos e o mais ficam; o número continua não tocável (R6). Motivo: hoje não se chega a "22,5 kg" nem a "corporal" na página, e pela P87 mudar na rotina não tem efeito depois do primeiro treino |
| Reduções da 14.15 | Sem apelidos; guia fora do editor e dos salvos | Ficam como recomendado; o usuário não se manifestou |

**Crucifixo de lado: experiência revisada e aprovada para juntar** (branch de experiência, commit
9ea5f47, lido o código de produção).

- Na vista de lado, **só os dois segmentos do braço** podem ter profundidade, que é a abertura
  do braço para o lado; é conferida contra os limites de abertura da vista de frente. Pernas e
  tronco de lado com profundidade continuam sendo erro. O comprimento aparente e a regra de
  virar a junta são os mesmos da vista de frente.
- A pose é a dobra no quadril do terra romeno (tronco a 70 graus, joelhos a 15), igual nos
  passos; os braços na vertical no passo 1 e abertos a 90 graus no passo 2, com a mesma dobra
  de cotovelo; halteres de lado (pegada neutra, como diz a ficha).
- Há teste de que os outros 23 exercícios não mudam um ponto.

Regras para juntar:

1. a ficha muda **só a linha da vista,** e a tabela das fichas acompanha; nenhum texto do app
   muda;
2. a entrada de frente sai (a de lado a substitui no lugar, com a mesma chave);
3. os comentários que ainda dizem "os dois de frente" e "a ficha diz de frente" são acertados;
4. o teste "a vista é a da ficha" volta a passar; a suíte fica inteira verde;
5. a profundidade do tronco e das pernas na vista de frente fica no motor, com os testes dela,
   embora só a abdutora use a das pernas hoje;
6. o crucifixo entra na folha de conferência, e a captura dele no cartão, no tema escuro e em
   320dp com fonte 2.0 vai na rodada final de teste. A limitação do passo 2 (14.33) é limite
   conhecido, aceito pelo usuário.

**"Editar pesos".** Na linha da série não cabe mais um alvo de 48dp: em 360dp a tabela só fica
numa linha com a unidade embaixo do número (14.12). Por isso o editar não entra na linha.

- **Onde:** um botão **"Editar pesos"** logo abaixo da tabela de séries, alinhado ao fim, com o
  ícone de lápis e 48dp de altura. Existe em toda página, com peso numérico ou não, e em todas
  as formas da tabela (uma linha, unidade embaixo, duas linhas). Fica fora da linha, então não
  disputa espaço com o menos e o mais em nenhuma largura.
- **O que abre:** um diálogo com **um campo de texto por série** do exercício ("Série 1", "Série
  2"...), cada um com o peso atual daquela série (o gravado, se feita; o ajuste da tela, se por
  fazer). Texto livre, uma linha; em branco quer dizer sem peso. "Salvar" e "Cancelar". O
  diálogo rola quando não cabe. Um campo por série, e não um só, porque quem vai a 22,5 kg quer
  o exercício inteiro nele, e pela P88 a mudança de uma série não vai sozinha para as seguintes.
- **Salvar** aplica só os campos que mudaram, pelo mesmo caminho do editar de hoje: série feita
  é correção do que está gravado; série por fazer é ajuste da tela, gravado ao marcar. A rotina
  não muda (P87).
- **Depois de salvar:** a linha segue a regra que já existe. Texto numérico ("22,5 kg") mostra o
  número com menos e mais, de 1 em 1; texto não numérico ("corporal") mostra o texto e o lápis
  da linha.
- **O lápis da linha** (peso não numérico) continua como está, abrindo o diálogo de uma série.
- **Leitor de tela:** o botão diz "Editar pesos de `<exercício>`"; o diálogo tem título com o
  nome do exercício; cada campo tem o rótulo "Série N". O número do peso continua sem ação.
- **Estado:** o que foi digitado no diálogo sobrevive a girar a tela.

Arquivos prováveis: `ui/workout/WorkoutSetTable.kt` (o botão e o diálogo), os textos em
`strings_workout_pages.xml` e os testes. O ViewModel já tem o caminho (`editLoad`).

Aceite e testes:

1. o botão existe com peso numérico e com peso não numérico, nas três formas da tabela, e a
   tabela de 360dp continua numa linha;
2. o diálogo mostra uma linha por série com o valor atual, inclusive ajuste ainda não gravado;
3. "22,5 kg" numa série por fazer: a linha mostra 22,5 com menos e mais; ao marcar, grava 22,5;
4. "corporal": a linha mostra o texto e o lápis;
5. mudar uma série já feita corrige o gravado; as outras não mudam;
6. cancelar não muda nada; salvar sem mudar nada não grava nada;
7. girar com o diálogo aberto mantém o digitado;
8. 320dp com fonte 2.0: botão inteiro e com 48dp; diálogo rolando; nada cortado;
9. leitor de tela: rótulos do botão, do título e dos campos;
10. a rotina e os exercícios dela não são alterados;
11. os aceites de 360 por 800 e 360 por 640 da 14.22 continuam passando (o botão fica abaixo da
    tabela).

### 14.35 "Editar pesos" entregue; peso com decimal em 360dp; ajuste que se perdia ao sair (2026-12-03)

**Revisão.** Lidos em `dev/forja` os commits a87e7f0 e 4cd6600, e vista uma captura.

- **"Editar pesos": conforme a 14.34.** O botão abaixo das séries, com 48dp e a leitura "Editar
  pesos de `<exercício>`"; o diálogo com um campo por série, com o valor que a linha mostra,
  rolando e guardando o digitado ao girar; salvar aplica só o que mudou, pelo caminho que já
  existia. O lápis da linha e o diálogo de uma série não foram tocados.
- **Limite de abertura na vista de frente** (nota de teste): passado o horizontal, a abertura era
  calculada de volta para dentro, e um ombro a 181 graus passava pelo limite. Corrigido; até 90
  graus nada muda, e nenhuma pose do catálogo caía no caso.

**Decisão 1: peso com decimal em 360dp. Corrigir.** Com "22,5 kg" a tabela inteira ia para duas
linhas em 360dp: faltam poucos dp, e o decimal é justamente o caso que motivou o "Editar pesos".

- Entra **uma forma a mais, tentada antes das duas linhas:** unidade embaixo do número e **o
  número podendo avançar até 8dp sobre a parte vazia da área de toque de cada vizinho** (o
  menos e o mais têm 48dp de toque e um ícone pequeno no meio). As áreas de toque não mudam nem
  se sobrepõem; o número continua sem ação (R6), então não rouba toque.
- A ordem das formas passa a ser: unidade ao lado; unidade embaixo; unidade embaixo com o número
  avançando; duas linhas. As três formas que já existiam não mudam de medida.
- Aceite: em 360dp com fonte normal, repetições de dois algarismos e "22,5 kg", a tabela fica
  numa linha, o número aparece inteiro e não encosta nos ícones; em 320dp com fonte 2.0
  continua em duas linhas.

**Decisão 2: o ajuste de série por fazer passa a ser gravado.** O ajuste (repetições e peso de
uma série ainda não marcada) vivia só na tela: sobrevivia a girar, mas sair pelo fechar e voltar
em "Continuar" o perdia. Com o "Editar pesos" isso fica à vista: quem põe 22,5 nas quatro séries
e sai da tela perdia tudo.

- **Onde:** uma tabela própria no banco, `workout_set_draft` (treino, exercício, número da série,
  repetições, peso; índice único nos três primeiros). **Entra na migração 13 para 14, que ainda
  não foi publicada:** o banco continua na versão 14, sem migração nova. O `14.json` é refeito.
- **Não é guardado só em memória** porque o sistema pode encerrar o app em segundo plano no meio
  do treino, e depois do fechar não há mais tela para guardar o estado.
- **Regras.** Valor de uma série, por ordem: o gravado, se feita; o ajuste, se houver; a partida
  da P87. Marcar a série apaga o ajuste dela **na mesma transação.** Descartar o treino apaga os
  ajustes dele. Começar um treino novo apaga os que sobraram. Concluir não apaga, para o
  "Desfazer" devolver a tela como estava. **A rotina continua sem ser alterada** (P87).
- **Camadas.** O repositório do treino ganha gravar e ler ajustes, pela mesma fila que já ordena
  marcar e corrigir, para um ajuste atrasado não chegar depois da marcação. O ViewModel mantém a
  cópia em memória que já usa (é ela que resolve "ajustar e marcar em seguida", 14.12 e 14.21) e
  passa a escrevê-la no repositório a cada mudança; ao abrir, lê do repositório. O estado salvo
  da tela deixa de guardar os ajustes: a fonte é uma só.
- **Backup.** Os ajustes **não entram no backup,** que continua na versão 9: são estado de um
  treino em andamento. Restaurar um backup deixa a tabela vazia.
- **Banco 14 já instalado em emulador.** Como o formato do banco 14 muda sem mudar de número, um
  banco 14 criado por uma compilação anterior deixa de abrir: **no emulador, os dados do app são
  limpos antes de instalar a compilação nova.** Não há banco 14 em nenhum outro lugar: a versão
  publicada é a 13.
- **Testes:** o ajuste sobrevive a sair e voltar e a recriar o processo; marcar apaga o ajuste da
  série; descartar e treino novo limpam; concluir e desfazer mantém; a rotina não muda; o backup
  não leva e o restaurar esvazia; migração 13 para 14 cria a tabela, a cadeia desde a versão 1
  passa, o formato é o de instalação nova e continua igual ao de um backup 8 restaurado; os
  testes de "ajustar e marcar em seguida" continuam passando sem mudança.

### 14.36 Revisão da entrega da 14.35 (2026-12-03)

Lido em `dev/forja` o código de produção de 500263c, a41dad8 e 0322601: **aprovado para juntar,
sem correção.**

- **Tabela, forma a mais.** É tentada depois das duas formas de uma linha e antes das duas
  linhas; a coluna do peso reserva a largura do número menos 8dp de cada lado, e o número é
  desenhado inteiro, centrado, passando sobre o vazio das áreas de toque vizinhas. As outras três
  formas têm as mesmas contas de antes.
- **Banco.** `workout_set_draft` com o índice único, criada dentro da `Migration13To14`; a versão
  continua 14 e o `14.json` foi refeito. Marcar apaga o ajuste da série na mesma transação;
  descartar apaga os do treino; começar um treino novo limpa os que sobraram; concluir não
  apaga. Restaurar um backup esvazia a tabela, e o backup continua sem ela, na versão 9.
- **Ordem entre ajustar e marcar: preservada.** Gravar o ajuste passa pela mesma trava do
  repositório que marca e corrige, e **recusa o ajuste de uma série que já está feita.** Com
  isso a ordem em que as gravações rodam deixa de importar: se o ajuste chega antes da marcação,
  a marcação o apaga na transação dela; se chega depois, é recusado. Cada gravação lê, na hora,
  o valor mais recente da série, então gravações repetidas ou fora de ordem gravam sempre o
  último valor. O toque dado enquanto a série é marcada continua virando correção do gravado
  (14.21 e 14.22), sem mudança.
- **Tela.** O ViewModel lê os ajustes do banco ao abrir e só mostra a página depois dessa
  leitura; o estado salvo da tela deixou de guardar ajustes.

**Limites aceitos.**

1. **Sair e voltar em milésimos.** Cada vez que a tela abre há uma cópia nova em memória. Se a
   pessoa ajusta, sai e volta antes de a última gravação terminar, a tela nova pode abrir com o
   valor anterior. A janela é de milésimos, e o que se perde é um toque.
2. **Ajustes de treino concluído ficam na tabela até o próximo treino começar.** Não são lidos
   por ninguém; servem ao "Desfazer".
3. **Banco 14 de compilação anterior não abre** (14.35): no emulador o banco do app foi apagado
   uma vez, com autorização. A atualização real da v1.12.0, no fechamento, passa a exercitar a
   migração com a tabela nova.

### 14.37 Rodada final da Coruja: quatro notas (2026-12-03)

A rodada final da Coruja sobre 01e7fcd foi aprovada, sem defeito novo. Ficaram quatro notas de
severidade baixa; a decisão de cada uma:

- **L1, o título do "Editar pesos" não é falado: corrigir.** Ao abrir, o leitor de tela vai ao
  primeiro campo e diz só o valor. O diálogo passa a declarar o próprio título como título de
  painel, como já fazem os diálogos de tela cheia (14.11); o mesmo vale para o diálogo de uma
  série, que tem a mesma forma. Uma tentativa, conferida com o leitor de verdade: se o leitor
  continuar sem dizer o título, vira limite conhecido, porque o rótulo de cada campo ("Série N")
  e o botão que abriu o diálogo já dizem onde a pessoa está.
- **L2, o Tab pula o botão "Editar pesos" quando ele está abaixo da área visível: limite
  conhecido.** Só acontece com teclado físico, não foi confirmado com o dedo nem com o leitor de
  tela, e rolando até o botão ele recebe o foco. Corrigir pede mexer na ordem de foco da página
  dentro do paginador, risco que não cabe no fechamento.
- **O1, remada unilateral, passos 1 e 3, o halter desenhado sobre a ponta do banco: limite
  conhecido.** O desenho está certo: o braço que trabalha pende ao lado do banco, mais perto de
  quem olha, e na vista de lado isso cai em cima do assento. É a mesma classe do halter sobre a
  coxa no levantamento terra (14.26): a regra de travessia não cobre halter contra o que está em
  outro plano de profundidade. Tirar o halter de cima do banco pediria deslocar o corpo para
  fora do apoio, que é o erro maior. Entra na folha de conferência do usuário como ponto a
  olhar.
- **O2, elevação de joelhos, passo 1, os pés a ~8dp do chão: corrigir.** "Claramente fora do
  chão" era critério de aceite (14.27) e é o que diz que a pessoa está pendurada. A causa é o pé
  apontado para baixo (`HANG_ANKLE = -30` em `GuideCatalogLot4`): a ponta desce quase até o
  chão. O pé passa a neutro, perpendicular à canela. Só dado do catálogo; a altura do quadro e
  o tamanho do cartão (14.28) não mudam. Aceite: no guia, a folga entre a ponta do pé e o chão
  é pelo menos a altura do próprio pé; no cartão de 360dp continua visível. Se não chegar a
  isso sem mexer no quadro, volta com a medida.

Registrado sem pedido: depois do fim do descanso, ao fechar o guia, o foco do leitor foi uma vez
para "Peso da série 1" em vez de "Como fazer"; não se repetiu. Entra na lista de limites do
fechamento como ocorrência única.
