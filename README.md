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
