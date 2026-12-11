# Seam Kit

Seam Kit gives mods backported to Minecraft 1.20.1 loader-neutral stand-ins for 1.21 APIs. It runs on Forge 47.1.3
or newer (including NeoForge 47.1.x, which boots the Forge jar) and on Fabric with Fabric API 0.92.6 or newer.

> **0.x is unstable.** Every 0.x minor release is breaking. Depend on a range such as `[0.1,0.2)`.

The kit uses no mixins and no interface injection, and it does nothing until another mod calls into it.

Design: [the Seam Kit design spec](docs/specs/2026-11-30-seam-kit-design.md) (revision 2, approved).

## Using Seam Kit

How to depend on the kit, with examples: [docs/usage.md](docs/usage.md). What changed in each release:
[CHANGELOG.md](CHANGELOG.md).

The Maven coordinates, version `0.1.0+1.20.1`:

- `io.github.livingtable-ctrl:seamkit-common` (the API, for compiling a multiloader `common` module)
- `io.github.livingtable-ctrl:seamkit-forge` (the Forge mod jar, also for NeoForge 47.1.x)
- `io.github.livingtable-ctrl:seamkit-fabric` (the Fabric mod jar)

There is no public Maven repository: build them with `./gradlew publishToMavenLocal`, or download the jars from the
GitHub Release.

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
`SEAMKIT_PINGPONG_OK nonce=ci serverMain=true clientMain=true` and the same line for `nonce=join` and `nonce=after`.
They run only in CI; locally, `./gradlew :forge:testmodJar :fabric:remapTestmodJar` builds the test-mod jars they use.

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

## Network compatibility tests

CI's `compat` jobs run a real 1.20.1 client (HeadlessMC, through `mc-runtime-test` without its harness mod) against a
real installed dedicated server (`silentCheck`'s template) on Forge 47.1.3 and on Fabric Loader 0.20.1 with Fabric
API 0.92.6, ten jobs in all. `.github/scripts/compat-server.sh` starts the server and a watchdog that ends clients
which never quit by themselves; `.github/scripts/check-compat-log.sh` then checks both logs. The jars come from
`./gradlew :forge:compatJars :fabric:compatJars` (into `<loader>/build/compat-jars/`), once as they are and once
with `-Ptestmod.variant=alt`, which builds the test mod with one more payload (`seamkit_testmod:extra`) and so another
channel version; GameTest runs refuse the alt variant.

| Case | Server | Client | Passes when |
|---|---|---|---|
| `same` | kit, test mod | kit, test mod | the client logs both pongs (`ci`, `after`) and quits; the server logs the kit's size error for the reply to `oversize`, one byte over the 1,048,576-byte limit, and the player stays |
| `mismatch` | kit, alt test mod | kit, test mod | the client shows "Seam Kit channel 'seamkit_testmod' version mismatch: server <alt>, client <default>. Install matching mod versions." |
| `noclient` | kit, test mod | loader only (Fabric API on Fabric) | Fabric: the server disconnects the player with the kit's "client missing" text, with no error or stack trace. Forge: see below |
| `vanilla` | kit, a mod that does not use it | vanilla | the player joins and is still there 20 s later; the server log has no kit line |
| `vanilla-kit` | kit, test mod | vanilla | the server disconnects the player with the kit's "client missing" text |

Whenever the kit's server-side join check refuses a player, the server logs `Seam Kit refused <name>: <text>` at INFO
on the `seamkit` logger just before disconnecting with exactly `<text>` (on Forge `<name>` is the player's name; on
Fabric, which refuses during login, it is the login's user name, `ServerLoginPacketListenerImpl#getUserName`: the
game profile and the address, or the address alone), and the `mismatch`, `vanilla-kit` and Fabric `noclient` checks
look for that line, because vanilla 1.20.1 can log a Forge disconnect as plain "Disconnected" without its reason.

On Forge a client missing a kit-using mod that registers content is refused by Forge's registry check first ("Failed
to synchronize registry data from server"), so the Forge `noclient` job checks that refusal; the kit's text shows
when the client passes Forge's checks (a vanilla client, as in `vanilla-kit`, or a mod with no synced registry
entries). The planted faults: on the `same` logs the `mismatch` check must fail on its clause that tells the
cases apart (the client's disconnect line with the mismatch text), and on the `vanilla-kit` logs the `vanilla` check
must fail on its join-and-stay clause (Forge: the player lost the connection before the watchdog's kill; Fabric: the
player never joined); the clauses that fail on any such logs do not count. The GameTest
`oversizedReplyIsLoggedAndPlayerStaysConnected` covers the oversized reply on both loaders. Not tested: NeoForge as
a server or client in these cases; a client with the kit but not the test mod; an oversized payload from a real
client (the client uses the same unit-tested limit check); `optional()` payloads to a real client without them (the
GameTests cover them with mock players); servers other than the installed Forge 47.1.3 and Fabric 0.20.1 with Fabric
API 0.92.6.

## Release checklist

- Automatic (CI job `connector-forge`): with Sinytra Connector, Forgified Fabric API and the Fabric build of Seam
  Kit installed on a Forge dedicated server, the server must stop at startup with "seamkit-fabric is running under
  Sinytra Connector next to Forge; install only the Forge build of Seam Kit (seamkit-forge)." The same server
  without the kit must start. Locally:

  ```
  ./gradlew :forge:installSilentcheckServer :forge:connectorCheckJars :fabric:remapJar
  bash .github/scripts/connector-check.sh .gradle/seamkit-silentcheck/forge-1.20.1-47.1.3 \
      forge/build/connector-check/mods
  ```

  It needs Java 17 (`JAVA_HOME`, else `java` on the PATH). The planted fault, which CI also runs: with the
  bystander test mod's Fabric jar, which refuses nothing, in place of the kit, the `kit` case must fail:

  ```
  ./gradlew :fabric:remapBystanderJar
  bash .github/scripts/check-connector-planted.sh .gradle/seamkit-silentcheck/forge-1.20.1-47.1.3 \
      forge/build/connector-check/mods
  ```

## Build skeleton

The Gradle layout (`common`, `forge`, `fabric`, `buildSrc`) started from
[MultiLoader-Template](https://github.com/jaredlll08/MultiLoader-Template), branch `1.20.1`, commit
`d6b81d85d63566cbe5e67fd2f246f1441cccf686` (CC0).

## Licence

MIT. See [LICENSE](LICENSE).
