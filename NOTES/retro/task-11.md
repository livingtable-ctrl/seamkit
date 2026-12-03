RETRO task-11 (Fabric network backend: login-phase version exchange, join check, main-thread dispatch)

- On 1.20.1 `ServerLoginPacketListenerImpl.connection`/`gameProfile` are package-private and `ServerGamePacketListenerImpl.connection` is private with no getter: without an access widener nothing links a login to its play connection, so a Fabric version check must decide in the login phase.
- Fabric's `ServerPlayNetworking.canSend` is true at JOIN (the early-registration login query), but `ClientPlayNetworking.canSend` only after the server's `minecraft:register` is applied, which is after the client's JOIN.
- Fabric play and login receivers run on netty; `QUERY_START` runs on the server thread, and the first `queryTick` also sends the compression packet.
- Fabric removes a login query's id before it calls the receiver, and `queryTick` accepts the login once nothing is pending. A receiver that decides later must hand Fabric a `LoginSynchronizer.waitFor` future and complete it on every path, including DISCONNECT.
- Fabric fires DISCONNECT from `channelInactive` on netty, so it can run before `QUERY_START` records the login. Check `isAcceptingMessages()` again after recording.
- A test that runs a whole exchange inside one synchronous call cannot see a missing wait. Drive the event itself (`QUERY_START.invoker()` with a recording synchronizer) and assert that the wait was handed over.
- The 1.20.1 GameTest server's `PlayerList` allows at most 1 player. Mocks added with `placeNewPlayer` skip that limit, but a real login through `canPlayerLogin` does not. Wait for room, then log in and remove the player in one server-thread step.
- A GameTest sequence step catches only `GameTestAssertException`. Any other exception crashes the whole GameTest server, so wrap calls that can throw.
- A "server thread only" guard must take its thread from the entity (`entity.getServer()`), not from a lifecycle-tracked server: Forge's `ServerStartingEvent` fires after `loadLevel()`.
- A plain GameTest run passing does not prove timing independence. Run the coexistence runs too: a different batch order exposed the player-list limit.
