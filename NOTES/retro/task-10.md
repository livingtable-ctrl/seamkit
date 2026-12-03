RETRO task-10 (Forge network backend: per-namespace channels, join-time version check, main-thread dispatch)

- On 1.20.1 (no configuration phase) a clientbound play payload can reach the client on netty before `handleLogin` has run on the main thread: no registries yet and `Minecraft.player` is null. Copy the bytes and decode and handle them on the client main thread once the login has run.
- A context captured on the receiving thread is wrong for a handler queued to the main thread. The player can be replaced in between (a server respawn, every client respawn packet), so resolve the player when the handler runs.
- A handler queued to the main thread can run after the connection closed. Check the connection again when it runs.
- Forge's channel-mismatch screen shows mod versions, not channel versions (`ModMismatchData.enhanceWithModVersion`), so a readable per-channel message needs the kit's own check at join.
- GameTests in one batch run at the same time. Clean up each test's own mocks by name, never by list position or a shared list.
- `@AfterBatch("<batch>")` is global per batch name: a second GameTest holder that registers a function for the same batch fails at registration.
- Gate checks that expect a literal shape (an inline `"fabric"` guard, a `Dist.CLIENT` check) reject helper methods that do the same. Give implementers the gate's exact shape in the brief.
- Run one Gradle job at a time: queue planted-fault exports after the ledger in the same background command.
- Stopping a backgrounded gate run does not stop its child processes; kill the whole tree under `run-gates.sh`.
- `./gradlew --stop` stops every Gradle daemon on the PC, including other workers'. When workers share the PC, use `--no-daemon` and stop only your own processes by PID.
