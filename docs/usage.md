# Using Seam Kit

Seam Kit is a library mod for Minecraft 1.20.1 on Forge 47.1.3 or newer and on Fabric with Fabric API. It gives
mods backported from 1.21 loader-neutral stand-ins for 1.21 APIs: `StreamCodec` and `ByteBufCodecs`, item data
components (`DataComponentType`, `Components`, `DataComponents`), block-entity implicit components and the
`seamkit:copy_components` loot function, and `CustomPacketPayload` networking. In most places a port changes
only its imports. Where the kit differs from 1.21, this page and `NOTES/api-differences.md` say so.

The kit uses no mixins, and it does nothing until a mod calls into it.

**0.x is unstable.** Every 0.x minor release is breaking. Depend on the range `[0.1,0.2)`.

This page is for 0.1.0+1.20.1. The Java examples below use the mod id `examplemod`; each one is a complete file.

## Getting the artifacts

There is no public Maven repository and no Modrinth or CurseForge page. Get the artifacts in one of two ways:

- **Build from source** (needs JDK 17): clone the repository, check out the tag `v0.1.0+1.20.1` and run
  `./gradlew publishToMavenLocal`. Then add `mavenLocal()` to your `repositories`.
- **Download the jars** from the GitHub Release `v0.1.0+1.20.1` and put them, with their file names unchanged, in
  a folder of your project, such as `libs`. Then add a flat-dir repository: `flatDir { dirs 'libs' }`. Tested
  with ModDevGradle 2.0.77 and Loom 1.9.2: the common, Forge and Fabric blocks below resolved from such a folder
  holding the three jars, the Forge `jarJar` range included.

The three Maven coordinates, all at version `0.1.0+1.20.1`:

| Artifact | What it is |
|---|---|
| `io.github.livingtable-ctrl:seamkit-common` | The loader-neutral API, for compiling a `common` module only |
| `io.github.livingtable-ctrl:seamkit-forge` | The Forge mod jar: the common classes plus the Forge backend |
| `io.github.livingtable-ctrl:seamkit-fabric` | The Fabric mod jar: the common classes plus the Fabric backend |

Install only one loader jar. The Fabric jar refuses to start next to Sinytra Connector on Forge, with the message
"seamkit-fabric is running under Sinytra Connector next to Forge; install only the Forge build of Seam Kit
(seamkit-forge)."

## Dependency setup

This repository builds `common` and `forge` with ModDevGradle `legacyforge` 2.0.77 and `fabric` with Fabric Loom
1.9.2. The blocks below use those plugins' configuration names.

How each published jar is mapped:

| Artifact | Built by | Minecraft names in the jar |
|---|---|---|
| `seamkit-forge` | `reobfJar` | SRG, as Forge runs them |
| `seamkit-fabric` | `remapJar` | intermediary, as Fabric runs them |
| `seamkit-common` | `reobfJar` | SRG as well: its Gradle metadata says `minecraft_mappings=srg` |

The SRG and intermediary jars must go through a remapping configuration (`modImplementation`, `modCompileOnly`)
so that your dev environment sees Mojang names.

### Common module

For a `common` module built with ModDevGradle `legacyforge` in vanilla mode (`legacyForge { mcpVersion = ... }`),
as this repository's own is. Common modules built with Loom or Architectury are not covered here.

```groovy
dependencies {
    modCompileOnly 'io.github.livingtable-ctrl:seamkit-common:0.1.0+1.20.1'
}
```

`modCompileOnly` maps the SRG jar back to Mojang names. The common jar is for compiling only: the loader jars
already contain the same classes.

### Forge

```groovy
dependencies {
    modImplementation 'io.github.livingtable-ctrl:seamkit-forge:0.1.0+1.20.1'
    jarJar('io.github.livingtable-ctrl:seamkit-forge') {
        version {
            strictly '[0.1,0.2)'
            prefer '0.1.0+1.20.1'
        }
    }
}
```

`modImplementation` puts the kit, mapped to Mojang names, on your compile and dev runtime classpaths. `jarJar`
embeds the published SRG jar in your mod jar and records the range `[0.1,0.2)` for it. Declare the dependency in
`META-INF/mods.toml` too:

```toml
[[dependencies.examplemod]]
modId = "seamkit"
mandatory = true
versionRange = "[0.1,0.2)"
ordering = "AFTER"
side = "BOTH"
```

These are the values the kit's own test mod declares. `side = "BOTH"` fits a mod with payloads, which need the kit
on both sides.

