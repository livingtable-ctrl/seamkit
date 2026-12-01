RETRO task-1 (skeleton, test mod, GameTest runs, CI)

- Forge 47 rewrites `@GameTest(template)` as `<ns>:<lowercase class>.<template>`, where `<ns>` defaults to `minecraft`. Loader-neutral tests use a bare template name, one class, and a structure copy per class.
- Forge silently drops GameTests whose namespace is not in `forge.enabledGameTestNamespaces`. It then prints "All 0 required tests passed", so always check that the count is not 0.
- `RegisterGameTestsEvent` is a MOD-bus event.
- Fabric instantiates the gametest entrypoint class, so it needs a public constructor.
- Git on Windows stages `gradlew` as 100644. Run `git update-index --chmod=+x gradlew`, or Linux CI fails.
- The MultiLoader template's loader plugin already compiles common in. An extra `implementation project(":common")` leaks into the published metadata.
- Forge's `mods.toml` defaults `displayTest` to MATCH_VERSION, so `IGNORE_ALL_VERSION` must be set explicitly (zero-effect rule).
- A planted fault has to match the realistic way code is written. A plain-text `@GameTest` scan misses the fully-qualified form.
- Stage-only tasks have no commits to diff. Review them by snapshotting the index with `git write-tree` and diffing tree to tree.
- A Gradle daemon can be stopped from outside mid-run ("stop command received"). Treat that run as unverified and rerun it; it is not a code failure.
