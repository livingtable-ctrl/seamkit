RETRO task-8 (implicit block-entity components and the opt-in seamkit:copy_components loot function)

- 1.20.1 `GameTestHelper.destroyBlock` calls `destroyBlock(pos, false)`, so it drops nothing. A drop test must call `level.destroyBlock(absolutePos, true)`.
- Fabric API skips vanilla's registry freeze at bootstrap and freezes the built-in registries at server or client start. A Fabric registration after `onInitialize` still succeeds until then.
- In the Fabric unit-test JVM the built-in registries are never frozen, so a test that "only checks" a registration really registers. Test the frozen path on a private `MappedRegistry`.
- `BlockEntityType.BlockEntitySupplier` is package-private in the vanilla-mode common module. Build block entity types in each loader's entrypoint.
- Forge constructs mods in parallel, so an API call from another mod can run before the kit's own constructor. Reach the kit's mod bus through `ModList` instead of a field the constructor sets.
- A gate's generator takes every backticked lowerCamel word in a brief's Step 1 as a test name, including `setPlacedBy` and `isSameItemSameTags`. Keep method names that are not tests out of backticks there.
- A "skip when the stack has `BlockEntityTag`" rule must count the kit's own writers: the `CONTAINER` view writes `BlockEntityTag.Items` without `id`, while vanilla Ctrl+pick, `saveToItem` and `set_contents` always add `id`.
- On the skip path nothing from the item applies, `display.Name` included. Vanilla 1.20.1 blocks apply the hover name in `setPlacedBy` themselves, so ports must too.
- `BlockItem.setBlockEntityData` replaces the whole `BlockEntityTag`, and removes it for an empty tag. Call `collectToItem` after `saveToItem`, never before.
- Never write "verified" about upgrade behaviour no one ran. Mark 1.20.5 fixer claims "expected, not checked here", and make the 1.21 hook DataFix old `{Slot, id, Count, tag}` entries before moving them.
- Run GameTest planted faults in a fresh `git checkout-index` export, so a reviewer reading the working tree never sees a planted fault, and so a root `./gradlew clean` would not delete the export mid-run.
