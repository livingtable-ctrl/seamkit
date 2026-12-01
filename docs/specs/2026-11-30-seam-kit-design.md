# Seam Kit: design

**Status:** revision 2, **approved by the owner on 2026-11-30**. Revised after a builder check and an adversarial technical review that read Forge 1.20.1 and Fabric API 0.92.12 source. The changes are listed in §11.

**Working name:** Seam Kit (mod id `seamkit`). The owner may still rename it before the first public release.

## 1. Intent and why

Backporting a 1.21-era mod to Minecraft 1.20.1 is expensive mostly because of two 1.20.5 changes:

- **Item data components** replaced item NBT.
- **`StreamCodec`/`CustomPacketPayload` networking** replaced `FriendlyByteBuf` packets.

Data attachments come next: NeoForge has them, Forge has capabilities, and Fabric 0.92 has them without sync.

The port plans in this project each hand-wrote the same stand-ins inside their own `common` module:

- **Bibliocraft:** `BCItemData`, `BCNetwork`, `BCPlatform`.
- **Cobblemon:** `CobblemonItemData`, `NetworkPacket`.
- **Oritech:** `PacketCodec`, an NBT facade, and attachment sync.
- **Refined Storage 2:** a `StreamCodec` subset, a `ComponentKey` facade, and a packet abstraction.
- **Ender IO:** its own `ByteBufCodecs` copy.

Seam Kit turns that repeated work into one dependency. It serves two audiences, in this order:

1. **The owner's own ports.** Bibliocraft Legacy is the first consumer and Oritech the second. See `port-plans/01-bibliocraft-legacy.md` and `port-plans/03-oritech.md`.
2. **Anyone porting to 1.20.1.** The kit is published as a library mod on Modrinth and CurseForge, with Maven artifacts.

Evidence and rejected alternatives are in `reports/Minecraft mod backport candidates.md`, under "Build our own?".

## 2. Goals

- **G1. Most ported code keeps its 1.21 shape.** Code written against 1.21's `StreamCodec`, `ByteBufCodecs`, `CustomPacketPayload`, `DataComponentType` and `AttachmentType` should compile against Seam Kit with mainly import changes and a few mechanical call-site rewrites, such as `stack.get(X)` → `Components.get(stack, X)`. A codemod for those rewrites is a separate, later tool (see §3).
- **G2. It works from a vanilla-compiled `common` module.** The public API contains no Forge or Fabric types.
- **G3. It cuts the measured line items.** The port plans budget the "data components → NBT" and "networking" items as follows:

  | Port | Data components → NBT | Networking |
  |---|---|---|
  | Bibliocraft | 5 days | 3 days |
  | Oritech | 4 days | 5 days |
  | Cobblemon | 10 days | 8 days |
  | Refined Storage 2 | 12–16 days | 12–16 days |

  The kit should cut these.
- **G4. Data written on 1.20.1 should migrate to 1.21 with little logic, where the game's own upgrade reaches it.**
  - **Items in vanilla containers:** the 1.20.5 upgrade moves leftover item NBT into `minecraft:custom_data` verbatim. Kit keys like `"bibliocraft:clipboard"` therefore arrive intact, and a 1.21-side hook only has to move known keys into components.
  - **Item stacks inside modded block entities, entities, attachments or SavedData:** vanilla's fixer does not walk these, so they need the consuming mod's own 1.21-side handling. The kit's job is only to keep keys predictable.
  - **Attachments:** each loader backend writes data where its own 1.21 successor expects it (see §6.2, Attachments).
  - **Acceptance test:** upgrade a 1.20.1 test world in 1.21.1 and check the result.
- **G5. It is safe in large 1.20.1 modpacks.** Loading Seam Kit must change no saved data, item, packet or behaviour of mods that don't use it. This is tested byte-for-byte (§8).

## 3. Non-goals for v1

These may come later, but not in v1.

