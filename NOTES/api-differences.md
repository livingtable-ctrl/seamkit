# Allowed API differences from 1.21

Each Seam Kit API that differs from the real 1.21 / NeoForge 21.1 API, with the reason. The API-shape compile test allows only these differences. Everything else must compile with import changes alone.

| 1.21 call | Seam Kit call | Reason |
|---|---|---|
| `stack.get(T)` / `stack.set(T, v)` / `stack.has(T)` / `stack.remove(T)` | `Components.get(stack, T)` / `Components.set(stack, T, v)` / `Components.has(stack, T)` / `Components.remove(stack, T)` | Adding methods to `ItemStack` would need a mixin or interface injection, both forbidden |
| `ResourceLocation.fromNamespaceAndPath(ns, p)` / `ResourceLocation.parse(s)` | `Ids.of(ns, p)` / `Ids.parse(s)` | Missing in vanilla 1.20.1, NeoForge 47.1 and older Forge 47.x |
| `Components.remove` on a defaulted component makes `has()` false | `get()` returns the default again | 1.20.1 NBT has no "removed" marker without breaking stacking |
| `networkSynchronized(...)` | Accepted, but has no effect | All item NBT already reaches the client on 1.20.1 |
| Configuration-phase payloads | Send the data on player join instead | 1.20.1 has no configuration phase |
| `ItemStack.STREAM_CODEC` | `SeamCodecs.ITEM_STACK` | Seam Kit cannot add static fields to vanilla classes (no mixins). The wire carries `stack.getTag()`, not 1.21 data components |
| `ItemStack.OPTIONAL_STREAM_CODEC` | `SeamCodecs.OPTIONAL_ITEM_STACK` | Same reason as `ItemStack.STREAM_CODEC` |
| `ComponentSerialization.STREAM_CODEC` | `SeamCodecs.COMPONENT` | `ComponentSerialization` does not exist on 1.20.1, and vanilla classes cannot be extended; it uses `FriendlyByteBuf#writeComponent` |
| `DeferredRegister.DataComponents#registerComponentType` / `Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, id, type)` | `Components.register(id, builder -> builder.persistent(codec))` | There is no data component registry on 1.20.1, and a game registry would be an eager registration |
| `Item.Properties#component(type, value)` | `Components.registerDefault(item, type, value)` | `Item.Properties` cannot be extended without a mixin; the default is looked up by item at read time |
| `stack.getOrDefault(T, fallback)` / `stack.update(T, fallback, fn)` | `Components.getOrDefault(stack, T, fallback)` / `Components.update(stack, T, fallback, fn)` | Same reason as `stack.get`: no methods can be added to `ItemStack` |
