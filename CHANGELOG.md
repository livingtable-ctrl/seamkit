# Changelog

All notable changes to Seam Kit are recorded here. The format is based on
[Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/). This project uses
[Semantic Versioning](https://semver.org/spec/v2.0.0.html); every 0.x minor release is breaking, so depend on a
range such as `[0.1,0.2)`.

## [0.1.0+1.20.1] - 2026-12-10

The first release. How to use it: [docs/usage.md](docs/usage.md).

### Added

#### Codecs

- `StreamCodec`, `StreamDecoder`, `StreamEncoder` and `StreamMemberEncoder`: the 1.21 stream codec types, with
  `of`, `ofMember`, `unit`, `composite` (up to six fields), `map`, `mapStream`, `dispatch`, `apply` and `cast`.
- `ByteBufCodecs`: the 1.21 subset, with vanilla 1.20.1 wire formats, including the registry-aware codecs
  (`registry`, `holderRegistry`, `fromCodecWithRegistries`). Malformed input throws `DecoderException`.
- `ByteBufCodecs.TAG`, `COMPOUND_TAG` and `OPTIONAL_COMPOUND_TAG` throw `EncoderException` for an NBT string over
  65535 UTF-8 bytes, where vanilla silently writes an empty string.
- `RegistryFriendlyByteBuf`: a `FriendlyByteBuf` that carries a `RegistryAccess`, as in 1.21.
- `SeamCodecs.ITEM_STACK` and `SeamCodecs.OPTIONAL_ITEM_STACK`: stand-ins for 1.21 `ItemStack.STREAM_CODEC` and
  `ItemStack.OPTIONAL_STREAM_CODEC`. The wire carries the full item tag.
- `SeamCodecs.COMPONENT`: stand-in for 1.21 `ComponentSerialization.STREAM_CODEC`.
- `SeamCodecs.BLOCK_POS` and `SeamCodecs.GLOBAL_POS`: stand-ins for 1.21 `BlockPos.STREAM_CODEC` and
  `GlobalPos.STREAM_CODEC`, with vanilla 1.20.1's wire.
- `SeamCodecs.STYLE`: stand-in for 1.21 `Style.Serializer.TRUSTED_STREAM_CODEC`. It sends the style as an NBT
  compound, as 1.21 does, so click and hover events, the font and translation argument types all arrive.
- `SeamCodecs.STYLE_CODEC`: stand-in for 1.21 `Style.Serializer.CODEC`, with 1.21's shape and any `DynamicOps`. It
  keeps click and hover events, which 1.20.1's own `Style.FORMATTING_CODEC` drops.
- `Ids`: `of`, `parse` and `withDefaultNamespace`, for 1.21's `ResourceLocation` factory methods.

#### Item data components

- `DataComponentType` and its `Builder` (`persistent`, `networkSynchronized`, `cacheEncoding`), with
  `DataComponentType.CODEC` and `DataComponentType.STREAM_CODEC`.
- `Components`: `register`, `registerDefault`, `get`, `getOrDefault`, `has`, `set`, `remove`, `update` (two forms),
  `copy`, `sameComponents` and `snapshot`. `get`, `getOrDefault`, `has`, `set`, `remove`, `update` and
  `registerDefault` also take a `Supplier` of the type.
- NBT layout: every kit component is stored in the item tag under one key, `seamkit:components`, a compound keyed
  by component id. Defaults are never written, and an emptied compound (then an emptied tag) is removed, so stacks
  keep stacking.
- Ids the kit does not know (a removed mod's) are kept on every write. Removing the kit keeps the data on the item,
  and it reads back when the kit is installed again.

#### Vanilla `DataComponents`

- `DataComponents`: 16 vanilla components with 1.21's names and ids, as views onto vanilla 1.20.1's own NBT:
  `CUSTOM_NAME`, `LORE`, `DYED_COLOR`, `DAMAGE`, `UNBREAKABLE`, `MAP_ID`, `CUSTOM_DATA`, `ENCHANTMENTS`,
  `STORED_ENCHANTMENTS`, `WRITABLE_BOOK_CONTENT`, `WRITTEN_BOOK_CONTENT`, `CONTAINER`, and the read-only
  `MAX_DAMAGE`, `MAX_STACK_SIZE`, `RARITY` and `FOOD`.
- `CUSTOM_DATA` never deletes another mod's keys: a plain `set` only adds or overwrites, and `remove` throws.
- The value classes in `io.github.livingtablectrl.seamkit.component.vanilla`: `BookContent`, `CustomData`,
  `DyedItemColor`, `Filterable`, `ItemContainerContents`, `ItemEnchantments` (with `Mutable`), `ItemLore`, `MapId`,
  `Unbreakable`, `WritableBookContent` and `WrittenBookContent`.
- `NOTES/component-mapping.md`: how each component maps to its real 1.21 component.

#### Block-entity components and loot

- `SeamImplicitComponents`, with `ComponentReader` and `ComponentWriter`: stand-in for 1.21's
  `BlockEntity#applyImplicitComponents` and `collectImplicitComponents`.
- `BlockEntityComponents.applyFromItem` (call it from `Block#setPlacedBy`) and `BlockEntityComponents.collectToItem`.
- `CopyComponentsFunction`, with `Source`, `copyComponents` and `Builder`: the `seamkit:copy_components` loot
  function, stand-in for 1.21's `minecraft:copy_components`, with the same JSON fields.
- `SeamLoot.enableCopyComponents()`: the opt-in. The loot function type is registered only after a mod calls it,
  on Forge in its constructor and on Fabric in `onInitialize`.

#### Networking

- `CustomPacketPayload`, with `Type`, `TypeAndCodec` and `codec`: the 1.21 payload type.
- `Payloads.registrar(namespace, version)` and `PayloadRegistrar` (`playToServer`, `playToClient`,
  `playBidirectional`, the `common*` forms, `executesOn`, `optional`): stand-ins for NeoForge 21.1's
  `RegisterPayloadHandlersEvent#registrar` and `PayloadRegistrar`. At most 256 payloads per namespace.
- `IPayloadHandler`, `IPayloadContext` (`player`, `enqueueWork`, `flow`, `disconnect`, `reply`),
  `DirectionalPayloadHandler` and `HandlerThread`.
- `PacketDistributor`: `sendToServer`, `sendToPlayer`, `sendToPlayersInDimension`, `sendToPlayersNear`,
  `sendToAllPlayers`, `sendToPlayersTrackingEntity`, `sendToPlayersTrackingEntityAndSelf` and
  `sendToPlayersTrackingChunk`. A payload is not sent to a peer that cannot read it.
- Protocol version: each namespace's channel version is `<mod's protocol version>-<8 hex digits>`, a hash of the
  payload set and the kit's wire version `seamkit-net:1`.
- Readable disconnects at join for a version mismatch or a missing side:
  `Seam Kit channel '<namespace>' version mismatch: server <version>, client <version>. Install matching mod
  versions.`, with `missing` for a side without the channel. On Forge, a client missing a kit-using mod that
  registers content is refused first by Forge's registry check, so the kit's text shows only when the client passes
  Forge's checks (for example a vanilla client).
- On every server-side join refusal, the server logs `Seam Kit refused <name>: <text>` at INFO on the `seamkit`
  logger, just before disconnecting with `<text>`. On Forge `<name>` is the player's name; on Fabric, which refuses
  during login, it is the login's user name (`ServerLoginPacketListenerImpl#getUserName`: the game profile and the
  address, or the address alone).
- Payload size limits as vanilla 1.20.1: 1,048,576 bytes to the client, 32,767 bytes to the server. An oversized
  payload fails at the sender with a clear error, not a kick.
- `PayloadLimits`: the two limits as `CLIENTBOUND_MAX` and `SERVERBOUND_MAX`, and the check the backends use.
- Forge backend: one channel per namespace, `<namespace>:seamkit`, checked when a player joins. Fabric backend:
  each payload on its own id, with the version check in the login phase.

#### Platform and compatibility

- Classes and members whose Javadoc marks them Internal (for example `JoinCheck`, `NetworkMessages`,
  `ProtocolHash`, `PayloadWire`, `SeamPlatform`, `NetworkBackend` and `Payloads.freeze`) are shared with the
  loader backends, are not a stable API for other mods, and are outside the version promise.
- Three artifacts: `io.github.livingtable-ctrl:seamkit-common`, `seamkit-forge` and `seamkit-fabric`.
- One Forge jar for Forge 47.1.3 and newer and for NeoForge 47.1.x.
- No mixins, access transformers, access wideners or coremods.
- Silent when unused: installed alone, the kit adds no registry entries, network channels, saved data, tags,
  commands or log lines. The Forge `mods.toml` uses `displayTest = "IGNORE_ALL_VERSION"`.
- The Fabric jar refuses to start under Sinytra Connector on Forge: "seamkit-fabric is running under Sinytra
  Connector next to Forge; install only the Forge build of Seam Kit (seamkit-forge)."

### Requirements

- Minecraft 1.20.1 and Java 17.
- Forge 47.1.3 or newer (`[47.1.3,)`, loader `[47,)`), or NeoForge 47.1.x with the Forge jar.
- Fabric Loader 0.14.21 or newer and Fabric API 0.92.6+1.20.1 or newer.

### Checks

- Round-trip tests for the codecs; a planted codec that drops or reorders a field must fail them.
- The API-shape compile test: Bibliocraft Legacy 1.21.1 call sites compile with import changes, apart from the
  differences listed in `NOTES/api-differences.md`.
- GameTests on Forge and Fabric, and coexistence runs of them: on Forge with NeoBackports, Architectury, Connector
  and Forgified Fabric API, on Fabric with Architectury.
- Real-client runtime round trips in CI on Forge, Fabric and NeoForge.
- Network compatibility cases in CI: same version, mismatch, missing client, vanilla client.
- The Connector check in CI (job `connector-forge`): the Fabric jar stops a Forge server that runs Connector, and
  a Fabric jar without the refusal (the planted fault) must make the check fail.
- The no-mixin jar check on every jar the kit's modules build (the test-mod and helper-mod jars excluded).
- The silent-when-unused check on installed Forge and Fabric dedicated servers.
- NBT safety tests: components survive a save and reload, unknown ids survive, and a stack saved by vanilla alone
  keeps its kit data. A real world booted without the kit and again with it was not tested.

### Known differences from 1.21

See [docs/usage.md](docs/usage.md#differences-from-121) and
[NOTES/api-differences.md](NOTES/api-differences.md).

### Not in this release

- Data attachments with sync (a later milestone).
- Public Maven hosting, Modrinth and CurseForge pages. Get the jars from the GitHub Release or build them.

### Build and CI

- GitHub Actions cache steps use `actions/cache` and `actions/cache/restore` 6.1.0 (Dependabot).

[0.1.0+1.20.1]: https://github.com/livingtable-ctrl/seamkit/releases/tag/v0.1.0%2B1.20.1