- Cross-loader item, fluid or energy transfer, such as `BlockCapability`/`Capabilities.ItemHandler` against the Fabric Transfer API. Ports keep their own `Platform` seam for this. It is the first candidate for v2.
- **Chunk and block-entity attachment sync to clients.** On Fabric 0.92 this cannot be done without a mixin, because there is no "player started watching chunk" event. Neither first consumer needs it. Chunk and block-entity attachments are still persisted server-side in v1, just not synced.
- Data-driven enchantments, render states, item model definitions, GUI sprites, `DeferredHolder` and registries, recipe books, and the configuration network phase.
- A full `DataComponentPatch`/`DataComponentMap`. Only the minimal helpers in §6.2 are in scope.
- Shipping a 1.21-side migration fixer (see G4), and the codemod (see G1).
- Kotlin-specific API, and any Minecraft version other than 1.20.1.
- **Running a Fabric consumer under Sinytra Connector next to Forge consumers.** v1 detects this case and fails with a clear message instead of guessing (§6.3).

## 4. Anti-goals

The kit has failed, even if it works, if any of these happen:

- **It patches vanilla classes.** No mixins and no interface injection in v1. If a later feature truly needs a mixin, it goes to the owner first.
- **It changes saved data or item identity for anything that doesn't use it.** That includes adding empty tags to entities, block entities or chunks; changing pick-block items or block-entity update tags; and changing how items stack or compare.
- **It needs a separately installed runtime mod**, beyond Seam Kit itself, Forge and Fabric API. The kit must be embeddable: Forge `jarJar`, Fabric `include`.
- **It forces a licence change on consumers.** The kit is MIT, and pulls in no LGPL/GPL code. Nothing is copied from NeoForge, NeoBackports (LGPL-2.1) or Mojang code.
- **It crashes when NeoBackports, Architectury, or Sinytra Connector with Forgified Fabric API is installed.** NeoForge 47.1.x must also boot.

## 5. Constraints

- **Game and Java:** Minecraft 1.20.1 and Java 17. No newer language features.
- **Loaders:**
  - Forge 47.x and NeoForge 47.1.x. The kit compiles only against APIs present in both; the lowest supported Forge build is the builder's call, and CI boots NeoForge 47.1.
  - Fabric Loader with Fabric API 0.92.6 or newer. 0.92.6 is the version Forgified Fabric API ships.
- **Mappings:** Mojang mappings plus Parchment 1.20.1.
- **Build:**
  - `common` compiles against vanilla 1.20.1, following the MultiLoader-Template 1.20.1 layout.
  - Forge builds with ModDevGradle `legacyforge`.
  - Fabric builds with Fabric Loom.
- **Licence and naming:**
  - The licence is MIT.
  - The kit mirrors a small set of public class and method names and signatures from 1.21 and NeoForge. That is common practice: NeoForge, Architectury and NeoBackports all do it.
  - Every implementation is written independently. Nothing is copied from Mojang, NeoForge or NeoBackports code.
  - `AttachmentType`, `PacketDistributor` and `PayloadRegistrar` are NeoForge (LGPL) shapes. Mirroring the shape is fine; copying code is not.

## 6. Approach

### 6.1 Approaches considered

| | Approach | Trade-off | Decision |
|---|---|---|---|
| A | **Exact mirror.** Reproduce the 1.21 API and add `stack.get/set` to `ItemStack` via mixin or interface injection. | Fewest edits per port. But it patches a vanilla class in every modpack, which breaks G5. | Rejected |
| B | **Own small facade.** For example `ItemData.get(stack, KEY)` and `Network.send(...)`. | Small and stable, but every port rewrites every call site, so it is of little help to other porters. | Rejected |
| C | **Hybrid.** Mirror 1.21 names wherever they are plain classes: codecs, payload types, component and attachment type definitions. Reach item, entity and block-entity data through static helpers. | Most of A's savings with none of its modpack risk. | **Chosen by the owner** |

### 6.2 Shape of the kit

