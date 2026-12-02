RETRO task-6 (vanilla DataComponents, simple set)

- 1.20.1 `StringTag.write` silently writes `""` for a string over 65535 modified-UTF-8 bytes. The kit's NBT stream codecs now refuse such strings and keys before writing anything.
- `CompoundTag.CODEC` under `RegistryOps` rebuilds the tag through `Dynamic.convert`, and `NbtOps` turns an all-int list into an int array. Pass tags through unchanged when the ops are NBT.
- DFU 6's `optionalFieldOf` swallows a wrong-typed value and uses the default; 1.21 reports an error. Strict optional fields need a small custom `MapCodec`.
- 1.20.1 `resetHoverName` sets the tag to null directly, skipping `setTag(null)`, so a damageable stack loses `Damage:0` and stops stacking. Remove through the kit's own cleanup.
- Vanilla `getHoverName` deletes a bad `Name` while reading. A read path must parse the name itself.
- In 1.21 every item carries some default components (`LORE` empty, `RARITY`, `MAX_STACK_SIZE`), so reading them on a fresh stack is not null.
- Reading a whole lore list as empty because of one bad line loses the good lines on the next update. Read the bad line as plain text, as the 1.20.5 upgrade does.
- The gate generator takes every backticked lowerCamel word in a brief's Step 1 as a test name. Keep only test names in backticks there; a name with no capital (`ids`) needs `--extra`.
- Owner decision (2026-12-01): a blind `set` of `CUSTOM_DATA` never deletes keys; only a read-modify-write (`update`) does, so other mods' NBT is never wiped.
