# TickRate API — Guia de uso para outra IA

Este documento descreve **como usar a implementação atual** do mod TickRate API. Serve para outra IA operar o mod em jogo, explicar comandos a um jogador, ou alterar o código sem quebrar o comportamento existente.

Leia isto como a fonte da verdade do comportamento em runtime. O código está em `src/main/java/com/morak720/tickrateapi/`.

---

## 1. O que o mod é

| Item | Valor |
| --- | --- |
| Nome | TickRate API |
| Mod ID | `tickrateapi` |
| Autor | Morak720 |
| Versão | `1.1.0` |
| Minecraft | 26.1.2 |
| Loader | NeoForge 26.1.2.130+ |
| Java | 25 |
| Lados | Cliente **e** servidor |
| JAR | `build/libs/tickrateapi-1.1.0.jar` |

O TickRate API **não muda o TPS global do servidor**. O servidor continua a 20 ticks por segundo. O mod cria **áreas quadradas em chunks** e, dentro delas, altera a frequência local de entidades, random ticks e block entities. Valores abaixo de 20 desaceleram; valores acima de 20 aceleram, até 2000.

O comando vanilla `/tick` (por exemplo `/tick rate` e `/tick query`) continua existindo e **não deve ser confundido** com este mod. Os comandos deste mod começam em `/tickrate`.

---

## 2. Como outra IA deve usar o mod

### 2.1 Uso em jogo (caminho normal)

A implementação **não expõe uma API Java pública** para outros mods. O uso previsto é por comandos no chat, no console ou via RCON.

Para criar ou remover áreas:

1. O mod precisa estar instalado no servidor (e no cliente, para interpolação visual correta).
2. Quem executa precisa de permissão de gamemaster (OP nível 2).
3. `/tickrate area ...` e `/tickrate edit ...` **só funcionam se a fonte for um jogador**. Console e command blocks sem jogador falham.
4. `/tickrate reset` e `/tickrate clear <jogador>` funcionam a partir de qualquer fonte com permissão, inclusive console.

### 2.2 Uso programático (somente se estiver editando este repositório)

As classes abaixo são internas. Outra IA pode chamá-las ao modificar o próprio mod, mas elas **não são um contrato estável** para mods de terceiros.

| Classe | Papel |
| --- | --- |
| `TickRateArea` | Dados de uma área: centro, raio, tickrate, criador, `toggleOnLeave`, `TargetType` |
| `TickRateSavedData` | Persistência por dimensão. `get(level)`, `addArea`, `removeArea`, `clearAreas` |
| `TickRateAreaUtil` | Resolve a área ativa de uma entidade e guarda timers de servidor/cliente |
| `CustomTimer` | Relógio de parede usado pelas entidades |
| `TimerSyncPayload` | Pacote `tickrateapi:timer_sync` que sincroniza o timer com o cliente |

Para criar uma área sem comando, o fluxo equivalente é:

```java
ServerLevel level = player.level();
ChunkPos center = ChunkPos.containing(player.blockPosition());
TickRateSavedData data = TickRateSavedData.get(level);
data.addArea(new TickRateArea(
        center.x(),
        center.z(),
        radius,
        targetTickRate,
        player.getUUID(),
        toggleOnLeave,
        TickRateArea.TargetType.WORLD
));
```

Não há comando para listar áreas. Para alterar o tickrate, use `/tickrate edit`. Para apagar as áreas de um jogador, use `/tickrate clear <jogador>`. Para apagar tudo na dimensão atual, use `/tickrate reset`.

### 2.3 O que outra IA não deve fazer

- Não use `/tick ...` para este mod. `/tick` é vanilla.
- Não assuma que o TPS do servidor mudou. `/tick query` continua mostrando o tickrate global.
- Não execute `/tickrate area` pelo console esperando sucesso.
- Não espere mensagem de chat de sucesso. Os comandos atuais retornam `1` e **não enviam feedback** ao jogador.
- Não migre saves 1.21.1. A persistência nova usa `SavedDataType` `tickrateapi:areas`.
- Não trate `block`, `world`, `entity`, `player` e `all` como nomes de dimensão. São o tipo de alvo da área.