```
seamkit-common  (vanilla 1.20.1 API + pure-vanilla implementations; published for compileOnly use)
  ├─ codec       StreamCodec, ByteBufCodecs, RegistryFriendlyByteBuf, SeamCodecs
  ├─ component   DataComponentType, Components, VanillaComponents, BlockEntityComponents, loot function
  ├─ network     CustomPacketPayload, Payloads, PacketDistributor-style senders, PayloadContext
  ├─ attachment  AttachmentType, Attachments
  └─ compat      Ids, RecipeInput adapters, RecipeHolder stand-in, ItemInteractionResult bridge
seamkit-forge   (self-contained mod jar: common classes compiled in + Forge backends)
seamkit-fabric  (self-contained mod jar: common classes compiled in + Fabric backends)
```

Mirrored types keep the 1.21 simple name and method names, in the kit's package. Exact method lists are the builder's call. Platform services are found once, eagerly, at class initialisation. The call is `ServiceLoader.load(SeamPlatform.class, SeamPlatform.class.getClassLoader())`, and the kit fails loudly if it finds zero providers or more than one.

#### Codec (`codec`)

- **`StreamCodec<B extends ByteBuf, V>`** mirrors 1.21:
  - `decode`, `encode`, `map`, `apply`, `dispatch`, `cast`, `mapStream`, `unit`, `of`, `ofMember`;
  - `composite` overloads up to arity 6, as in 1.21.1. Add more only if a consumer needs them.
- **`ByteBufCodecs`** is a mirrored subset:
  - primitives and var-ints;
  - `STRING_UTF8`, `TAG`, `COMPOUND_TAG`, `OPTIONAL_COMPOUND_TAG`;
  - `fromCodec`, and `fromCodecWithRegistries` using the buffer's `RegistryAccess`;
  - `registry`, `holderRegistry`, `idMapper`;
  - `collection`, `list`, `map`, `optional`.
- **`SeamCodecs`** provides `ITEM_STACK`, `OPTIONAL_ITEM_STACK` and `COMPONENT` stream codecs, plus a fluid-stack codec if a consumer needs one.
  - The item-stack codec writes the item id, the count as a **var-int**, and the **full** NBT.
  - It does not use 1.20.1's `writeItem`, which writes the count as a signed byte (counts above 127 corrupt). On Forge, `writeItem` also sends only the share tag.
- **`RegistryFriendlyByteBuf extends FriendlyByteBuf`** carries a `RegistryAccess`.
  - The network backends hand handlers this type.
  - Codecs that don't need registries accept a plain `FriendlyByteBuf`.
- **Encoding must be deterministic.** For example, sets are encoded in a stable order. The same value then always produces the same bytes and NBT, which matters for item stacking.

#### Data components (`component`)

- **Defining a type.** `DataComponentType<T>` mirrors the 1.21 builder: `builder().persistent(codec).networkSynchronized(streamCodec).build()`.
  - Types register with the kit under a `ResourceLocation` id, in a static, thread-safe registry in `common`. No game registry or registry sync is needed.
  - `networkSynchronized` is accepted but has no effect. On 1.20.1 all item NBT already reaches the client.
  - A type with no persistent codec is rejected at registration, because without NBT it has nowhere to live.
- **Access** goes through static helpers on `Components`: `get`, `getOrDefault`, `has`, `set`, `remove`, `update`, `copy(from, to, type)`.
- **Storage for custom components:**
  - Each component lives in the stack's tag under its full id as the key, for example `"bibliocraft:clipboard"`.
  - The value is the persistent codec's output.
  - Encoding uses `RegistryOps` over the current registry access: the server's registry access on the server and the client connection's on the client, falling back to `NbtOps` when neither is available.
- **Defaults:**
  - Defaults are registered with `Components.registerDefault(item, type, value)`, the stand-in for `Item.Properties#component`.
  - `get`/`getOrDefault` return the default without touching the tag. Calling `set` with a value equal to the default removes the key.
  - Removing the last key also removes the empty tag, so stacks stay equal to fresh ones.
  - `remove` on a defaulted component makes `get` return the default again. This differs from 1.21, where `has()` becomes false. The difference is documented.