### Fabric

```groovy
dependencies {
    modImplementation 'io.github.livingtable-ctrl:seamkit-fabric:0.1.0+1.20.1'
    include 'io.github.livingtable-ctrl:seamkit-fabric:0.1.0+1.20.1'
}
```

`include` nests the published intermediary jar in your mod jar. Give the range in `fabric.mod.json`:

```json
{
    "depends": {
        "seamkit": ">=0.1.0 <0.2.0"
    }
}
```

From a Maven repository such as `mavenLocal()`, the `seamkit-fabric` metadata lists Fabric Loader `0.20.1` and
Fabric API `0.92.6+1.20.1` as runtime dependencies, so Gradle may raise those two on your dev runtime classpath.
The kit itself needs only Fabric Loader 0.14.21 and Fabric API 0.92.6+1.20.1 or newer (see "Requirements" in
`CHANGELOG.md`).

## Examples

All examples use only `seamkit-common` and vanilla 1.20.1, so they belong in a `common` module. Loader-specific
code (registering blocks, listening to events) is described in the text.

### A component type with a default

```java
// File: com/example/seamdocs/ExampleComponents.java
package com.example.seamdocs;

import com.mojang.serialization.Codec;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.compat.Ids;
import io.github.livingtablectrl.seamkit.component.Components;
import io.github.livingtablectrl.seamkit.component.DataComponentType;
import net.minecraft.world.item.Item;

public final class ExampleComponents {
    /** The highest charge an item can hold. */
    public static final int MAX_CHARGE = 100;

    /** 1.21: DeferredRegister.DataComponents#registerComponentType. */
    public static final DataComponentType<Integer> CHARGE = Components.register(Ids.of("examplemod", "charge"),
            builder -> builder.persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT));

    private ExampleComponents() {}

    /** Loads this class, so the static fields above register. Call it from your mod constructor or onInitialize. */
    public static void init() {}

    /** 1.21: Item.Properties#component(CHARGE, 0). Call it once the item exists. */
    public static void addDefaults(Item item) {
        Components.registerDefault(item, CHARGE, 0);
    }
}
```

- `Components.register` registers nothing in a game registry, so it can run in a static field. An id in the
  `minecraft` namespace, or one already registered, throws `IllegalStateException`.
- Make sure the class that holds the `Components.register` calls is loaded during your mod's construction (Forge)
  or `onInitialize` (Fabric), for example by calling an empty `init()` as above. Then the ids exist before loot
  tables load and before players join.
- `networkSynchronized` is accepted and has no effect on the wire (see "Differences from 1.21").
- An item default is never written to the stack. Call `registerDefault` once the item object exists, for example
  right after your loader code creates it, as the kit's test mod does.
- `Ids.of`, `Ids.parse` and `Ids.withDefaultNamespace` stand in for 1.21's `ResourceLocation` factory methods.

### Reading and writing components

```java
// File: com/example/seamdocs/ChargeExamples.java
package com.example.seamdocs;

import io.github.livingtablectrl.seamkit.component.Components;
import io.github.livingtablectrl.seamkit.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

public final class ChargeExamples {
    private ChargeExamples() {}

    /** 1.21: stack.getOrDefault(CHARGE, 0). */
    public static int charge(ItemStack stack) {
        return Components.getOrDefault(stack, ExampleComponents.CHARGE, 0);
    }

    /** 1.21: stack.set(CHARGE, value). */
    public static void setCharge(ItemStack stack, int value) {
        Components.set(stack, ExampleComponents.CHARGE, value);
    }

    /** 1.21: stack.update(CHARGE, 0, c -> c + amount). */
    public static void addCharge(ItemStack stack, int amount) {
        Components.update(stack, ExampleComponents.CHARGE, 0, c -> c + amount);
    }

    /** A vanilla component: this writes 1.20.1's display.Name. */
    public static void rename(ItemStack stack, String name) {
        Components.set(stack, DataComponents.CUSTOM_NAME, Component.literal(name));
    }
}
```

- Kit components live in the item tag under one key, `seamkit:components`, a compound keyed by component id.
  A value equal to the item default is not written, and an emptied compound (then an emptied tag) is removed, so
  stacks keep stacking.
- Ids the kit does not know (a removed mod's) are kept. Removing the kit leaves the NBT on the item, and the data
  comes back when the kit is installed again. `NOTES/component-mapping.md` explains how the data reaches 1.21.
- `DataComponents` types read and write vanilla's own 1.20.1 NBT (`display.Name`, `Damage`, `Enchantments` and
  so on), never `seamkit:components`.