---

## 3. Requisitos e permissões

- Permissão: `Commands.LEVEL_GAMEMASTERS` (equivalente ao antigo OP nível 2).
- `/tickrate area` exige um `ServerPlayer`.
- A área é criada na **dimensão em que o jogador está**.
- O centro da área é o **chunk atual do jogador**, não um bloco escolhido por coordenada.
- O raio é medido em **chunks**, com distância de Chebyshev: a área é um quadrado, não um círculo.

Fórmula da área:

```text
dentro = abs(chunkX - centroX) <= raio AND abs(chunkZ - centroZ) <= raio
```

Exemplos de tamanho:

| Raio | Chunks cobertos | Blocos aproximados |
| --- | --- | --- |
| `0` | só o chunk atual | 16×16 |
| `1` | 3×3 chunks | 48×48 |
| `2` | 5×5 chunks | 80×80 |
| `n` | `(2n+1) × (2n+1)` chunks | `(2n+1)*16` de lado |

---

## 4. Guia completo dos comandos

Árvore atual:

```text
/tickrate
├── area <target_tick_rate> <chunk_radius> [toggle_on_leave] [target_type]
│   └── area <target_tick_rate> <chunk_radius> <toggle_on_leave> entity <selector>
├── edit <target_tick_rate> [target_type]
├── clear <player>
└── reset
```

Sugestões de tab completion para `target_type`: `block`, `world`, `entity`, `player`, `all`.

### 4.1 `/tickrate area`

Cria uma área centrada no chunk do jogador.

#### Sintaxe

```text
/tickrate area <target_tick_rate> <chunk_radius>
/tickrate area <target_tick_rate> <chunk_radius> <toggle_on_leave>
/tickrate area <target_tick_rate> <chunk_radius> <toggle_on_leave> <target_type>
/tickrate area <target_tick_rate> <chunk_radius> <toggle_on_leave> entity <selector>
```

Não é possível informar `target_type` sem informar `toggle_on_leave`. A categoria `entity` exige um seletor.

#### Argumento 1: `target_tick_rate`

- Tipo: inteiro
- Faixa: `1` a `2000`
- Significado: quantos ticks locais por segundo a área tenta aplicar

| Valor | Efeito prático |
| --- | --- |
| `2000` | O mais rápido permitido |
| `40` | O dobro da velocidade |
| `20` | Ritmo normal do Minecraft |
| `10` | Metade da velocidade |
| `5` | Um quarto da velocidade |
| `1` | O mais lento permitido |

Valores fora de `1..2000` são rejeitados pelo parser do comando.

#### Argumento 2: `chunk_radius`

- Tipo: inteiro
- Mínimo: `0`
- Sem máximo no comando
- `0` = apenas o chunk em que o jogador está
- `1` = o chunk atual e os 8 vizinhos

O raio **não** é em blocos. `/tickrate area 5 16` cobre 33×33 chunks, não 16 blocos.

#### Argumento 3: `toggle_on_leave`

- Tipo: boolean (`true` ou `false`)
- Padrão se omitido: `false`
- `false`: a área permanece até `/tickrate reset` ou até o mundo ser editado por código
- `true`: a área é removida quando **o jogador que a criou** sai do quadrado da área **ou** desconecta

Regras de `toggle_on_leave=true`:

- Só o UUID do criador dispara a remoção.
- Outro jogador pode sair da área sem apagá-la.
- A checagem de saída acontece no tick do jogador criador, no servidor.
- Logout do criador remove todas as áreas dele que tenham essa flag, na dimensão atual do logout.

#### Argumento 4: `target_type`

- Tipo: palavra
- Valores válidos: `block`, `world`, `entity`, `player`, `all`
- Padrão se omitido: `world`
- Qualquer outro texto é aceito pelo parser, mas o código **cai silenciosamente para `WORLD`**
- `entity` precisa vir como literal e ser seguido de um seletor

