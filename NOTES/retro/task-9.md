RETRO task-9 (network common API: payloads, registrar, protocol hash, limits and distributor)

- `GameTestHelper.makeMockServerPlayerInLevel` throws a `NullPointerException` on Forge 47: its `Connection` has no channel, and Forge's patched `placeNewPlayer` reads `channel().pipeline()`. Join mocks through `PlayerList.placeNewPlayer` on a `Connection` backed by a netty `EmbeddedChannel` instead.
- Tear GameTest mocks down with `connection.onDisconnect(...)` and then `finishAndReleaseAll()`. `PlayerList.remove` alone skips the loaders' disconnect events, so a join is left without a quit.
- Add a mock to the cleanup list before `placeNewPlayer`. A join listener that throws leaves the player half-joined.
- `ResourceLocation.isValidNamespace` is private on vanilla 1.20.1 and public only in Forge's patched copy. Common code checks a namespace by constructing a `ResourceLocation`.
- 1.20.1 `ChunkMap.getPlayers(pos, false)` is a pure view-distance check, and view distance is clamped to 2..32. A chunk `clamp(v, 2, 32) + 2` away from a player is exactly out of range.
- A unit test that calls a generic seam with its own lambda re-implements the code it means to test. Drive the real overload, with raw-cast placeholders when a `ServerPlayer` cannot be built.
- `new ItemEntity(EntityType.ITEM, null)` builds in the unit-test JVM after `Bootstrap.bootStrap()`, so the wiring of entity guards can be unit-tested.
- When a backend is still a placeholder, write every Javadoc line about backend behaviour as "the contract (Task N)" from the start. "Future behaviour stated as fact" came back in three review rounds.
- Text sent through the assistant's file-writing tool turns `\uXXXX` escapes into real characters, including invisible ones. Write escapes with a script that builds the backslash itself (`String.fromCharCode(92)`), then check the file is plain ASCII.
- Vanilla `PlayerList#broadcast` counts a player as near only when strictly inside the radius (`<`). A test point at `int + 0.5` with whole-block offsets makes "exactly at the radius" exact in double, so a `<=` fault fails honestly.