- `get`, `getOrDefault`, `has`, `set`, `remove`, both `update` forms and `registerDefault` also take a `Supplier`
  of the type, such as a NeoForge-style `DeferredHolder` field. The supplier is read at every call.

### A payload and its registration

```java
// File: com/example/seamdocs/SetChargePayload.java
package com.example.seamdocs;

import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.compat.Ids;
import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import io.netty.buffer.ByteBuf;

/** Sent by the client: set the charge of the item in an inventory slot. */
public record SetChargePayload(int slot, int charge) implements CustomPacketPayload {
    public static final Type<SetChargePayload> TYPE = new Type<>(Ids.of("examplemod", "set_charge"));
    public static final StreamCodec<ByteBuf, SetChargePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SetChargePayload::slot,
            ByteBufCodecs.VAR_INT, SetChargePayload::charge,
            SetChargePayload::new);

    @Override
    public Type<SetChargePayload> type() {
        return TYPE;
    }
}
```

```java
// File: com/example/seamdocs/ChargeSyncPayload.java
package com.example.seamdocs;

import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.compat.Ids;
import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import io.netty.buffer.ByteBuf;

/** Sent by the server: the player's total charge. */
public record ChargeSyncPayload(int total) implements CustomPacketPayload {
    public static final Type<ChargeSyncPayload> TYPE = new Type<>(Ids.of("examplemod", "charge_sync"));
    public static final StreamCodec<ByteBuf, ChargeSyncPayload> STREAM_CODEC =
            ByteBufCodecs.VAR_INT.map(ChargeSyncPayload::new, ChargeSyncPayload::total);

    @Override
    public Type<ChargeSyncPayload> type() {
        return TYPE;
    }
}
```

```java
// File: com/example/seamdocs/ExampleNetwork.java
package com.example.seamdocs;

import io.github.livingtablectrl.seamkit.component.Components;
import io.github.livingtablectrl.seamkit.network.IPayloadContext;
import io.github.livingtablectrl.seamkit.network.Payloads;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

public final class ExampleNetwork {
    /** The last total the server sent; read by client code. */
    public static final AtomicInteger LAST_TOTAL = new AtomicInteger();

    private ExampleNetwork() {}

    /**
     * 1.21: RegisterPayloadHandlersEvent#registrar("1"). Call it from your Forge mod constructor or from your Fabric
     * ModInitializer#onInitialize.
     */
    public static void register() {
        Payloads.registrar("examplemod", "1")
                .playToServer(SetChargePayload.TYPE, SetChargePayload.STREAM_CODEC, ExampleNetwork::onSetCharge)
                .playToClient(ChargeSyncPayload.TYPE, ChargeSyncPayload.STREAM_CODEC,
                        (payload, context) -> LAST_TOTAL.set(payload.total()));
    }

    /** Runs on the server thread: handlers run on the main thread unless registered with executesOn(NETWORK). */
    private static void onSetCharge(SetChargePayload payload, IPayloadContext context) {
        // The values come from the client: check them all before acting on them.
        Player player = context.player();
        if (payload.slot() < 0 || payload.slot() >= player.getInventory().getContainerSize()) {
            return;
        }
        ItemStack stack = player.getInventory().getItem(payload.slot());
        if (!Components.has(stack, ExampleComponents.CHARGE)) {
            return;
        }
        int charge = Math.max(0, Math.min(payload.charge(), ExampleComponents.MAX_CHARGE));
        ChargeExamples.setCharge(stack, charge);
    }
}
```

- `Payloads.registrar(namespace, version)` replaces NeoForge's registrar event. Every payload id must be in that
  namespace, and the namespace keeps one version: asking again with another version throws.
- When to call it: on **Forge**, during your mod's construction. Registration freezes at the first `RegisterEvent`
  on the kit's mod bus. On **Fabric**, during `ModInitializer#onInitialize`. Registration freezes after every
  mod's `onInitialize`, at the kit's `client` or `server` entrypoint. Registering after the freeze throws
  `IllegalStateException`.
- `optional()` gives a registrar whose payloads are optional: they are not sent to a peer that cannot read them.
  Without it, payloads are required. The join check works per namespace: a peer may lack a namespace only when
  every payload in it is optional, and a different version is refused either way. So keep optional payloads in a
  namespace of their own; one required payload in a namespace makes the whole namespace required.