| Valor | O que altera o tickrate | O que permanece normal |
| --- | --- | --- |
| `block` | Ticks de chunk e block entities | Jogadores, mobs e demais entidades |
| `world` | Entidades que não são jogador; ticks de chunk; block entities | Jogadores |
| `entity` | Somente entidades que batem com o seletor e estão dentro da área | Entidades fora do seletor; chunks; block entities |
| `player` | Somente jogadores | Mobs, itens, chunks, máquinas |
| `all` | Jogadores e o mundo da área | Nada dentro do escopo do mod |

Detalhe importante de `block`:

- Random ticks de chunk, crescimento e fluidos ligados a `tickChunk` mudam de ritmo.
- Fornalhas, hoppers e outras block entities mudam de ritmo.
- Jogadores, mobs, itens e demais entidades continuam no ritmo normal.

Detalhe importante de `world`:

- Mobs, itens, projéteis e demais entidades não-jogador usam o tickrate da área.
- Random ticks de chunk, crescimento e fluidos ligados a `tickChunk` também desaceleram.
- Fornalhas, hoppers e outras block entities desaceleram.
- O jogador continua se movendo e interagindo em 20 TPS.

Detalhe importante de `player`:

- Só entidades `Player` recebem o timer lento.
- O mundo ao redor (mobs, plantações, fornalhas) continua em 20 TPS.

Detalhe importante de `all`:

- Combina os dois efeitos. Use quando a área inteira deve parecer em câmera lenta, inclusive o jogador.

Detalhe importante de `entity`:

- Usa a sintaxe vanilla de seletor: `@e`, `@a`, `@p`, `@n`, tipo, tag, nome, time, NBT e scoreboard.
- O seletor é reavaliado durante o jogo. Uma entidade que ganhar a scoreboard depois passa a ser afetada; se perder, volta ao normal.
- A entidade ainda precisa estar dentro dos chunks da área.
- `distance=` e coordenadas do seletor usam o centro do chunk onde a área foi criada.
- Chunks e máquinas não mudam de ritmo nessa categoria.

Exemplos de seletor:

```text
@e[type=minecraft:zombie]
@e[tag=boss]
@e[scores={slow=1}]
@e[scores={slow=1..},type=minecraft:skeleton]
@a[scores={arena=1}]
@e[name=Alvo]
```

#### Exemplos

```text
/tickrate area 5 0
```

Área mínima: só o chunk atual, 5 TPS, permanente, afeta o mundo, jogadores normais.

```text
/tickrate area 10 2
```

5×5 chunks a 10 TPS, permanente, tipo `world`.

```text
/tickrate area 5 1 true
```

3×3 chunks a 5 TPS, some quando o criador sair ou desconectar, tipo `world`.

```text
/tickrate area 5 2 false world
```

Mesmo efeito de mundo, escrito de forma explícita.

```text
/tickrate area 5 2 false block
```

Só blocos e máquinas da área mudam de ritmo. Entidades e jogadores seguem normais.

```text
/tickrate area 8 1 false player
```

Só jogadores ficam lentos. Mobs e máquinas seguem normais.

```text
/tickrate area 5 2 false all
```

Jogadores e mundo da área ficam a 5 TPS.

```text
/tickrate area 5 1 false entity @e[type=minecraft:zombie]
```

Só zumbis dentro da área mudam de tickrate.

```text
/tickrate area 10 2 false entity @e[scores={slow=1}]
```

Só entidades com score `slow=1` dentro da área mudam de tickrate.

```text
/tickrate area 20 4
```

Área válida, mas sem desaceleração perceptível, porque 20 é o ritmo normal.

#### Resultado do comando

- Sucesso: o comando retorna `1` e a área passa a valer imediatamente.
- Não há mensagem no chat.
- A área é gravada no `SavedData` da dimensão e persiste após restart, salvo se `toggle_on_leave` a remover.
- Executar o comando várias vezes **empilha** áreas. Não substitui a anterior.
- Áreas `world`, `player` e `entity` podem coexistir no mesmo chunk, cada uma com o próprio tickrate.
- `/tickrate area ... entity` sem seletor válido falha.

#### Falhas comuns

