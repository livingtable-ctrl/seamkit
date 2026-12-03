RETRO task-12 (two-sided runtime test: CI runtime jobs on Forge, Fabric and NeoForge with mc-runtime-test)

- mc-runtime-test fetches its harness jar from release `<mc>-<mc-runtime-test-version>` with a `*` glob. Pin the version (5.0.0): `latest` resolves to a stale 1.20.1 release, and `1.20.1-5.0.1` holds two jars per loader that both match, which would load the harness twice.
- For 1.20.1 the harness exists only as a Forge and a Fabric jar, so the NeoForge job uses `mc-runtime-test: lexforge`. The action's `java` input is required but unused: the game runs on the `JAVA_HOME` that setup-java set before it.
- The harness runs every registered GameTest on the integrated server unless `-DMcRuntimeGameTest=false`. GameTests written for the dedicated GameTest server (mock players, a one-player list) do not belong there.
- ModDevGradle 2.0.77's `obfuscation.reobfuscate(...)` also swaps the published reobf artifact, so a second production jar (the test mod) needs a plain `RemapJar` task with `configureNamedToSrgOperation`.
- A `Jar` task named `<sourceSet>Jar` makes ModDevGradle wire that source set's `JarJar` into it, and `jars.from(withType(AbstractArchiveTask))` scans every archive task, so `build` would build the new jar unless it is filtered out.
- Intermediary keeps the names of classes vanilla never obfuscated (`net/minecraft/server/MinecraftServer`); check a remapped Fabric jar by its member names (`method_<n>`), not its class names.
- `MinecraftServer.isSingleplayer()` is true only on the integrated server (only `IntegratedServer` sets the singleplayer profile), which makes it a clean guard for test-mod code that must never touch GameTest mocks.
- The public GitHub API reports CI runs and step results without `gh` or a token: `/repos/<owner>/<repo>/actions/runs` and `/actions/runs/<id>/jobs`.
- Text passed through the shell tool loses one level of backslashes (`\\d` arrives as `\d`, then `d` in a JS string): write scripts with regex escapes to a file with the file tool instead.
- A CI probe commit can be built without switching branches: a temporary `GIT_INDEX_FILE`, `read-tree` of the base, `hash-object -w` and `update-index --cacheinfo` (keep the mode from `ls-tree`), `write-tree`, `commit-tree`.
- The history path scan walks `git rev-list --all`, so a commit on no ref is not scanned: point a ref at it (no checkout needed) before the scan and the push.
- Unauthenticated GitHub API calls are limited to 60 an hour: poll a CI run every 2 to 3 minutes at most.