- **Decode cache.**
  - `get` decodes through a codec on every call. Milestone M2 benchmarks this on a tooltip/render-heavy path.
  - If the cost matters, add an optional cache keyed by the sub-tag's identity, checked for equality because tags can be changed behind the kit's back.
- **`VanillaComponents`** maps the 1.21 vanilla components the consumers read onto 1.20.1's native NBT. It follows **vanilla's own write rules, not the kit's default-elision rules**. Examples:
  - `DAMAGE` → `Damage`. Vanilla always writes `Damage:0` on damageable stacks.
  - `CUSTOM_NAME` → `display.Name`.
  - `LORE` → `display.Lore`.
  - `DYED_COLOR` → `display.color`.
  - `ENCHANTMENTS` → `Enchantments`.
  - `UNBREAKABLE` → `Unbreakable`.
  - `CUSTOM_DATA` → the tag minus kit keys and vanilla-mapped keys. Its `set` merges and never deletes kit or vanilla keys.
  - The `showInTooltip` flags map onto the shared `HideFlags` bits.
  - Components backed by item properties (`MAX_DAMAGE`, `MAX_STACK_SIZE`, `RARITY`, `FOOD`) are **read-only**. They read the `Item` or Forge `getMaxDamage(stack)`.
  - The v1 inventory is whatever Bibliocraft's 9 vanilla reads and Oritech's 8 vanilla component kinds need.
- **Block items keep components at the top level of the stack tag**, as in 1.21, not inside `BlockEntityTag`.
  - `BlockEntityComponents` mirrors `applyImplicitComponents` and `collectImplicitComponents`.
  - The consumer calls apply from `Block#setPlacedBy`.
  - Collection happens through a kit loot function, `seamkit:copy_components`. The kit registers it on both loaders without mixins, and it applies the default-elision rule.
  - Consumers must not use vanilla `copy_nbt` for kit components, because it copies defaults and breaks stacking.
- **Comparison helpers.** `Components.sameComponents(a, b)` and `Components.snapshot(stack)` compare and copy kit keys plus vanilla NBT. They are spiked against Refined Storage 2's `ItemResource` equality before 1.0 (§7).

#### Networking (`network`)

- **Payload types.** `CustomPacketPayload` and `CustomPacketPayload.Type<T>` are mirrored. Each payload record implements `type()` and declares its `STREAM_CODEC` next to it.
- **Registration.** `Payloads` provides `playToServer`, `playToClient` and `playBidirectional`. Each takes a type, a stream codec and a handler, plus an optional `executesOn(NETWORK)`. Each consuming mod registers under its own namespace with a protocol version string, during mod init.
- **Sending.** The send helpers mirror `PacketDistributor`:
  - `sendToServer`, `sendToPlayer`;
  - `sendToPlayersTrackingEntity`, `sendToPlayersTrackingEntityAndSelf`, `sendToPlayersTrackingChunk`;
  - `sendToPlayersInDimension`, `sendToPlayersNear`, `sendToAllPlayers`.
  - Both loaders support all of these: Forge through `PacketDistributor`, Fabric through `PlayerLookup`.
- **Threading follows 1.21: handlers run on the main thread by default.**
  - Both backends decode on the netty thread, then dispatch the handler to the main thread.
  - `executesOn(NETWORK)` opts out.
  - `PayloadContext` offers `player()`, `enqueueWork(...)` (which returns a `CompletableFuture`), `flow()` and `disconnect(Component)`.
- **Forge backend:**
  - One `SimpleChannel` per registering namespace.
  - Discriminators are assigned by sorting payload ids.
  - The channel's protocol version is the registrant's version plus a hash of the sorted payload-id list. Payload-set skew between client and server is therefore rejected at login instead of mis-decoding.
  - Registration fails above 256 payloads per namespace, because the discriminator is one byte.
  - Missing-kit and version-mismatch handling follows what the registrant declares: required, or optional on client or server.
- **Fabric backend:**
  - Uses `ServerPlayNetworking`/`ClientPlayNetworking` with raw buffers wrapped in `RegistryFriendlyByteBuf`. The channel id is the payload id.
  - "Optional" sends check `canSend`. Fabric has no version handshake, so a required payload whose channel is absent fails clearly at join.
