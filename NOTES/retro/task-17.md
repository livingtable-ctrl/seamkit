RETRO task-17 (NBT safety tests: unknown ids, saves without the kit, kit removal, chest save GameTest)

- `CompoundTag` keeps its keys in a `HashMap`, so a compound read back from bytes can write its keys in another order than a saved copy with the same content. For a byte-identity check, compare the `NbtIo` bytes of two `ItemStack.save` outputs, and check a parsed compound with `equals`.
- Fabric's GameTest report writes `classname` before `name` on each `<testcase>`. A report parser that expects `name` first finds no cases. Prove a parser on a real report, not only on a fixture written by hand.
- Planted faults that need a source edit run best on a copy of the worktree (`git ls-files -co --exclude-standard`). Restore the pristine file in the copy before each plant, and one copy reuses its Gradle outputs across every plant.
- A planted fault should fail exactly the tests it targets. Check the full set of failing tests, not just "something failed", so a broken environment can't pass as the expected red run.
- A `cd` inside a compound shell command moves this app's working directory for the rest of the session. Use absolute paths, or `cd` back in the same command.
