# TickRate API — Análise do funcionamento e guia de port para NeoForge 26.1.2

Este documento descreve como o mod **TickRate API** funciona na versão atual do repositório e o que precisa mudar para portá-lo a **Minecraft 26.1.2 + NeoForge**. Serve como referência para o port; o código ainda não foi migrado.

Fontes usadas:

- Código atual em `src/main/java/com/morak720/tickrateapi/`
- Build atual: Minecraft **1.21.1**, NeoForge **21.1.65**, Java **21**, Gradle **8.8**
- Fontes vanilla/NeoForge **26.1.2** (cache local NeoForm + NeoForge `26.1.2.128`)
- MDK oficial `MDK-26.1.2-ModDevGradle` (`neo_version=26.1.2.130`, ModDevGradle `2.0.151`, Gradle `9.2.1`, Java `25`)
- Primers NeoForge: [1.21.1 → 26.1](https://leclowndu93150.github.io/Porting-Primers/), [26.1 vanilla](https://github.com/neoforged/.github/blob/main/primers/26.1/index.md), [release 26.1](https://neoforged.net/news/26.1release/)

---

## 1. Visão geral do mod atual

| Item | Valor atual |
| --- | --- |
| Mod ID | `tickrateapi` |
| Nome | TickRate API |
| Autor | Morak720 |
| Pacote | `com.morak720.tickrateapi` |
| Loader | NeoForge (`javafml`) |
| Minecraft | 1.21.1 (`minecraft_version_range=[1.21.1,1.22)`) |
| NeoForge | 21.1.65 |
| Java | 21 |
| Mixins | 5 classes, `compatibilityLevel: JAVA_21` |
| Lados | Cliente e servidor (`side="BOTH"`) |

O mod **não altera o tick rate global do servidor**. Ele cria **áreas quadradas em chunks** e, dentro delas, reduz a frequência com que entidades, chunks e block entities são atualizados. O servidor continua rodando a 20 TPS; o que muda é **quais ticks locais são executados**.

Comandos atuais (OP nível 2):

```text
/tick area <target_tick_rate 1-20> <chunk_radius> [toggle_on_leave] [world|player|all]
/tick reset
```

---

## 2. Conceito fundamental

O Minecraft vanilla simula o mundo em passos discretos de **20 ticks por segundo**. Cada tick do servidor:

1. Atualiza o nível (`ServerLevel.tick`)
2. Tica chunks (`ServerLevel.tickChunk`) — random ticks, gelo/neve, etc.
3. Tica block entities (`LevelChunk.BoundTickingBlockEntity.tick`) — fornalhas, hoppers, etc.
4. Tica entidades (`Level.guardEntityTick` → `tickNonPassenger` → `Entity.tick`)

O TickRate API intercepta esses três pontos com Mixins e decide, **por área**, se aquele tick local deve acontecer.

Há **dois relógios diferentes** no código atual:

### 2.1 Relógio de parede para entidades (`CustomTimer`)

Para entidades, o mod cancela o tick vanilla e só chama o `Consumer` original quando o tempo real acumulou ticks suficientes para o tickrate alvo.

```text
msPerTick     = 1000 / targetTickrate
partialTick  += deltaMs / msPerTick
ticksToRun    = floor(partialTick)
```

Exemplo com `targetTickrate = 5`:

- `msPerTick = 200`
- Em 1 segundo de tempo real a entidade recebe ~5 ticks, em vez de 20
- O servidor continua a 20 TPS; a entidade simplesmente “pula” a maior parte das chamadas

Há um teto de **10 ticks por chamada** (`Math.min(10, ticksToRun)`), para evitar catch-up explosivo após lag.

Esse timer existe **no servidor e no cliente**, indexado pelo UUID da entidade. O cliente precisa do mesmo ritmo para a simulação local (movimento, interpolação) acompanhar o servidor.

### 2.2 Relógio de tick do servidor para mundo (`tickCount`)

Chunks e block entities **não** usam `CustomTimer`. Eles usam uma fórmula de Bresenham sobre o `tickCount` global do servidor:

```java
if (((tickCount * targetTickRate) % 20) >= targetTickRate) {
    // cancela o tick deste chunk / block entity
}
```

Comportamento:

| `targetTickRate` | Ticks de mundo executados a cada 20 ticks do servidor |
| --- | --- |
| 20 | 20 (sempre executa) |
| 10 | 10 |
| 5 | 5 |
| 1 | 1 |

Isso desacelera plantações, fluidos, gelo/neve, fornalhas, hoppers e outros tickers de bloco **sem** criar um timer por chunk.

### 2.3 Por que os dois relógios existem

- Entidades precisam de interpolação suave no cliente. Por isso o ritmo delas é baseado em milissegundos e o cliente recebe `partialTick` próprio.
- Chunks e block entities são muitos; um teste aritmético por tick é barato e determinístico em relação ao `tickCount` do servidor.

Consequência importante: se o servidor atrasar, entidades tentam recuperar pelo relógio de parede, enquanto o mundo continua preso ao `tickCount`. Os dois sistemas podem divergir sob lag.

### 2.4 Sincronização visual no cliente

Quando uma entidade tica menos vezes, o `partialTick` vanilla (0..1 entre ticks de 50 ms) deixa de representar o progresso real. O cliente então:

1. Substitui o `partialTick` da câmera pelo progresso vivo do `CustomTimer`
2. Substitui o `partialTick` do render da entidade
3. Corrige a posição interpolada `x/y/z` porque o renderer vanilla já tinha interpolado com o `partialTick` antigo

Sem essa correção, entidades em área lenta pareceriam travadas ou “teleportando” a cada tick customizado.

---

## 3. Arquitetura atual

```text
TickRateAPI (entry)
 ├── registerPayloads          rede play-to-client
 ├── ModEvents                 comandos, leave, tracking
 ├── TickAreaCommand           /tick area e /tick reset
 ├── TickRateSavedData         persistência por dimensão
 ├── TickRateArea              definição da área
 ├── TickRateAreaUtil          lookup de área + mapas de timers
 ├── CustomTimer               acumulador de ticks por UUID
 ├── TimerSyncPayload          pacote UUID + tickrate + reset
 ├── ClientPacketHandler       aplica o pacote no cliente
 └── mixins
      ├── LevelMixin                      entidades (cliente e servidor)
      ├── ServerLevelMixin                tick de chunk
      ├── BoundTickingBlockEntityMixin    tick de block entity
      ├── CameraMixin                     partialTick da câmera
      └── EntityRenderDispatcherMixin     interpolação visual
```

### 3.1 Fluxo de criação de área

1. Jogador OP executa `/tick area ...`
2. `TickAreaCommand.executeArea` lê a posição do jogador, converte para chunk e grava um `TickRateArea` em `TickRateSavedData` da dimensão atual
3. A área passa a valer imediatamente nos Mixins; não há pacote de “área criada”
4. Entidades dentro da área só entram no sistema quando `Level.guardEntityTick` as processa

### 3.2 Fluxo de tick de entidade (servidor)

```text
ServerLevel tick de entidades
  → Level.guardEntityTick(consumer, entity)
    → LevelMixin.onGuardEntityTick  [HEAD, cancellable]
         se a entidade está em área e o TargetType permite:
           cancela o tick vanilla
           cria/atualiza CustomTimer do UUID
           envia TimerSyncPayload aos clientes que trackeiam a entidade
           executa 0..N ticks via consumer.accept(entity)
         senão, se havia timer:
           remove o timer
           envia reset (isReset=true)
```

### 3.3 Fluxo de tick de entidade (cliente)

```text
ClientLevel tick de entidades
  → Level.guardEntityTick
    → se CLIENT_TIMERS contém o UUID:
         cancela tick vanilla
         avança CustomTimer com Util.getMillis()
         executa 0..N ticks locais
```

O cliente **não consulta áreas**. Ele só obedece aos timers recebidos pela rede.

### 3.4 Fluxo de mundo

```text
ServerLevel.tickChunk
  → ServerLevelMixin: se o chunk está em área WORLD/ALL e a fórmula falha → cancela

LevelChunk$BoundTickingBlockEntity.tick
  → BoundTickingBlockEntityMixin: mesma regra, usando o BlockPos do ticker
```

`TargetType.PLAYER` **não** desacelera chunks nem block entities. Só entidades do tipo `Player`.

### 3.5 TargetType

| Valor | Entidades não-player | Players | Chunks / block entities |
| --- | --- | --- | --- |
| `WORLD` (padrão) | sim | não | sim |
| `PLAYER` | não | sim | não |
| `ALL` | sim | sim | sim |

A área é um quadrado em chunks (distância de Chebyshev):

```text
|chunkX - area.chunkX| <= radius
|chunkZ - area.chunkZ| <= radius
```

`radius = 0` afeta só o chunk central. A primeira área da lista que contém o chunk vence (`break` após o match). Áreas sobrepostas não se combinam.

### 3.6 Ciclo de vida das áreas

- Persistidas por dimensão em `SavedData` (`tickrateapi_areas`)
- `/tick reset` limpa todas as áreas da dimensão atual
- `toggle_on_leave=true`: a área some quando o **criador** sai do raio em chunks, ou desconecta
- Timers de entidade são memória volátil; não são salvos no mundo

---

## 4. Funções e APIs usadas na versão padrão (1.21.1)

Esta seção lista o que o código atual realmente chama. No port, cada item precisa ser revalidado contra 26.1.2.

### 4.1 Entry point e ciclo de vida

| Símbolo | Arquivo | Uso |
| --- | --- | --- |
| `@Mod(TickRateAPI.MOD_ID)` | `TickRateAPI` | Registro do mod |
| `IEventBus modEventBus` | construtor de `TickRateAPI` | Bus do mod |
| `FMLCommonSetupEvent` | `commonSetup` | Log |
| `FMLClientSetupEvent` | `clientSetup` | Log |
| `RegisterPayloadHandlersEvent` | `registerPayloads` | Registro de rede |
| `PayloadRegistrar.registrar("1")` | idem | Versão do protocolo do mod |
| `PayloadRegistrar.playToClient(type, codec, handler)` | idem | Payload servidor → cliente |
| `LogUtils.getLogger()` | `TickRateAPI` | Logger |

### 4.2 Eventos NeoForge (game bus)

| Evento | Handler | Função |
| --- | --- | --- |
| `RegisterCommandsEvent` | `onRegisterCommands` | Registra `/tick` |
| `PlayerTickEvent.Post` | `onPlayerTick` | Remove áreas `toggleOnLeave` quando o criador sai do raio |
| `PlayerEvent.PlayerLoggedOutEvent` | `onPlayerLoggedOut` | Remove áreas `toggleOnLeave` do jogador que saiu |
| `PlayerEvent.StartTracking` | `onStartTracking` | Reenvia o timer se o jogador começa a trackear uma entidade já lenta |

Anotação atual:

```java
@EventBusSubscriber(modid = TickRateAPI.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
```

Checagens de lado:

- `event.getEntity().level().isClientSide()`
- `((ServerPlayer) player).serverLevel()`
- `player.chunkPosition()`
- `player.getUUID()`
- `player.connection.send(...)`

### 4.3 Comandos (Brigadier + vanilla)

| Símbolo | Uso |
| --- | --- |
| `Commands.literal(...)` | Nós `tick`, `area`, `reset` |
| `Commands.argument(...)` | `target_tick_rate`, `chunk_radius`, `toggle_on_leave`, `target_type` |
| `IntegerArgumentType.integer(1, 20)` | Tickrate alvo |
| `IntegerArgumentType.integer(0)` | Raio em chunks |
| `BoolArgumentType.bool()` | `toggle_on_leave` |
| `StringArgumentType.word()` | `world` / `player` / `all` |
| `SharedSuggestionProvider.suggest(...)` | Sugestões do `target_type` |
| `source.hasPermission(2)` | OP nível 2 |
| `source.getPlayerOrException()` | Área só pode ser criada por jogador |
| `source.getLevel()` | Dimensão do reset |
| `player.serverLevel()` | Nível servidor |
| `player.blockPosition()` | Centro da área |
| `new ChunkPos(blockPos)` | Chunk central |

Os comandos hoje **não enviam feedback** ao jogador (`clearedCount` é calculado e ignorado). `Component` está importado e sem uso em `ModEvents` e `TickAreaCommand`.

### 4.4 Persistência (`SavedData` 1.21.1)

| Símbolo | Uso |
| --- | --- |
| `SavedData` | Base de `TickRateSavedData` |
| `SavedData.save(CompoundTag, HolderLookup.Provider)` | Serializa a lista de áreas |
| `SavedData.Factory<>(ctor, loader, null)` | Factory de load/create |
| `ServerLevel.getDataStorage()` | Storage da dimensão |
| `DimensionDataStorage.computeIfAbsent(factory, "tickrateapi_areas")` | Load/create |
| `setDirty()` | Marca para gravar |
| `CompoundTag.putInt/putBoolean/putString/putUUID` | Escrita da área |
| `CompoundTag.getInt/getBoolean/getString/getUUID/contains` | Leitura da área |
| `ListTag` + `Tag.TAG_LIST` / `TAG_COMPOUND` | Lista de áreas |

Arquivo no mundo (1.21.1): `data/tickrateapi_areas.dat` dentro da dimensão.

### 4.5 Lookup de área e timers

| Símbolo | Uso |
| --- | --- |
| `Entity.level()` | Lado e cast para `ServerLevel` |
| `Entity.chunkPosition()` | Chunk da entidade |
| `ChunkPos.x` / `ChunkPos.z` | Campos públicos |
| `Entity.getUUID()` | Chave dos timers |
| `HashMap<UUID, CustomTimer>` | `SERVER_TIMERS` e `CLIENT_TIMERS` |

`getActiveAreaForEntity` só funciona no servidor. No cliente o lookup de área retorna `null` de propósito.

### 4.6 `CustomTimer`

Não depende de Minecraft, só de `float`/`long`. Métodos:

| Método | Papel |
| --- | --- |
| `CustomTimer(targetTickrate, currentMillis)` | Cria o acumulador |
| `getTickrate()` | Tickrate atual |
| `updateTickrate(newTickrate)` | Recalcula `msPerTick` |
| `advanceTime(currentMillis)` | Quantos ticks devem rodar agora |
| `getLivePartialTick(currentMillis)` | Progresso 0..1 desde o último tick customizado |

Relógio usado pelo restante do mod: `net.minecraft.Util.getMillis()`.

### 4.7 Rede

Payload: `tickrateapi:timer_sync`

| Campo | Tipo no buffer |
| --- | --- |
| `entityUuid` | `FriendlyByteBuf.readUUID/writeUUID` |
| `targetTickrate` | `readVarInt/writeVarInt` |
| `isReset` | `readBoolean/writeBoolean` |

APIs:

| Símbolo | Uso |
| --- | --- |
| `CustomPacketPayload` | Contrato do payload |
| `CustomPacketPayload.Type` | ID do pacote |
| `ResourceLocation.fromNamespaceAndPath` | ID `tickrateapi:timer_sync` |
| `StreamCodec<FriendlyByteBuf, TimerSyncPayload>` | Codec manual |
| `ClientboundCustomPayloadPacket` | Envelope vanilla |
| `ServerLevel.getChunkSource().broadcastAndSend(entity, packet)` | Envia a quem trackeia |
| `ServerPlayer.connection.send(packet)` | Garante envio ao próprio player |
| `IPayloadContext.enqueueWork(...)` | Volta para a thread principal no cliente |
| `Util.getMillis()` | Timestamp do timer no cliente |

No 1.21.1 o handler cliente é passado direto em `playToClient(...)`.

### 4.8 Mixins e métodos vanilla interceptados (1.21.1)

#### `LevelMixin` → `net.minecraft.world.level.Level`

```text
@Inject method = "guardEntityTick" at HEAD, cancellable
assinatura: guardEntityTick(Consumer<Entity> tickConsumer, Entity entity)
```

Vanilla chama isso no tick de entidades do cliente e do servidor. É o ponto central do mod.

Funções auxiliares usadas no mixin:

- `Level.isClientSide()`
- `TickRateAreaUtil.getClientTimer / getServerTimer / put / remove`
- `TickRateAreaUtil.getActiveAreaForEntity`
- `CustomTimer.advanceTime`
- `Util.getMillis`
- `ServerChunkCache.broadcastAndSend`
- `ServerPlayer.connection.send`

#### `ServerLevelMixin` → `net.minecraft.server.level.ServerLevel`

```text
@Inject method = "tickChunk" at HEAD, cancellable
assinatura: tickChunk(LevelChunk chunk, int randomTickSpeed)
```

Funções:

- `LevelChunk.getPos()`
- `TickRateSavedData.get(level)`
- `MinecraftServer.getTickCount()`
- `ServerLevel.getServer()`

`tickChunk` é o random tick / gelo / neve do chunk. Cancelar aqui desacelera o “mundo” daquele chunk.

#### `BoundTickingBlockEntityMixin` → `LevelChunk$BoundTickingBlockEntity`

```text
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
@Inject method = "tick" at HEAD, cancellable
@Shadow LevelChunk this$0
```

Funções:

- `LevelChunk.getLevel()`
- `TickingBlockEntity.getPos()`
- `new ChunkPos(blockPos)`
- mesma fórmula de `tickCount` do mixin de chunk

#### `CameraMixin` → `net.minecraft.client.Camera`

```text
@ModifyVariable method = "setup" at HEAD, argsOnly
assinatura 1.21.1:
  setup(BlockGetter level, Entity entity, boolean detached, boolean thirdPerson, float partialTicks)
```

Troca o argumento `partialTicks` pelo progresso vivo do timer da entidade da câmera.

#### `EntityRenderDispatcherMixin` → `EntityRenderDispatcher`

```text
@ModifyVariable method = "render" at HEAD
assinatura 1.21.1:
  render(Entity entity, double x, double y, double z,
         float rotation, float partialTicks, PoseStack poseStack,
         MultiBufferSource buffer, int packedLight)
```

Quatro modificações:

1. `ordinal = 0` double → corrige `x`
2. `ordinal = 1` double → corrige `y`
3. `ordinal = 2` double → corrige `z`
4. `ordinal = 1` float → troca `partialTicks` (`rotation` é o float ordinal 0)

Correção de posição:

```text
novoX = xVanilla + (entity.getX() - entity.xOld) * (partialCustom - partialVanilla)
```

Campos de entidade usados: `xOld`, `yOld`, `zOld`, `getX()`, `getY()`, `getZ()`.

### 4.9 Funções vanilla auxiliares (1.21.1)

| Função | Onde |
| --- | --- |
| `Util.getMillis()` | timers e mixins de render |
| `Level.isClientSide()` | quase todos os caminhos |
| `Entity.chunkPosition()` | área da entidade / player |
| `Entity.getUUID()` | chave dos timers |
| `ServerLevel.getDataStorage()` | SavedData |
| `ServerLevel.getServer().getTickCount()` | fórmula de chunk/BE |
| `ServerLevel.getChunkSource()` | broadcast |
| `MinecraftServer.getTickCount()` | fórmula |
| `LevelChunk.getPos()` / `getLevel()` | mixins de mundo |
| `TickingBlockEntity.getPos()` | mixin de BE |
| `ChunkPos` campos `x`,`z` e construtor `ChunkPos(BlockPos)` | área |
| `CommandSourceStack.hasPermission(int)` | OP |
| `Player.serverLevel()` / `blockPosition()` | comando |

---

## 5. Limitações e comportamentos atuais relevantes para o port

Estes pontos não impedem o port, mas precisam ser conhecidos para não “corrigir sem querer” ou para decidir se o port deve preservá-los.

1. **`/tick` já existe no vanilla** (`TickCommand`: `rate`, `freeze`, `step`, `sprint`). O mod registra outro `/tick` com `area` e `reset`. No Brigadier isso em geral **mescla** nós no mesmo literal, mas o `requires` vanilla é nível ADMIN (3) e o do mod é nível 2. No port isso precisa ser testado; o mais seguro é um literal próprio (`/tickrate` ou `/tickarea`) se houver conflito de permissão ou de help.
2. **Passageiros** (`tickPassenger` / `rideTick`) **não passam** por `guardEntityTick`. Entidades montadas podem continuar no ritmo vanilla.
3. **Players no servidor** também passam por `guardEntityTick` em `ServerLevel`, então `TargetType.PLAYER/ALL` consegue desacelerá-los. O cliente precisa receber o timer do próprio player (`connection.send`).
4. **`/tick reset` não limpa** `SERVER_TIMERS`/`CLIENT_TIMERS` na hora. Os mixins limpam no próximo `guardEntityTick` quando a área some.
5. **Áreas sobrepostas**: a primeira da lista vence.
6. **`HashMap` estático** de timers não é concurrent; o tick do jogo é single-thread, então funciona no modelo atual.
7. **Comando sem mensagem de sucesso/erro** além das exceptions vanilla.
8. **Cliente dedicado precisa do mod** para interpolação e tick local corretos. Sem o mod no cliente, o servidor ainda desacelera, mas o cliente vanilla tenta tickar a 20 TPS e recebe menos updates.
9. **Teto de 10 ticks** por chamada pode atrasar entidades se o jogo congelar por mais de `10 * msPerTick`.
10. A fórmula de chunk usa `>= targetTickRate`. Com `targetTickRate = 20` o resto nunca é `>= 20`, então 20 TPS de mundo permanece intacto.

---

## 6. Destino do port: Minecraft 26.1.2 + NeoForge

### 6.1 Toolchain alvo (MDK oficial)

| Item | 1.21.1 atual | 26.1.2 alvo |
| --- | --- | --- |
| Minecraft | 1.21.1 | 26.1.2 |
| NeoForge | 21.1.65 | `26.1.2.130` (MDK; confirmar a última estável em [projects.neoforged.net](https://projects.neoforged.net/neoforged/neoforge)) |
| Versionamento NeoForge | 3 números | 4 números: `26.1.2.<build>` |
| Java | 21 | **25** |
| Gradle | 8.8 | **9.2.1** (mínimo 9.1.0) |
| ModDevGradle | 2.0.123 | **2.0.151** (MDK) |
| Foojay toolchain | 0.8.0 | **1.0.0** |
| Mappings | Mojmap (+ Parchment opcional) | Código **desofuscado**; nomes oficiais de parâmetros |
| Mixins `compatibilityLevel` | `JAVA_21` | `JAVA_25` |
| `pack.mcmeta` | `pack_format: 34` | resource **84.0**, data **101.1**, campos `min_format` / `max_format` |

O caminho recomendado pelo NeoForge para quem sai de 1.21.1 é ler os primers intermediários:

`1.21.1 → 1.21.2/3 → 1.21.4 → 1.21.5 → 1.21.6 → 1.21.9 → 1.21.11 → 26.1`

Para este mod, os saltos que realmente quebram código são: **1.21.5** (SavedData + NBT), **1.21.6** (rede cliente), **1.21.9** (`isClientSide()`), **1.21.11** (`Identifier`, permissões, Util), **26.1** (Java 25, ChunkPos record, render extract/submit, SavedData Identifier).

### 6.2 O que **permanece** em 26.1.2 (verificado nas fontes)

Estes pontos de gancho **ainda existem** com o mesmo nome:

| Método 26.1.2 | Observação |
| --- | --- |
| `Level.guardEntityTick(Consumer<T>, T entity)` | Ainda é o wrapper de tick de entidade; servidor e cliente chamam |
| `ServerLevel.tickChunk(LevelChunk chunk, int tickSpeed)` | Ainda existe; segundo parâmetro agora se chama `tickSpeed` |
| `LevelChunk$BoundTickingBlockEntity.tick()` | Classe interna ainda existe |
| `TickingBlockEntity.getPos()` | Ainda existe |
| `MinecraftServer.getTickCount()` | Ainda existe (`int`, o mod usa como `long` sem problema) |
| `Entity.getUUID()` | Ainda existe |
| `Entity.chunkPosition()` | Ainda existe, mas `ChunkPos` virou record |
| `Entity.xOld` / `yOld` / `zOld` | Ainda existem (também há `xo`/`yo`/`zo`) |
| `Util.getMillis()` | Continua, mas a classe mudou para `net.minecraft.util.Util` |
| `ClientboundCustomPayloadPacket` | Ainda existe |
| `ServerPlayer.connection` | Ainda existe |
| `PlayerEvent.StartTracking` | Ainda existe no NeoForge 26.1.2 |
| `PlayerTickEvent.Post` | Ainda existe |
| `PlayerEvent.PlayerLoggedOutEvent` | Ainda existe |
| `RegisterCommandsEvent` | Ainda existe |
| `RegisterPayloadHandlersEvent` | Ainda existe |
| `FriendlyByteBuf.readUUID/writeVarInt/...` | Ainda existe |
| Vanilla `/tick` | Continua existindo; conflito de literal permanece |

`Level.isClientSide` virou **método** `isClientSide()`. O código atual **já chama** `isClientSide()`, então esse ponto específico já está no formato novo. Mesmo assim, revalidar todos os call sites no compile.

---

## 7. Mudanças obrigatórias no port (arquivo a arquivo)

### 7.1 Build e metadados

**`gradle/wrapper/gradle-wrapper.properties`**

- `gradle-8.8` → `gradle-9.2.1`

**`settings.gradle`**

- Foojay `0.8.0` → `1.0.0`
- O MDK 26.1.2 remove o repositório explícito `maven.neoforged.net` do `pluginManagement` (Plugin Portal resolve o plugin)

**`gradle.properties`**

```properties
minecraft_version=26.1.2
minecraft_version_range=[26.1.2]
neo_version=26.1.2.130
neo_version_range=[26.1.2.130,)
loader_version_range=[4,)
```

Ajustar `mod_description` (hoje cita 1.21.1).

**`build.gradle`**

- Plugin ModDevGradle `2.0.123` → `2.0.151`
- `JavaLanguageVersion.of(21)` → `of(25)`
- Run `data { data() }` no MDK novo é `clientData()`
- O MDK novo gera `neoforge.mods.toml` a partir de `src/main/templates`; pode-se manter o arquivo em `src/main/resources` se o `ProcessResources` continuar expandindo placeholders
- Encoding UTF-8 explícito é recomendado no MDK novo

**`src/main/resources/META-INF/neoforge.mods.toml`**

O MDK 26.1.2 mudou o schema:

| 1.21.1 atual | 26.1.2 MDK |
| --- | --- |
| `modLoader="javafml"` | removido do template |
| `loaderVersion="${loader_version_range}"` | removido do template |
| `mandatory=true` | `type="required"` |
| `versionRange="${neo_version_range}"` | `versionRange="[${neo_version},)"` no exemplo |

Manter `[[mixins]] config = "tickrateapi.mixins.json"`.

**`tickrateapi.mixins.json`**

- `compatibilityLevel`: `JAVA_21` → `JAVA_25`
- Mixins de cliente (`CameraMixin`, `EntityRenderDispatcherMixin`) devem ir para a lista `"client"` se ainda existirem após o rewrite de render

**`pack.mcmeta`**

O formato `pack_format: 34` é inválido/obsoleto. Usar o schema moderno. Como o NeoForge carrega `assets` e `data` com o mesmo `pack.mcmeta`, o arquivo precisa ser aceito pelos dois lados. Estratégia prática para um mod só de 26.1.2:

```json
{
  "pack": {
    "description": "Recursos do mod TickRate API",
    "min_format": [84, 0],
    "max_format": [101, 1]
  }
}
```

Validar no boot do cliente **e** do servidor. Se o loader reclamar de resource vs data, seguir o `pack.mcmeta` que o MDK/NeoForge 26.1.2 aceitar no run real. Não usar `supported_formats` (erro a partir do format 65).

### 7.2 `Identifier` no lugar de `ResourceLocation` (1.21.11)

`TimerSyncPayload` hoje:

```java
ResourceLocation.fromNamespaceAndPath(...)
```

Em 26.1.2:

```java
import net.minecraft.resources.Identifier;
Identifier.fromNamespaceAndPath(TickRateAPI.MOD_ID, "timer_sync")
```

`ResourceLocation` não está mais nas fontes 26.1.2; a classe é `net.minecraft.resources.Identifier`.

### 7.3 `Util` mudou de pacote (1.21.11)

Todos os imports:

```java
import net.minecraft.Util;
```

passam a:

```java
import net.minecraft.util.Util;
```

Arquivos afetados: `LevelMixin`, `CameraMixin`, `EntityRenderDispatcherMixin`, `ClientPacketHandler`.

### 7.4 SavedData reescrito (1.21.5 + 26.1)

O modelo atual **não compila**:

- `SavedData.save(...)` foi removido
- `SavedData.Factory` foi removido
- `computeIfAbsent(factory, "nome")` foi removido
- `DimensionDataStorage` virou `SavedDataStorage` (`net.minecraft.world.level.storage.SavedDataStorage`)
- Em 26.1 o id do `SavedDataType` é um `Identifier`, não uma `String`

Forma alvo:

```java
public static final SavedDataType<TickRateSavedData> TYPE = new SavedDataType<>(
    Identifier.fromNamespaceAndPath("tickrateapi", "areas"),
    TickRateSavedData::new,
    codec // Codec ou MapCodec de TickRateSavedData
);

public static TickRateSavedData get(ServerLevel level) {
    return level.getDataStorage().computeIfAbsent(TYPE);
}
```

A serialização deixa de ser `save(CompoundTag)` manual e passa a **Codec**. Duas opções:

1. Codec DFU/`RecordCodecBuilder` (caminho vanilla/NeoForge atual)
2. Manter NBT interno via `CompoundTag` + codec de lista, se for mais simples migrar o formato antigo

**Migração de mundos 1.21.1:** o arquivo antigo é `tickrateapi_areas.dat`. O storage novo grava em caminho baseado no Identifier (`data/tickrateapi/areas.dat` na dimensão). Sem um datafixer/leitor legado, áreas de mundos antigos **não aparecem**. Se a compatibilidade de save importar, implementar leitura do arquivo antigo na primeira carga.

`ServerLevel.getDataStorage()` ainda existe e delega a `getChunkSource().getDataStorage()`.

### 7.5 NBT / `CompoundTag` (1.21.5)

Getters antigos que retornavam primitivo agora retornam `Optional`, ou foram substituídos:

| 1.21.1 (`TickRateArea`) | 26.1.2 |
| --- | --- |
| `tag.getInt("ChunkX")` | `tag.getIntOr("ChunkX", 0)` |
| `tag.getBoolean("ToggleOnLeave")` | `tag.getBooleanOr("ToggleOnLeave", false)` |
| `tag.getString("TargetType")` | `tag.getStringOr("TargetType", "WORLD")` |
| `tag.getUUID("CreatorUuid")` | **`putUUID`/`getUUID` não existem mais**. Usar `UUIDUtil.CODEC` com `store`/`read` |
| `compoundTag.getList("Areas", Tag.TAG_COMPOUND)` | `getListOrEmpty("Areas")` + `getCompoundOrEmpty(i)` |
| `tag.contains("Areas", Tag.TAG_LIST)` | `tag.contains("Areas")` ou presença via codec |

Se `TickRateArea` for migrado para Codec, a maior parte desse NBT manual desaparece.

### 7.6 `ChunkPos` agora é record (26.1)

| 1.21.1 | 26.1.2 |
| --- | --- |
| `chunkPos.x` / `chunkPos.z` | `chunkPos.x()` / `chunkPos.z()` |
| `new ChunkPos(blockPos)` | `ChunkPos.containing(blockPos)` |
| `player.chunkPosition().x` | `player.chunkPosition().x()` |

Arquivos afetados: `TickAreaCommand`, `TickRateAreaUtil`, `ModEvents`, `ServerLevelMixin`, `BoundTickingBlockEntityMixin`.

### 7.7 Permissões de comando (1.21.11)

`CommandSourceStack.hasPermission(2)` **não existe mais**.

Equivalente ao antigo nível 2 (gamemaster):

```java
.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
```

Níveis novos:

| Antigo int | Novo |
| --- | --- |
| 0 | `Commands.LEVEL_ALL` |
| 1 | `Commands.LEVEL_MODERATORS` |
| 2 | `Commands.LEVEL_GAMEMASTERS` |
| 3 | `Commands.LEVEL_ADMINS` |
| 4 | `Commands.LEVEL_OWNERS` |

O `/tick` vanilla usa `LEVEL_ADMINS`. Se o mod continuar em `/tick area`, testar a mescla dos dois `requires`.

### 7.8 Rede (1.21.6+)

Mudanças:

1. Codec de play deve preferir `RegistryFriendlyByteBuf` (o `PayloadRegistrar.playToClient` em 26.1.2 pede `StreamCodec<? super RegistryFriendlyByteBuf, T>`). `FriendlyByteBuf` ainda funciona como supertipo em muitos casos, mas o código novo deve seguir a assinatura do registrar.
2. Handler cliente **recomendado** em evento separado:

```java
// comum
registrar.playToClient(TimerSyncPayload.TYPE, TimerSyncPayload.STREAM_CODEC);

// cliente, mod bus
@SubscribeEvent
public static void registerClient(RegisterClientPayloadHandlersEvent event) {
    event.register(TimerSyncPayload.TYPE, ClientPacketHandler::handleTimerSync);
}
```

O overload `playToClient(type, codec, handler)` **ainda existe** em 26.1.2.128, mas a documentação oficial 26.1 descreve o split. No port, usar o split para evitar classe cliente no servidor dedicado.

3. Envio: o código atual monta `ClientboundCustomPayloadPacket` na mão. Continua válido. Alternativa NeoForge:

```java
PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, payload);
```

Isso substitui `broadcastAndSend` + `connection.send` do próprio player.  
**Atenção:** `ServerChunkCache.broadcastAndSend` **não aparece mais** nas fontes 26.1.2. Os métodos atuais são `sendToTrackingPlayers` e `sendToTrackingPlayersAndSelf`. O mixin de sync **precisa** trocar essa chamada.

4. `IPayloadContext.enqueueWork` continua existindo. Com handler no main thread (padrão), o `enqueueWork` é opcional, mas inofensivo.

### 7.9 `@EventBusSubscriber`

Em FML 11 / NeoForge 26.1.2 a anotação **não tem mais** `bus = EventBusSubscriber.Bus.GAME`. Atributos restantes: `modid` e `value` (`Dist[]`).

```java
@EventBusSubscriber(modid = TickRateAPI.MOD_ID)
```

O bus passa a ser inferido pelo tipo do evento. Eventos de jogo (`RegisterCommandsEvent`, `PlayerTickEvent`, `PlayerEvent`) continuam no bus do jogo. `RegisterPayloadHandlersEvent` e `RegisterClientPayloadHandlersEvent` são `IModBusEvent`.

### 7.10 Mixins de render — maior risco do port

O pipeline de render foi reescrito várias vezes entre 1.21.1 e 26.1. Os dois mixins de cliente **não podem ser copiados**.

#### `Camera.setup(...)` não existe mais

Em 26.1.2 a câmera usa:

```text
Camera.update(DeltaTracker deltaTracker)
Camera.getCameraEntityPartialTicks(DeltaTracker)
Camera.alignWithEntity(float partialTicks)
Camera.extractRenderState(CameraRenderState, float cameraEntityPartialTicks)
```

Caminho de port sugerido:

- Mixin em `Camera.getCameraEntityPartialTicks` **ou** `Camera.update`, devolvendo `CustomTimer.getLivePartialTick(...)` quando a entidade da câmera tiver timer
- Validar se `alignWithEntity` e o extract da câmera passam a usar esse partial

Não reintroduzir `setup`.

#### `EntityRenderDispatcher.render(...)` não existe mais

Em 26.1.2 o dispatcher faz extract/submit:

```text
extractEntity(Entity entity, float partialTicks)
  → EntityRenderer.createRenderState(entity, partialTicks)
    → extractRenderState(...)
      → state.x = lerp(partialTicks, entity.xOld, entity.getX())  // idem y/z

submit(renderState, camera, x, y, z, poseStack, collector)
```

O `partialTicks` que importa agora é o que entra em **`extractEntity` / `createRenderState` / `extractRenderState`**. A interpolação de posição acontece em `EntityRenderer.extractRenderState`, usando `entity.xOld/yOld/zOld`.

Caminho de port sugerido (mais limpo que o mixin antigo de `x/y/z`):

1. Mixin em `EntityRenderDispatcher.extractEntity` (ou `EntityRenderer.extractRenderState`)
2. Se a entidade tiver `CLIENT_TIMERS`, substituir `partialTicks` pelo partial vivo **antes** do lerp
3. Assim `state.x/y/z` já saem corretos e o ajuste manual de posição deixa de ser necessário

O mixin antigo corrigia `x/y/z` **depois** do renderer ter usado o partial vanilla. No pipeline novo, corrigir o partial na extração é o equivalente funcional.

Também revisar:

- Nametags, leash, sombra e `ageInTicks` usam `partialTick` do state
- Primeira pessoa / câmera do player local
- Entidades com timer no cliente remoto

### 7.11 Mixins de simulação — devem sobreviver com ajustes pequenos

| Mixin | Status 26.1.2 | Ajuste |
| --- | --- | --- |
| `LevelMixin.guardEntityTick` | Método existe, mesma ideia | Trocar `broadcastAndSend`; `Util` novo; `isClientSide()` |
| `ServerLevelMixin.tickChunk` | Método existe | `ChunkPos.x()`/`z()`; SavedData novo |
| `BoundTickingBlockEntityMixin` | Classe interna existe | `ChunkPos.containing(pos)`; `this$0` ainda é o padrão de inner class; SavedData novo |

Confirmar no runtime que `guardEntityTick` continua sendo o único caminho de tick de entidades não-passageiras. Nas fontes 26.1.2, `ServerLevel` e `ClientLevel` ainda chamam `guardEntityTick(..., tickNonPassenger)`.

### 7.12 Classes que podem ser portadas quase intactas

- `CustomTimer` — lógica pura
- `TickRateArea` — campos iguais; só a serialização muda
- Enum `TargetType`
- Regras de raio / `toggleOnLeave`
- Estrutura dos comandos (Brigadier), depois de permissão + `ChunkPos`

---

## 8. Tabela rápida de símbolos 1.21.1 → 26.1.2

| Símbolo atual | 26.1.2 |
| --- | --- |
| `net.minecraft.Util` | `net.minecraft.util.Util` |
| `ResourceLocation` | `Identifier` |
| `SavedData.Factory` + `save(CompoundTag)` | `SavedDataType` + Codec |
| `computeIfAbsent(factory, "id")` | `computeIfAbsent(SavedDataType)` |
| `DimensionDataStorage` | `SavedDataStorage` |
| id `"tickrateapi_areas"` | `Identifier` `tickrateapi:areas` (caminho novo) |
| `CompoundTag.getInt` → `int` | `getInt` → `Optional<Integer>` / `getIntOr` |
| `putUUID` / `getUUID` | `UUIDUtil.CODEC` + `store`/`read` |
| `ChunkPos.x` | `ChunkPos.x()` |
| `new ChunkPos(BlockPos)` | `ChunkPos.containing(BlockPos)` |
| `hasPermission(2)` | `Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)` |
| `broadcastAndSend` | `sendToTrackingPlayersAndSelf` ou `PacketDistributor.sendToPlayersTrackingEntityAndSelf` |
| `playToClient(..., handler)` no common | `playToClient(type, codec)` + `RegisterClientPayloadHandlersEvent` |
| `@EventBusSubscriber(..., bus = GAME)` | `@EventBusSubscriber(modid = ...)` |
| `Camera.setup` | `Camera.update` / `getCameraEntityPartialTicks` |
| `EntityRenderDispatcher.render` | `extractEntity` + `submit` |
| `pack_format: 34` | `min_format` / `max_format` |
| Java 21 / Gradle 8.8 | Java 25 / Gradle 9.2.1 |
| `mandatory=true` no mods.toml | `type="required"` |

---

## 9. Ordem recomendada do port

1. **Toolchain**: Gradle 9.2.1, Java 25, MDK 26.1.2, `neoforge.mods.toml`, `pack.mcmeta`, mixins `JAVA_25`. Objetivo: o projeto configura e o Gradle resolve Minecraft 26.1.2.
2. **Renames triviais**: `Util`, `Identifier`, `ChunkPos`, `EventBusSubscriber`, permissões.
3. **SavedData + NBT/Codec**: sem isso o servidor não sobe, porque os mixins de mundo consultam as áreas a cada tick.
4. **Rede**: registrar payload, split do handler cliente, trocar `broadcastAndSend`.
5. **Mixins de simulação**: `guardEntityTick`, `tickChunk`, `BoundTickingBlockEntity`. Testar servidor dedicado primeiro (sem render).
6. **Mixins de cliente**: reescrever câmera e extração de render state. Só então validar interpolação.
7. **Comando `/tick`**: testar coexistência com o `/tick` vanilla; se conflitar, renomear o literal do mod.
8. **Regressão funcional** (seção 10).

Manter um workspace 1.21.1 ao lado ajuda a comparar comportamento, como o próprio NeoForge recomenda.

---

## 10. Plano de testes do port

### Build

- [ ] `./gradlew build` com JDK 25
- [ ] Run client e dedicated server
- [ ] Mixin apply: nenhum `InvalidInjectionException` / `defaultRequire`

### Simulação servidor

- [ ] `/tick area 5 2` desacelera mobs no raio
- [ ] Fornalha / hopper / crop no chunk lento andam ~5/20
- [ ] Fora da área, 20 TPS locais
- [ ] `world` não desacelera player; `player` não desacelera mobs/mundo; `all` desacelera os dois
- [ ] `toggle_on_leave true` remove a área ao sair do raio e ao desconectar
- [ ] `/tick reset` restaura o ritmo
- [ ] Área persiste após restart do mundo
- [ ] Duas dimensões: área no Nether não afeta o Overworld
- [ ] `/tick rate` vanilla continua funcionando junto com as áreas

### Cliente

- [ ] Entidade lenta interpola sem snap
- [ ] Câmera em primeira pessoa com player lento (`player`/`all`) não treme
- [ ] Jogador que começa a trackear um mob já lento recebe o timer (`StartTracking`)
- [ ] Sair da área devolve interpolação vanilla
- [ ] Servidor dedicado + cliente com o mod
- [ ] Cliente **sem** o mod: documentar o comportamento (deve degradar, não crashar o servidor)

### Rede / lados

- [ ] Singleplayer (memory connection) sincroniza timers
- [ ] Multiplayer com 2 clientes
- [ ] Dedicated server não carrega classes `net.minecraft.client.*`

---

## 11. Riscos específicos deste mod

1. **Render extract/submit** é o maior risco. Copiar `CameraMixin` e `EntityRenderDispatcherMixin` vai falhar no apply ou no compile.
2. **SavedData** muda formato e caminho. Saves 1.21.1 não migram sozinhos.
3. **`broadcastAndSend` sumiu**; o sync atual quebra no compile.
4. **`/tick` vanilla** pode interferir em permissão, help e autocomplete.
5. **Java 25 + Gradle 9** exigem JDK 25 na máquina de build. O launcher 26.1.2 usa `java-runtime-epsilon` / Java 25.
6. **Passageiros** continuam fora de `guardEntityTick`; se o port quiser o mesmo comportamento, não “consertar” isso sem decisão explícita.
7. Mixins em classes internas (`BoundTickingBlockEntity`) são frágeis a rename; o nome ainda existe em 26.1.2, mas precisa ser reconferido a cada hotfix.

---

## 12. Mapa de arquivos para o port

| Arquivo | Esforço | Motivo |
| --- | --- | --- |
| `gradle.properties`, `build.gradle`, wrapper, `settings.gradle` | médio | toolchain 26.1.2 |
| `neoforge.mods.toml`, `pack.mcmeta`, `tickrateapi.mixins.json` | baixo | metadados |
| `CustomTimer.java` | nenhum / mínimo | lógica isolada |
| `TickRateArea.java` | médio | NBT → Codec/`get*Or`/`UUIDUtil` |
| `TickRateSavedData.java` | alto | SavedDataType + SavedDataStorage |
| `TickRateAreaUtil.java` | baixo | `ChunkPos.x()` |
| `TickAreaCommand.java` | médio | permissão + `ChunkPos.containing` + conflito `/tick` |
| `ModEvents.java` | baixo | `ChunkPos.x()`, subscriber |
| `TimerSyncPayload.java` | baixo | `Identifier`, codec `RegistryFriendlyByteBuf` |
| `TickRateAPI.java` | médio | split do handler cliente |
| `ClientPacketHandler.java` | baixo | `util.Util` |
| `LevelMixin.java` | médio | envio de pacote |
| `ServerLevelMixin.java` | baixo | `ChunkPos` + SavedData |
| `BoundTickingBlockEntityMixin.java` | baixo | `ChunkPos.containing` + SavedData |
| `CameraMixin.java` | **alto** | `setup` removido |
| `EntityRenderDispatcherMixin.java` | **alto** | `render` removido; pipeline extract/submit |

---

## 13. Referências

- MDK 26.1.2 ModDevGradle: https://github.com/NeoForgeMDKs/MDK-26.1.2-ModDevGradle
- NeoForge 26.1: https://neoforged.net/news/26.1release/
- Primer 1.21.1 → 26.1: https://leclowndu93150.github.io/Porting-Primers/
- Primer vanilla 26.1: https://github.com/neoforged/.github/blob/main/primers/26.1/index.md
- Saved Data 26.1: https://docs.neoforged.net/docs/datastorage/saveddata/
- Payloads 26.1: https://docs.neoforged.net/docs/networking/payload/
- Identifier: https://docs.neoforged.net/docs/misc/identifier/
- Versões NeoForge: https://projects.neoforged.net/neoforged/neoforge
- `pack.mcmeta`: https://minecraft.wiki/w/Pack.mcmeta