| Situação | Resultado |
| --- | --- |
| Sem OP / sem permissão de gamemaster | Comando indisponível |
| Console ou fonte sem jogador em `/tickrate area` | Erro: o comando exige um jogador |
| `target_tick_rate` = `0` ou `2001` | Sintaxe inválida |
| `chunk_radius` negativo | Sintaxe inválida |
| `toggle_on_leave` diferente de `true`/`false` | Sintaxe inválida |
| `target_type` = `mobs` | O comando aceita a palavra, mas a área vira `world` |
| `entity` sem seletor ou com seletor inválido | O comando falha |

---

### 4.2 `/tickrate edit`

Altera o tickrate das áreas que cobrem o chunk atual do jogador. Não cria área nova e não muda raio, centro ou `toggle_on_leave`.

#### Sintaxe

```text
/tickrate edit <target_tick_rate>
/tickrate edit <target_tick_rate> <target_type>
```

- Sem `target_type`: atualiza **todas** as áreas que cobrem o chunk atual.
- Com `world`, `entity`, `player` ou `all`: atualiza só as áreas daquele tipo.
- Com `block`: atualiza a velocidade dos blocos nas áreas `block`, `world` e `all` que cobrem o chunk. As entidades da área `world`/`all` permanecem no tickrate anterior.

#### Exemplos

```text
/tickrate edit 10
```

Muda para 10 ticks/s todas as áreas em cima do jogador.

```text
/tickrate edit 40 player
```

Muda só a área `player` do chunk atual. A área `world` no mesmo lugar permanece como estava.

```text
/tickrate edit 2000 world
```

Acelera o mundo da área para 2000 ticks/s.

```text
/tickrate area 5 1 false world
/tickrate edit 20 block
```

Depois de desacelerar o mundo para 5, os blocos voltam para 20 enquanto as entidades continuam a 5.

#### Resultado

- Sucesso: envia no chat quantas áreas foram alteradas.
- Se nenhuma área cobrir o chunk, o comando falha e avisa.
- Exige jogador, igual a `/tickrate area`.

---

### 4.3 `/tickrate clear`

Remove todas as áreas criadas por um jogador específico, em todas as dimensões.

#### Sintaxe

```text
/tickrate clear <player>
```

Aceita nome, UUID ou seletor de jogador, como `@a[name=Steve]`. Também funciona com jogador offline se o nome estiver no cache do servidor.

#### Resultado

- Sucesso: informa quantas áreas foram removidas.
- Se aquele jogador não criou nenhuma área, o comando falha e avisa.
- Pode ser usado no console.

---

### 4.4 `/tickrate reset`

Remove **todas** as áreas da dimensão da fonte do comando.

#### Sintaxe

```text
/tickrate reset
```

Não recebe argumentos.

#### Comportamento

- Pode ser usado por jogador ou console, desde que haja permissão.
- Afeta só a dimensão atual da fonte (`source.getLevel()`).
- No console de um servidor dedicado, isso normalmente é o overworld, salvo se a fonte estiver associada a outro nível.
- Limpa a lista persistida daquela dimensão.
- Não existe reset global de todas as dimensões em um único comando. Para limpar Nether e End, é preciso executar o reset em cada dimensão, ou um jogador ir até lá e usar o comando.
- Também não envia mensagem de chat. O código calcula `clearedCount`, mas não o mostra.

Depois do reset, entidades que tinham timer lento voltam ao ritmo normal no tick seguinte, quando o mixin deixa de encontrar uma área ativa.

---

## 5. Como a área funciona depois de criada

### 5.1 Servidor continua a 20 TPS

O loop principal do servidor não muda. O mod só decide, em cada tick vanilla, se aquele pedaço local deve rodar.

Há dois relógios:

1. **Entidades** usam `CustomTimer`, baseado em tempo real:
   - `msPerTick = 1000 / targetTickrate`
   - a cada chamada, o timer acumula o tempo passado e devolve quantos ticks devem rodar
   - o teto por chamada é `max(10, 2 * ceil(targetTickrate / 20))`, para permitir aceleração e ainda limitar catch-up após lag
2. **Chunks e block entities** usam o `tickCount` global para decidir quantos ticks locais rodar neste tick do servidor:

```text
ticksNesteTick = floor(tickCount * target / 20) - floor((tickCount - 1) * target / 20)
```