- A namespace holds at most 256 payloads.
- The `commonToClient`, `commonToServer` and `commonBidirectional` methods register play payloads. There are no
  `configuration*` methods. `DirectionalPayloadHandler` picks a handler by side for `playBidirectional`.
- `IPayloadContext` has `player()`, `enqueueWork(...)`, `flow()`, `disconnect(Component)` and `reply(payload)`.
  `enqueueWork` always queues the task on the receiving side's main thread, also when called there.

### Sending payloads

```java
// File: com/example/seamdocs/ExampleSends.java
package com.example.seamdocs;

import io.github.livingtablectrl.seamkit.network.PacketDistributor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

public final class ExampleSends {
    private ExampleSends() {}

    /** Client side: ask the server to set a slot's charge. */
    public static void requestCharge(int slot, int charge) {
        PacketDistributor.sendToServer(new SetChargePayload(slot, charge));
    }

    /** Server side: one player. Also the place for data 1.21 sends in the configuration phase. */
    public static void onPlayerJoined(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new ChargeSyncPayload(0));
    }

    /** Server side: every player within 32 blocks of a block. */
    public static void announceNear(ServerLevel level, BlockPos pos, int total) {
        PacketDistributor.sendToPlayersNear(level, null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                32, new ChargeSyncPayload(total));
    }

    /** Server side: every player in a dimension. */
    public static void announceInDimension(ServerLevel level, int total) {
        PacketDistributor.sendToPlayersInDimension(level, new ChargeSyncPayload(total));
    }
}
```

- The other methods are `sendToAllPlayers`, `sendToPlayersTrackingEntity`, `sendToPlayersTrackingEntityAndSelf`
  and `sendToPlayersTrackingChunk`. The two entity methods must run on the server thread.
- Every payload must be registered for the direction it is sent in, or the call throws `IllegalArgumentException`
  before anything is sent. Several payloads in one call are sent one by one, in order.
- A payload is not sent to a peer that cannot read it.
- Size limits are vanilla 1.20.1's: 1,048,576 bytes to the client, 32,767 bytes to the server. On Forge the
  payload's one-byte index counts towards the limit. A payload over the limit fails at the sender with
  `IllegalArgumentException` ("Payload <id> is <n> bytes; the 1.20.1 <direction> limit is <limit>").
- Call `onPlayerJoined` from your loader's join event. The kit's test mod uses
  `PlayerEvent.PlayerLoggedInEvent` on Forge and `ServerPlayConnectionEvents.JOIN` on Fabric.

### Block-entity implicit components

1.21 moves block-entity state to and from the item by itself. On 1.20.1 the block entity implements
`SeamImplicitComponents`, the block calls `BlockEntityComponents.applyFromItem` when it is placed, and the drop
uses the `seamkit:copy_components` loot function.

```java
// File: com/example/seamdocs/ChargeBlockEntity.java
package com.example.seamdocs;

import io.github.livingtablectrl.seamkit.component.SeamImplicitComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

public class ChargeBlockEntity extends BlockEntity implements SeamImplicitComponents {
    private int charge;

    public ChargeBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** 1.21: applyImplicitComponents(BlockEntity.DataComponentInput). */
    @Override
    public void applyImplicitComponents(ComponentReader in) {
        charge = in.getOrDefault(ExampleComponents.CHARGE, 0);
    }

    /** 1.21: collectImplicitComponents(DataComponentMap.Builder). */
    @Override
    public void collectImplicitComponents(ComponentWriter out) {
        out.set(ExampleComponents.CHARGE, charge);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        charge = tag.getInt("charge");
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("charge", charge);
    }
}
```

```java
// File: com/example/seamdocs/ChargeBlock.java
package com.example.seamdocs;

import io.github.livingtablectrl.seamkit.component.BlockEntityComponents;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

public class ChargeBlock extends BaseEntityBlock {
    private final Supplier<BlockEntityType<ChargeBlockEntity>> type;

    public ChargeBlock(Properties properties, Supplier<BlockEntityType<ChargeBlockEntity>> type) {
        super(properties);
        this.type = type;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ChargeBlockEntity(type.get(), pos, state);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    /** 1.21 applies the item's components itself; on 1.20.1 the block does it. */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        BlockEntity be = level.getBlockEntity(pos);
        if (be != null) {
            BlockEntityComponents.applyFromItem(be, stack);
        }
    }
}
```

The block's loot table, for example `data/examplemod/loot_tables/blocks/charge_block.json`:

