RETRO task-18 (network compatibility cases on real Forge and Fabric servers)

- The mc-runtime-test harness mod always builds a singleplayer world; with it on the client, `--server` silently becomes a singleplayer test. A client that must join a dedicated server runs with `mc-runtime-test: none` and quits by itself or is ended by a watchdog.
- On Forge, a modded client missing a mod that registers blocks or items is refused by Forge's registry sync during login, before any `PlayerLoggedInEvent` listener runs. A join check there only ever sees clients that passed Forge's own checks.
- A production Fabric client has intermediary class names (`DisconnectedScreen` is `class_419`). Never log a runtime class name as a contract; log a fixed label.
- On Forge every payload of a namespace shares one channel. A test that picks packets by channel must also read the index byte.
- A planted fault that passes when "the other check fails on any clause" can pass by construction. Require the discriminating clause by name (a tag), and prove it with a mutant of the check.
- 1.20.1's `BlockableEventLoop` catches only `Exception` from a task and logs it on a Minecraft logger. A test that guards against "log, then rethrow" must listen on the root logger.
- The 736 s runtime-forge step was the action's own `apt-get install` on a slow Azure mirror, not the game. Install the action's packages first with short timeouts and retries, and give every game step its own time limit.
- Gradle 8.11 retries HTTP 429, but by default only 3 times from 1 s. Raise `org.gradle.internal.network.retry.*` as system properties in `gradle.properties` and in `buildSrc/gradle.properties` (a `-p buildSrc` run reads only that file).
- setup-gradle saves a 0.4-1.1 GB Gradle home per job per push, so the 10 GB repository cache evicts the shared dependency entry; a job can then start cold even on a cache hit.
- The runner's plain `awk` may be mawk. A script whose verdict depends on awk names `gawk` and checks for it up front.
- A 1.20.1 server with `level-type=flat` and no `generator-settings` logs `[main/ERROR]: No key layers in MapLike[{}]` at startup and then falls back to the default flat world. A check that refuses ERROR lines needs explicit `generator-settings` layers.
- In 1.20.1 a play-phase kick logs its reason by a race: `Connection.disconnect` closes the channel before it sets the reason, so the server tick can log plain "Disconnected" (with `handleDisconnection() called twice`). The client still gets the real text. A check that needs the reason on the server needs the kit to log it itself (R273).