- `0`: pula o tick local
- `1`: roda o tick vanilla
- `>1`: roda ticks extras e depois o tick vanilla

Com tickrate `5`, cerca de 5 em cada 20 ticks de mundo são executados. Com `40`, cada tick do servidor executa 2 ticks locais. Com `2000`, cada tick do servidor executa 100 ticks locais.

A aceleração cobre entidades, random ticks de chunk e block entities. Ticks agendados de bloco/fluido e o ciclo do dia continuam no relógio global do servidor.

### 5.2 Quem é afetado

| Alvo | `block` | `world` | `entity` | `player` | `all` |
| --- | --- | --- | --- | --- | --- |
| Jogador | não | não | só se o seletor incluir o jogador | sim | sim |
| Mob / item / entidade não-jogador | não | sim | só se o seletor incluir a entidade | não | sim |
| Random ticks de chunk | sim | sim | não | não | sim |
| Block entities | sim | sim | não | não | sim |

Passageiros **não** passam por `guardEntityTick`. Um jogador ou mob montado pode não receber o mesmo controle de tick da entidade montada. Isso é uma limitação atual, não um argumento de comando.

### 5.3 Sobreposição de áreas

Áreas `block`, `world`, `player` e `entity` se combinam. Cada alvo usa a primeira área da lista que realmente o afeta:

- Jogador: primeira área `player`, `all`, ou `entity` cujo seletor inclua esse jogador
- Entidade que não é jogador: primeira área `world`, `all`, ou `entity` cujo seletor inclua essa entidade
- Chunk e block entity: primeira área `block` que cobre o chunk; se não houver, a primeira área `world` ou `all`
- Em áreas `world` e `all`, blocos podem ter um tickrate diferente das entidades depois de `/tickrate edit <rate> block`

Exemplo válido:

```text
/tickrate area 5 1 false world
/tickrate area 10 1 false player
```

O mundo fica a 5 ticks/s e os jogadores a 10 ticks/s no mesmo quadrado.

Se duas áreas do **mesmo** tipo cobrem o chunk, vale a primeira da lista, na ordem em que foram criadas. Uma área `all` conta tanto para jogador quanto para mundo. Não há prioridade por tickrate menor, maior, nem por área mais recente.

### 5.4 Cliente

O servidor envia `tickrateapi:timer_sync` para quem está trackeando a entidade, e para o próprio jogador quando ele é o alvo.

O cliente precisa do mod para:

- ticar a entidade no mesmo ritmo da área, mais lento ou mais rápido
- interpolar câmera e render com o partial tick do `CustomTimer`

Sem o mod no cliente, a simulação do servidor ainda muda de ritmo, mas o visual pode ficar incorreto.

### 5.5 Persistência

- Arquivo lógico: SavedData `tickrateapi:areas`
- Escopo: por dimensão
- Campos salvos: `ChunkX`, `ChunkZ`, `Radius`, `TargetTickRate`, `CreatorUuid`, `ToggleOnLeave`, `TargetType`, `Selector`, `BlockTickRate`
- Saves antigos de 1.21.1 (`tickrateapi_areas.dat`) não são lidos

---

## 6. Receitas prontas para outra IA

Use estas respostas quando um jogador pedir um efeito concreto.

**Deixar só blocos e máquinas lentos**

```text
/tickrate area 5 2 false block
```

**Deixar uma farm lenta, sem afetar o jogador**

```text
/tickrate area 5 2
```

**Câmera lenta só no jogador, mundo normal**

```text
/tickrate area 5 1 false player
```

**Mundo lento e jogador em outro ritmo**

```text
/tickrate area 5 1 false world
/tickrate area 10 1 false player
```

**Câmera lenta geral numa arena**

```text
/tickrate area 5 3 false all
```

**Área temporária de teste, some ao sair**

```text
/tickrate area 5 1 true all
```

**Acelerar uma farm**

```text
/tickrate area 40 2
```

**Afetar só zumbis, ou só entidades com scoreboard**

```text
/tickrate area 5 1 false entity @e[type=minecraft:zombie]
/tickrate area 10 2 false entity @e[scores={slow=1}]
```

