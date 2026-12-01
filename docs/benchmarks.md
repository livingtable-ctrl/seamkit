# Benchmarks

Benchmarks are tagged `benchmark` and skipped by a plain `./gradlew :fabric:test`. Run them with `-PincludeBenchmarks`.

## Component decode cost (`Components.get`)

- Command: `./gradlew :fabric:test -PincludeBenchmarks --tests "*ComponentDecodeBenchmarkTest"`
- Environment: Java 17 (Gradle toolchain), 8-core AMD Ryzen 7 7800X3D, Windows 11.
- Each method does 100,000 warm-up calls, then 1,000,000 timed calls.
- `decodeCost`: `Components.get` on a paper stack holding a `Note(String, int)` record. Under JUnit there is no registry access, so this path uses plain `NbtOps`. Four runs (2026-12-01): 151, 166, 145, 146 ns per call; worst 166.
- `decodeCostWithRegistryOps`: `RegistryOps.create(NbtOps.INSTANCE, access)` plus the Note codec's parse of the stored sub-tag, with a real `RegistryAccess`. This is the extra work in game, where `get` finds a registry access. Three runs: 93, 96, 97 ns per call; worst 97.
- Worst case for the in-game path, taking the two figures as additive (an upper bound, since the parse is counted in both): 166 + 97 = about 263 ns per call.
- Decision: no decode cache. The rule was to add one only above 2,000 ns per call; even the upper bound is about 7 times below that. Each `get` decodes from NBT every time, so a read always reflects the current tag.
