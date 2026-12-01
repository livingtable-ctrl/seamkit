RETRO task-4 (RegistryFriendlyByteBuf and SeamCodecs)

- On a defaulted registry (items, blocks), `getId` returns the default's id for a value that isn't registered. Check `byId(id) == value` before writing an id.
- In 1.20.1, `readComponent` returns `null` for `""` and `"null"` JSON instead of throwing. Null-check it and throw `DecoderException`.
- In 1.20.1, `ItemStack.setTag(null)` and the `ItemStack(ItemLike, int)` constructor both write `Damage:0` onto damageable items, so an untagged damageable stack cannot exist. Call `setTag` only for a non-null wire tag.
- `FriendlyByteBuf#writeComponent` and `readComponent` both cap the JSON at 262144 characters. (Corrected in Cleanup 1: the earlier note said writes cap at 32767, which a 300000-character test disproved.)
- Generating a gate file must never overwrite one that already holds evidence; the generator now refuses.
- `git grep --no-index` only reads files under the current folder. Put a scan's planted-path control inside the work folder, not the system temp folder.