```json
{
  "type": "minecraft:block",
  "pools": [
    {
      "rolls": 1.0,
      "bonus_rolls": 0.0,
      "entries": [
        {
          "type": "minecraft:item",
          "name": "examplemod:charge_block",
          "functions": [
            {
              "function": "seamkit:copy_components",
              "source": "block_entity",
              "include": ["examplemod:charge"]
            }
          ]
        }
      ],
      "conditions": [
        {
          "condition": "minecraft:survives_explosion"
        }
      ]
    }
  ]
}
```

- The `seamkit:copy_components` loot function type exists only after a mod calls
  `SeamLoot.enableCopyComponents()`. Without that call, a loot table that uses it fails to load.
  - **Forge:** call it in your mod's constructor, before the registry events.
  - **Fabric:** call it in `ModInitializer#onInitialize`.
  - Calling it from several mods is safe. Calling it too late throws `IllegalStateException`, and the message says
    when to call it.
- `source` must be `"block_entity"`. `include` and `exclude` are optional lists of component ids, kit ids and
  `minecraft:` ids of `DataComponents`. An unknown id in either list makes the whole loot table fail to load, as in
  1.21, so do not list ids from optional mods.
- A value that cannot be written is skipped with one WARN per id. Defaults are not written, so a block broken
  untouched drops a stack that stacks with a crafted one.
- In Java code, `CopyComponentsFunction.copyComponents(CopyComponentsFunction.Source.BLOCK_ENTITY)` builds the same
  function, with `include` and `exclude` on its builder.
- `applyFromItem` does nothing, and returns false, when the stack has no `seamkit:components` and its
  `BlockEntityTag` holds a key other than `Items` (vanilla block-entity data, such as a creative Ctrl+pick). Then
  the block entity keeps what vanilla loaded. If such a stack has a custom name, set it on the block entity in
  `setPlacedBy` yourself, as vanilla 1.20.1 container blocks do.
- Do not call `BlockEntityComponents.collectToItem` from `Block#getCloneItemStack`: a plain pick must give a plain
  item, which 1.20.1's survival pick needs to find the matching slot. The exception is a block whose 1.21
  `getCloneItemStack` itself adds block-entity data to a plain pick (banners, for example): do the same there, with
  `collectToItem` or `Components.set`. Otherwise use `collectToItem` only for stacks your mod builds itself.
- Do not mix `seamkit:copy_components` with anything that writes `BlockEntityTag` in the same loot table
  (vanilla `copy_nbt` or `set_nbt` into `BlockEntityTag`, or `set_contents`). Carry container contents with
  `DataComponents.CONTAINER` instead. The full rules are in the `BlockEntityComponents` Javadoc.
- There is no `super.applyImplicitComponents(...)`: vanilla 1.20.1 block entities do not implement the interface,
  so port code that calls it must handle those components itself.

## Vanilla components (`DataComponents`)

`io.github.livingtablectrl.seamkit.component.DataComponents` has 1.21's class name, field names and ids. Each
field is a view onto vanilla 1.20.1's own NBT. The kit mirrors these 16:

| Field | Id | 1.20.1 storage |
|---|---|---|
| `CUSTOM_NAME` | `minecraft:custom_name` | `display.Name` |
| `LORE` | `minecraft:lore` | `display.Lore` |
| `DYED_COLOR` | `minecraft:dyed_color` | `display.color`, `HideFlags` bit 64 |
| `DAMAGE` | `minecraft:damage` | `Damage` |
| `UNBREAKABLE` | `minecraft:unbreakable` | `Unbreakable`, `HideFlags` bit 4 |
| `MAP_ID` | `minecraft:map_id` | `map` |
| `CUSTOM_DATA` | `minecraft:custom_data` | the item tag minus the keys vanilla and the kit own |
| `MAX_DAMAGE` | `minecraft:max_damage` | read-only, from the item |
| `MAX_STACK_SIZE` | `minecraft:max_stack_size` | read-only, from the item |
| `RARITY` | `minecraft:rarity` | read-only, from the item |
| `FOOD` | `minecraft:food` | read-only, from the item; holds 1.20.1's `FoodProperties` |
| `ENCHANTMENTS` | `minecraft:enchantments` | `Enchantments`, `HideFlags` bit 1 |
| `STORED_ENCHANTMENTS` | `minecraft:stored_enchantments` | `StoredEnchantments`, `HideFlags` bit 32 |
| `WRITABLE_BOOK_CONTENT` | `minecraft:writable_book_content` | `pages`, `filtered_pages` |
| `WRITTEN_BOOK_CONTENT` | `minecraft:written_book_content` | `title`, `author`, `pages` and the other book keys |
| `CONTAINER` | `minecraft:container` | `BlockEntityTag.Items` |

