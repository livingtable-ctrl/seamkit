RETRO task-5 (DataComponentType and Components storage)

- `fabric-loader-junit` reports the CLIENT environment, but `Minecraft.getInstance()` is null under JUnit. Client-only code reached from common must null-check it.
- `javax.annotation.Nullable` (jsr305) is on the common and forge compile classpaths, but Loom does not put it on fabric's. Fabric needs `compileOnly 'com.google.code.findbugs:jsr305:3.0.2'`.
- A test written to rule out an alternative design must use input where that alternative behaves differently. The first `copyAppliesDefaultElision` passed against the raw-copy fault it was named for.
- 1.21's `DataComponentType.Builder` also has `cacheEncoding()`. Real builder chains call it, so the stand-in needs it to compile.
- Gates that share a test-results folder depend on their order. The "no benchmark in the default run" check must run before the benchmark gate writes into the same folder.
- On 1.20.1, a damageable stack keeps `Damage` after the kit removes `seamkit:components`, so the tag never empties. It still stacks with a fresh stack, and a test now proves it.
- Owner rule (2026-12-01): every review finding is fixed, Minor ones included. Nothing is deferred.
