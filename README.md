# Seam Kit

Seam Kit gives mods backported to Minecraft 1.20.1 loader-neutral stand-ins for 1.21 APIs. It runs on Forge 47.x
(including NeoForge 47.1.x, which boots the Forge jar) and on Fabric with Fabric API 0.92.6 or newer.

> **0.x is unstable.** Every 0.x minor release is breaking. Depend on a range such as `[0.1,0.2)`.

The kit uses no mixins and no interface injection, and it does nothing until another mod calls into it.

Design: [the Seam Kit design spec](docs/specs/2026-11-30-seam-kit-design.md) (revision 2, approved).

## Building

Needs JDK 17.

```
./gradlew build
./gradlew :forge:runGameTestServer
./gradlew :fabric:runGametest
./gradlew :forge:runCoexistenceGameTestServer :fabric:runCoexistenceGametest
```

The two GameTest runs start a dedicated server with the `seamkit_testmod` test mod and fail the build if a
required test fails.

CI's runtime jobs (`runtime-forge`, `runtime-fabric`, `runtime-neoforge`) launch a real client on Forge, Fabric and
NeoForge 1.20.1 with [`headlesshq/mc-runtime-test`](https://github.com/headlesshq/mc-runtime-test), with the kit
and the test mod, and join a singleplayer world. They fail unless the game log shows
`SEAMKIT_PINGPONG_OK nonce=ci serverMain=true clientMain=true` and the same line for `nonce=join`. They run only in
CI; locally, `./gradlew :forge:testmodJar :fabric:remapTestmodJar` builds the test-mod jars they use.

```
./gradlew :forge:silentCheck :fabric:silentCheck
```

`silentCheck` checks that a dedicated server with only the kit installed has the same registries (keys, tags and tag
members), network channels, command paths, selected packs, saved-data and config file names, and normalised log as
one without it; the client is not covered. Per loader it boots an installed 1.20.1 dedicated server twice: once with
only a small helper mod (plus Fabric API on Fabric), once with the kit's release jar as well. The helper writes out
the registries, channels, command paths and packs; the task compares those, the file names under the world's `data/`
folders and under `config/`, `defaultconfigs/` and `world/serverconfig/`, and the server log, and fails on any
difference. Before the log is compared, timestamps and thread names are stripped, the run-directory, JDK and home
paths are replaced by placeholders, Forge's union jar index is replaced, Fabric's mod list is dropped, timing
numbers are replaced, and spawn-area progress lines and `Can't keep up!` lines are dropped. The one allowed
difference is Forge's own `mod:seamkit` pack, which Forge creates for every mod file. It is allowed only while the
kit's jar has no `data/` or `assets/` folder (so that pack is empty); on either loader, a kit jar with either folder
fails the check. The report is `<loader>/build/silentcheck/report.txt`. It is not part of `build`, which only
compiles the helper mod. The first run downloads and installs each server with its official installer (installed
size on disk: Forge about 166 MB, Fabric about 49 MB) into `.gradle/seamkit-silentcheck/`, which later runs reuse
and `clean` leaves alone. `-Pseamkit.plantEagerRegistration` compiles a planted eager registration into the kit, and
`silentCheck` must then fail (CI checks this with `.github/scripts/check-silent-planted.sh`); never publish a build
made with it, the publish tasks refuse.

## Release checklist

- Manual: with Sinytra Connector and the Fabric build of Seam Kit installed next to Forge, the game must stop at
  startup with "seamkit-fabric is running under Sinytra Connector next to Forge; install only the Forge build of
  Seam Kit (seamkit-forge)." There is no automated test for this.
- Manual, until Task 18 automates it, on both loaders (run it on Forge, then on Fabric): build the test mod
  twice, the second time with one extra payload registered in `SeamTestMod`. A client with one build joining a
  server of the same loader with the other must be disconnected with "Seam Kit channel 'seamkit_testmod'
  version mismatch: server <version>, client <version>. Install matching mod versions.", naming both channel
  versions.

## Build skeleton

The Gradle layout (`common`, `forge`, `fabric`, `buildSrc`) started from
[MultiLoader-Template](https://github.com/jaredlll08/MultiLoader-Template), branch `1.20.1`, commit
`d6b81d85d63566cbe5e67fd2f246f1441cccf686` (CC0).

## Licence

MIT. See [LICENSE](LICENSE).
