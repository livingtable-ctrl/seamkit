# How Seam Kit item data maps to real 1.21 components

**Storage on 1.20.1:**

- Custom components live at `tag["seamkit:components"]["<id>"]`, stored as the component's persistent codec output.
- When a world is upgraded to 1.20.5+, vanilla moves leftover item NBT into `minecraft:custom_data`, so the data arrives at `custom_data["seamkit:components"]["<id>"]`.
- A 1.21-side hook moves each known id into its real component.

**Vanilla components** (`DataComponents`, the same class name as 1.21) are views onto vanilla's own 1.20.1 NBT, which vanilla's 1.20.5 fixers already upgrade, so they need no 1.21-side hook. Their 1.21 ids are the same as Seam Kit's. Read-only rows have no 1.20.1 storage of their own: the value comes from the item.

**Codec notes for every component:**

- A registered component whose codec contains `CompoundTag.CODEC` turns lists of ints, longs or bytes into int, long or byte arrays when it is encoded or decoded under `RegistryOps` (as the kit's storage and stream codecs do). This is vanilla `NbtOps`/DFU behaviour, and a 1.21 mod's component behaves the same. Seam Kit's `CustomData` codec passes tags through unchanged to avoid it.
- NBT strings over 65535 UTF-8 bytes are blanked to `""` by vanilla's own world save (`StringTag.write`) on both 1.20.1 and 1.21. The kit's stream codecs refuse them with an `EncoderException` instead, but cannot protect the world save.

| Component id | Seam Kit storage on 1.20.1 | Real 1.21 component | Notes |
|---|---|---|---|
| `minecraft:custom_name` | `display.Name` (JSON string) | `minecraft:custom_name` | Codec: the component as a JSON string (1.21.1's flat shape). Bad JSON reads as absent and is left in place. |
| `minecraft:lore` | `display.Lore` (list of JSON strings) | `minecraft:lore` | Codec: a list of JSON strings, at most 256 (`ItemLore.MAX_LINES`). Absent reads `ItemLore.EMPTY`; writing EMPTY removes `Lore`. Writes have no line cap, as vanilla 1.20.1. A line that is not valid JSON text reads as its raw string in plain text (as 1.20.5's upgrade does); a `Lore` that is not a list of strings reads as empty. |
| `minecraft:dyed_color` | `display.color` (int); `HideFlags` bit 64 = `show_in_tooltip: false` | `minecraft:dyed_color` | Codec: `{rgb: int, show_in_tooltip: bool = true}`, or a bare int. |
| `minecraft:damage` | `Damage` (int) | `minecraft:damage` | Codec: non-negative int (writes clamp negatives to 0, as vanilla's `setDamageValue`). Reads 0 on a damageable item without `Damage`. |
| `minecraft:unbreakable` | `Unbreakable:1b`; `HideFlags` bit 4 = `show_in_tooltip: false` | `minecraft:unbreakable` | Codec: `{show_in_tooltip: bool = true}`. |
| `minecraft:map_id` | `map` (int) | `minecraft:map_id` | Codec: int. |
| `minecraft:custom_data` | Every item-tag key except the owned ones (`seamkit:components` and the vanilla keys 1.20.5 componentizes; list in `CustomDataAccessor`) | `minecraft:custom_data` | Codec: compound tag. 1.20.5 moves the leftover keys into custom data, so the same keys land there. The item-specific keys are owned on subclasses too: a modded `BundleItem` hides `Items`, a modded `MobBucketItem` hides the bucket keys, and a modded `SuspiciousStewItem` hides `Effects`, while 1.20.5's fixer moves those keys only for the vanilla item ids. A 1.21 port of such an item must carry them across itself. |
| `minecraft:max_damage` | Read-only: `getMaxDamage()` when positive | `minecraft:max_damage` | Codec: positive int. Comes from the item; nothing to carry across. |
| `minecraft:max_stack_size` | Read-only: `getMaxStackSize()` | `minecraft:max_stack_size` | Codec: int 1 to 99, as 1.21. Comes from the item, unclamped: a Forge item may report more than 99, which reads fine but fails to encode with the codec. |
| `minecraft:rarity` | Read-only: the item's base rarity (no enchantment bump) | `minecraft:rarity` | Codec: lowercase enum name. Comes from the item. |
| `minecraft:food` | Read-only: the loader's food properties (stack-aware on Forge) | `minecraft:food` | No codec on 1.20.1 (it always fails); value type is 1.20.1's `FoodProperties`. Comes from the item. |