- **Size limits:**
  - Server to client: 1,048,576 bytes. Client to server: 32,767 bytes. On Forge, the discriminator byte counts toward both limits.
  - Oversize payloads fail fast with a clear error.
  - Splitting payloads is out of v1 unless the pre-1.0 Cobblemon spike (§7) finds payloads that need it.
- **No configuration phase.** 1.20.1 has none, so the kit documents sending such data on join, through an `onPlayerJoin` hook.
- **Kit-internal sync** (attachments) uses its own wire version, separate from the kit's release version.

#### Attachments (`attachment`)

- **Defining a type.** `AttachmentType<T>` mirrors NeoForge's builder: `builder(defaultSupplier)`, `.serialize(codec)`, `.copyOnDeath()`, and `.sync(streamCodec)` with an optional recipient predicate.
- **Holders:** `Entity` (including players), `BlockEntity`, `LevelChunk` and `ServerLevel`.
  - All four persist on both loaders.
  - In v1, **only entity attachments sync to clients** (§3).
- **Access** goes through `Attachments`: `get`, `getExisting`, `has`, `set`, `remove`, and `markDirty(holder, type)` for changes made to a returned object.
- **Forge backend:**
  - Runtime storage is a **non-serialisable** capability, attached through `AttachCapabilitiesEvent`.
    - It attaches only to holder classes for which an `AttachmentType` is registered.
    - It never writes `ForgeCaps`.
  - Persistence happens only when the holder has at least one attachment:
    - entities and block entities: into `getPersistentData()` under `seamkit:attachments`;
    - chunks: through `ChunkDataEvent.Save` and `ChunkDataEvent.Load`;
    - levels: through a `SavedData`.
  - The layout mirrors NeoForge 1.21's `neoforge:attachments` content (id → value), so a later NeoForge-side fixer is a key move.
  - Copy across death and the End return:
    - It uses `PlayerEvent.Clone`, with `reviveCaps()`/`invalidateCaps()` on the old player.
    - It copies everything when `!wasDeath`, and only `copyOnDeath` types on death, matching Fabric and NeoForge.
- **Fabric backend:**
  - Uses Fabric API 0.92's attachment API, which is experimental. It is present since 0.92.0, supports all four holders including `ProtoChunk`, and offers `persistent`, `copyOnDeath` and `initializer`. Data is stored where Fabric stores it (`fabric:attachments`), so moving to Fabric 1.21 is free.
  - Fabric persists with plain `NbtOps`, so codecs that need registry holders are not supported for Fabric-backed attachments. The kit rejects them at registration with a clear message.
- **The two loaders do not share a save format.** 1.20.1 worlds are not portable between loaders anyway (ForgeCaps, ForgeData, registries).
- **Entity sync:**
  - A kit payload goes to players tracking the entity and to the entity itself. It is sent on `set`, on `markDirty`, and in full on start-tracking, join, respawn and dimension change.
  - On Fabric, `EntityTrackingEvents.START_TRACKING` fires **before** the spawn packet. The full-state send is therefore queued and flushed at the end of the tick.
  - On Forge, `StartTracking` already fires after the spawn bundle.
  - Ordering is tested on both loaders.

#### Compat helpers (`compat`)

- **`Ids.of(namespace, path)` and `Ids.parse(string)`.**
  - Forge added `ResourceLocation.fromNamespaceAndPath`/`parse` only in 47.3.19. NeoForge 47.1.x, older Forge and Fabric lack them.
  - Ported code and the future codemod should therefore always target `Ids`.
- **`SingleRecipeInput` and `CraftingInput` mirrors** that wrap or implement `Container`.
- **A `RecipeHolder` stand-in:** a record of id and recipe, plus helpers.
- **An `ItemInteractionResult` mirror plus `InteractionBridge`.** It routes 1.20.1's single `Block#use` through separate `useItemOn` and `useWithoutItem` methods with 1.21's fall-through rules.
- Each helper ships only when a consumer port uses it.

