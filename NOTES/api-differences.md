# Allowed API differences from 1.21

Each Seam Kit API that differs from the real 1.21 / NeoForge 21.1 API, with the reason. The API-shape compile test allows only these differences. Everything else must compile with import changes alone.

| 1.21 call | Seam Kit call | Reason |
|---|---|---|
| `stack.get(T)` / `stack.set(T, v)` / `stack.has(T)` / `stack.remove(T)` | `Components.get(stack, T)` / `Components.set(stack, T, v)` / `Components.has(stack, T)` / `Components.remove(stack, T)` | Adding methods to `ItemStack` would need a mixin or interface injection, both forbidden |
| `ResourceLocation.fromNamespaceAndPath(ns, p)` / `ResourceLocation.parse(s)` | `Ids.of(ns, p)` / `Ids.parse(s)` | Missing in vanilla 1.20.1, NeoForge 47.1 and older Forge 47.x |
| `Components.remove` on a defaulted component makes `has()` false | `get()` returns the default again | 1.20.1 NBT has no "removed" marker without breaking stacking |
| `networkSynchronized(...)` | Accepted, but has no effect | All item NBT already reaches the client on 1.20.1 |
| Configuration-phase payloads | Send the data on player join instead | 1.20.1 has no configuration phase |