**Remover todas as áreas criadas por um jogador**

```text
/tickrate clear Steve
```

**Mudar o tickrate da área em que você está**

```text
/tickrate edit 10
```

**Voltar tudo ao normal na dimensão atual**

```text
/tickrate reset
```

**Confirmar que o TPS global não mudou**

```text
/tick query
```

---

## 7. Mapa rápido do código, se a outra IA for alterar o mod

| Arquivo | Responsabilidade |
| --- | --- |
| `command/TickAreaCommand.java` | Registro e execução de `/tickrate area`, `/tickrate edit`, `/tickrate clear` e `/tickrate reset` |
| `event/ModEvents.java` | Registro dos comandos, `toggle_on_leave`, sync ao começar a trackear |
| `data/TickRateArea.java` | Modelo e codec da área, incluindo seletor |
| `data/TickRateSavedData.java` | Persistência por dimensão |
| `data/CustomTimer.java` | Relógio de parede das entidades |
| `util/TickRateAreaUtil.java` | Área ativa e mapas de timer |
| `util/TickRateSelectorMatcher.java` | Reavalia seletores `@e` e scoreboard |
| `mixin/LevelMixin.java` | Tick de entidades no servidor e no cliente |
| `mixin/ServerLevelMixin.java` | Tick de chunk |
| `mixin/BoundTickingBlockEntityMixin.java` | Tick de block entity |
| `mixin/CameraMixin.java` | Partial tick da câmera |
| `mixin/EntityRenderDispatcherMixin.java` | Partial tick na extração do render state |
| `network/TimerSyncPayload.java` | Pacote de sincronização |
| `client/ClientModEvents.java` | Registro do handler no cliente |
| `client/ClientPacketHandler.java` | Aplica ou remove o timer no cliente |

Ao alterar comandos, preserve:

- raiz `/tickrate`, para não colidir com `/tick` vanilla
- faixa `1..2000` do tickrate
- raio em chunks, mínimo `0`
- padrões `toggle_on_leave=false` e `target_type=world`
- `/tickrate area` e `/tickrate edit` restritos a jogador
- `/tickrate reset` limitado à dimensão atual
- `/tickrate clear <jogador>` remove as áreas daquele criador em todas as dimensões
- categoria `entity` sempre acompanhada de seletor

---

## 8. Checklist de verificação

Depois de instalar o JAR ou mudar comandos:

1. `/tickrate` aparece só para quem tem permissão de gamemaster.
2. `/tickrate area 5 1` funciona no chat do jogador e falha no console.
3. `/tickrate reset` funciona no console.
4. `/tick query` continua respondendo o tickrate vanilla.
5. `world` desacelera mobs e máquinas, e deixa o jogador normal.
6. `block` desacelera máquinas e random ticks, e deixa entidades e jogadores normais.
7. `player` desacelera o jogador, e deixa mobs e máquinas normais.
8. `all` desacelera jogadores, entidades e blocos.
9. `toggle_on_leave=true` remove a área quando o criador sai ou desconecta.
10. A área permanece depois de reiniciar o mundo, se `toggle_on_leave=false`.
11. `/tickrate reset` no overworld não limpa automaticamente Nether e End.
12. `/tickrate area 5 1 false world` seguido de `/tickrate area 10 1 false player` deixa o mundo a 5 TPS e o jogador a 10 TPS no mesmo chunk.
13. `/tickrate edit 40` altera o tickrate das áreas do chunk atual.
14. `/tickrate area 40 1` acelera a área; `/tickrate area 2000 0` é o máximo permitido.
15. `/tickrate area 5 1 false entity @e[type=minecraft:zombie]` altera só os zumbis da área.
16. `/tickrate area 5 1 false entity @e[scores={slow=1}]` respeita a scoreboard e reavalia durante o jogo.
17. `/tickrate clear <jogador>` remove as áreas criadas por esse jogador.
18. `/tickrate area 5 1 false block` altera só blocos e máquinas da área.
19. Depois de `/tickrate area 5 1 false world`, `/tickrate edit 20 block` muda só os blocos.