The kit's `DataComponents` class has only these 16 fields; every other 1.21 `DataComponents` field is not mirrored.
The class Javadoc names three of them, with the reason:

- `ENCHANTMENT_GLINT_OVERRIDE`: 1.20.1 has no NBT for it; override `Item#isFoil` instead.
- `TOOL` and `INTANGIBLE_PROJECTILE`: 1.20.1 has no storage for them (tool rules live in the item class, and
  projectile pickup in the entity).

The full mapping, with codec notes and how each id reaches 1.21, is in `NOTES/component-mapping.md`. The value
classes (`CustomData`, `ItemLore`, `ItemEnchantments` and the others) are in
`io.github.livingtablectrl.seamkit.component.vanilla`.

## Differences from 1.21

The main ones:

- **`remove` on a component with an item default.** In 1.21, `stack.remove(T)` makes `has` false. On 1.20.1,
  `Components.remove` deletes the stored value, and then `get` returns the item default again and `has` stays true.
  `remove` returns the value `get` gave before the removal. 1.20.1 NBT has no "removed" marker that keeps
  stacking intact.
- **`networkSynchronized` is a no-op.** The builder accepts it and `DataComponentType#streamCodec()` returns the
  codec you gave, but nothing changes on the wire: on 1.20.1 all item NBT already reaches the client.
- **No configuration phase.** 1.20.1 has none, so there are no `configuration*` registrar methods. Send such data
  when the player joins (see "Sending payloads").
- **Methods on `ItemStack`** become static calls: `stack.get(T)` is `Components.get(stack, T)`, and so on.
- **Read-only vanilla components.** `set` and `remove` on `MAX_DAMAGE`, `MAX_STACK_SIZE`, `RARITY` and `FOOD`
  throw `UnsupportedOperationException`. `Components.registerDefault` throws for every `DataComponents` type.
- **`CUSTOM_DATA` never deletes another mod's keys.** A plain `set` only adds or overwrites keys, `remove` throws,
  and `Components.update` or `CustomData.update` delete only the keys your function removed.
- **Vanilla stream codecs** live in `SeamCodecs`: `ITEM_STACK`, `OPTIONAL_ITEM_STACK`, `COMPONENT`, `BLOCK_POS`,
  `GLOBAL_POS`, `STYLE` (for `Style.Serializer.TRUSTED_STREAM_CODEC`) and `STYLE_CODEC` (for
  `Style.Serializer.CODEC`).

The full list, each with its reason, is `NOTES/api-differences.md`.

## Network compatibility

- Each namespace with payloads is one channel. Its version string is `<your protocol version>-<8 hex digits>`,
  for example `1-a1b2c3d4`. The digits are a hash of the payload set (ids, directions, optional flags) and the
  kit's own wire version, `seamkit-net:1`. So the version changes when the payloads change, even if you keep the
  protocol version you passed to `Payloads.registrar`.
- When the two sides' versions differ, or a required channel is missing on one side, the player is disconnected at
  join with:

  ```
  Seam Kit channel '<namespace>' version mismatch: server <version>, client <version>. Install matching mod versions.
  ```

  A side without the channel shows `missing` as its version. A namespace whose payloads are all optional may be
  missing; a different version is still refused.
- On Forge, a client that lacks a kit-using mod which registers content (blocks, items and so on) is refused first
  by Forge's own registry check ("Failed to synchronize registry data from server"), so it never sees the kit's
  text. The kit's text shows when the client passes Forge's checks: a vanilla client, or a client whose missing mod
  has no synced registry entries.
- Each time the server's join check refuses a player, the server logs this line at INFO on the `seamkit` logger,
  just before the disconnect:

  ```
  Seam Kit refused <name>: <text>
  ```

  `<text>` is the disconnect text. On Forge, `<name>` is the player's name. On Fabric, which refuses during login,
  it is the login's user name (`ServerLoginPacketListenerImpl#getUserName`): the game profile and the address, or
  the address alone.
- A vanilla client can join a server that has the kit and only mods that do not use it.
- Payloads that are too big fail at the sender with a clear error (see "Sending payloads"); the player is not
  kicked.