### 6.3 Packaging and release

- **Artifacts:**
  - `seamkit-common` is published for `compileOnly` use in consumers' `common` modules. It is never shipped at runtime as a separate jar, to avoid split-package failures on Forge.
  - `seamkit-forge` and `seamkit-fabric` are self-contained mod jars, for embedding.
  - Shading or relocating the kit is forbidden.
  - Each jar sets an explicit `Automatic-Module-Name`.
  - All artifacts go to a public Maven; the host is the builder's call.
- **Library mod pages** on Modrinth and CurseForge.
  - These let pack makers see the kit, and let players install a newer copy over an embedded one. Forge 47 picks the newest copy of a duplicate mod id.
  - The pages go up from the first public 0.x release.
- **Versioning:** `<kit version>+1.20.1`.
  - Until 1.0, **every 0.x minor release counts as breaking.** Consumers declare `[0.N,0.N+1)`. On Forge, mismatched ranges then fail at boot with a clear dependency error instead of failing at runtime.
  - From 1.0, semantic versioning applies, with a binary-compatibility gate (japicmp or revapi) in CI.
- **Sinytra Connector.** Under Connector, the Fabric jar detects Forge and refuses to load with a message naming both copies.
- **No mixins in v1**, in any module.

## 7. How it gets built: alongside the Bibliocraft port

The owner chose to build the kit **alongside the Bibliocraft port**:

- the kit's foundations come first;
- the port is built on top of them;
- gaps the port finds are fixed in the kit, not worked around in the port.

The ports don't exist yet, so this is one joint plan. The milestones:

1. **M0: skeleton and safety net.**
   - A three-module build, with CI building both loaders, publishing configured, and a test mod.
   - CI from day one boots the coexistence set: NeoForge 47.1, NeoBackports, Architectury, and Connector with FFAPI.
   - CI from day one also runs the **byte-identical save test**: a vanilla chest, sign, entity and chunk saved with and without the kit.
2. **M1: codecs.** Includes JUnit round-trips of every `ByteBufCodecs` entry and the `SeamCodecs` item stack, with counts above 127 and full NBT.
3. **M2: components.**
   - Storage, defaults, `VanillaComponents` for Bibliocraft's 9 reads, `copy_components`, and the decode-cost benchmark.
   - **Stacking GameTests:** crafted vs creative vs `getDefaultInstance()` vs a block drop.
4. **M3: networking.** Both backends, main-thread dispatch, discriminator and hash rules, and size limits.
5. **M4: the Bibliocraft Forge port, built on the kit.** This follows its port plan, with `BCItemData` and `BCNetwork` replaced by the kit. Kit gaps are fixed in the kit.
6. **M5: attachments.** Persistence on both loaders for all four holders, entity sync, and tracking-order tests.
7. **M6: Bibliocraft's Fabric phase.**
8. **M7: the Oritech port (Forge, then Fabric), built on the kit.** This exercises player-attachment sync on Fabric.
9. **M8: pre-1.0 spikes.**
   - Run Cobblemon's packet set through the network layer, checking sizes and the 256-per-namespace limit.
   - Run Refined Storage 2's `ItemResource` equality and large counts through `sameComponents` and `SeamCodecs`.
   - Fix whatever the spikes reveal.
10. **1.0.** Released once Bibliocraft and Oritech pass their port-plan test checklists on both loaders, and the M8 spikes are clean. Only the API those uses proved is frozen. Anything else ships marked experimental.

### Effort

| Work | Person-days |
|---|---|
| Kit alone (re-baselined by the technical review, up from 25–40) | 40–60 |
| Bibliocraft port, Forge | ~28 (port plan) |
| Bibliocraft port, Fabric phase | ~18–22 (port plan) |
| Oritech port | ~54 (port plan) |

Part of each port's components and networking budget is absorbed by the kit. Re-estimate after M3, and again after M4.

## 8. Testing

- **Unit tests (JUnit):**
  - Codec round-trips with edge cases: empty and absent optionals, maximum var-int, long strings, nested lists and maps, deterministic set encoding, and item stacks with counts above 127.
  - Component round-trips, including "a default removes the key" and "no empty tag is left behind".
- **GameTests on Forge and Fabric:**
  - Component set and get.
  - The `copy_components` drop.
  - The four-way stacking test.
  - Attachment persistence through save and reload, death and respawn, the End return, and dimension change, for all four holders.
- **Two-sided tests:** mc-runtime-test boots each loader with the test mod. It sends one payload each way, checks that the handler ran on the main thread, checks that entity attachment sync arrives after the spawn packet, and boots a dedicated server with no client classes loaded.
- **Coexistence and G5:**
  - The boot matrix and the byte-identical save test from M0.
  - A check that no non-consuming item's NBT changes.
- **G4 acceptance:** a 1.20.1 test world containing kit components in a vanilla chest is upgraded in 1.21.1. The kit keys must appear in `minecraft:custom_data`.
- **Consumer acceptance:** the Bibliocraft and Oritech port-plan test checklists.

## 9. Success criteria

- Bibliocraft and Oritech run on both loaders with no mod-local component or network seams. Every data-component and payload site goes through the kit.
- Actual days spent on "components" and "networking" in those ports are tracked against the plan budgets in G3. The kit has paid off if a third port (Cobblemon or Refined Storage 2) spends clearly less on those items than its plan budgets.
- No stacking regression, no byte change to non-consumer save data, and no crash across the coexistence set.

## 10. Decided vs left to the builder

**Decided by the owner:**

- It serves both the owner's ports and outside porters.
- Approach C, the hybrid.
- Agents review the design before any build work.
- The kit is built alongside the Bibliocraft port.

**The assistant's calls (the owner may override):**

- MIT licence.
- Working name and mod id `seamkit`.
- Self-contained loader jars, with common used `compileOnly`.
- No mixins in v1, and therefore no chunk or block-entity attachment sync in v1.
- Components stored at the top level under their full id, with defaults never written.
- Vanilla mappings follow vanilla's write rules.
- `copy_components` instead of `copy_nbt`.
- Main-thread handlers by default.
- A per-loader attachment save format aimed at each loader's 1.21 successor.
- 0.x minor releases treated as breaking.
- Connector: refuse with a clear message.
- 1.0 freezes only what the two consumer ports prove.
- The effort re-baseline.

**Left to the builder:**

- Exact method lists.
- The lowest supported Forge 47.x build.
- Maven host and CI provider.
- Whether a decode cache is needed (after the benchmark).
- The `VanillaComponents` inventory beyond the two consumers' reads.
- Payload splitting, if the Cobblemon spike needs it.
- Licence header format.

## 11. Changes in revision 2

**From the builder check:**

- Handler threading corrected.
- Attachment save format clarified (per loader).
- 1.0 scope narrowed to what the consumers prove.
- Port existence and build order resolved: the owner chose to build alongside Bibliocraft.
- 0.x compatibility rules added.
- Connector behaviour defined.

**From the technical review:**

- Blocker B1 (threading) fixed.
- Blocker B2 fixed: no Fabric chunk-tracking event without a mixin, so chunk and block-entity sync was dropped from v1.
- Blocker B3 fixed: the Forge `ForgeCaps` bloat is gone; persistence moved to persistent data, chunk events and `SavedData`, written only when non-empty.
- Packaging and `ServiceLoader` (M2) fixed.
- Version ranges and Connector (M3) fixed.
- G4 rewritten honestly (M4).
- `VanillaComponents` write rules (M5) fixed.
- `copy_components` loot function (M6) added.
- Fabric tracking order (M7) fixed.
- Item-stack codec (M8) fixed.
- `RegistryOps` (M9) fixed.
- Decode cost (M10) addressed.
- Discriminator hash and the 256 limit (M11) added.
- Effort and early tests (M12) re-baselined.
- Minor fixes m1–m9: `remove` semantics, `networkSynchronized`, `CUSTOM_DATA` merge, Clone handling, `Ids` always, exact size limits, licensing wording, deterministic encoding, and consistency fixes.
