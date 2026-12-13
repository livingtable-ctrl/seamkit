# Seam Kit: how to work in this repo

Seam Kit is an MIT library mod for Minecraft 1.20.1. It targets Forge 47.x, and Fabric with Fabric API 0.92.x. It recreates expensive 1.21-era APIs as loader-neutral stand-ins, so 1.21 mods can be backported cheaply:

- `StreamCodec` / `ByteBufCodecs`
- `DataComponentType` item data, stored as NBT
- `CustomPacketPayload` networking, with Forge and Fabric backends
- later, data attachments with sync

The first real user is an unofficial 1.20.1 port of Bibliocraft Legacy.

**Design:** `docs/specs/2026-11-30-seam-kit-design.md` (revision 2, approved). Where these rules differ from it, these rules win; see "Rule-driven design changes" at the end.

**Current plan:** `../docs/superpowers/plans/2026-11-30-seam-kit-foundations.md`.

## Start of every chat

1. Read this file, `NOTES/`, and the newest hand-over note in `NOTES/handover/` before doing anything.
2. Run `date`. Check the repo state (`git status`, current branch, last commit), run the build and tests, and report the state in a few lines before changing anything.
3. Use `/unlazy` for any multi-step task: write the "done when" checks first, and prove them before saying done.
4. **First chat only:** confirm the real build layout (Architectury, the MultiLoader template, or something else; module names; the build and test commands) and fix the "Commands" section below to match. Until then, treat it as a guess.

## Commands

Status: confirmed 2026-12-01 against commit `48a1961` (Task 2). Every command below was run and passes.

**Layout:** MultiLoader-Template, branch `1.20.1`, template commit `d6b81d85` (recorded in `README.md`). Gradle wrapper 8.11. Three modules:

- `common` is vanilla 1.20.1, built with ModDevGradle `legacyforge` 2.0.77 in vanilla mode.
- `forge` is ModDevGradle `legacyforge` 2.0.77 on Forge `47.1.3` (the floor; the dependency range is `[47.1.3,)`). It was raised from 47.1.0 because NeoBackports and Forgified Fabric API, from the coexistence set, need 47.1.3 or newer.
- `fabric` is Fabric Loom 1.9.2 with Fabric Loader 0.20.1 and Fabric API `0.92.6+1.20.1`.
- The pinned versions live in `gradle.properties`, and the plugin versions are applied from `settings.gradle`.

Each module also has a `testmod` source set: the test mod `seamkit_testmod`.

**GameTest rules (Forge 47 quirk):**

- Use `@GameTest(template = "empty")`, a bare name.
- Keep every GameTest in the one class `SeamGameTests`.
- Why: Forge looks the structure up as `minecraft:<lowercase class name>.empty`.
- `:forge:checkSingleGameTestClass` fails the build if a second class uses `@GameTest`.
- Write each test as `@GameTest(` at the start of its own line. `checkGameTestStyle` (part of `check`, and run before every GameTest run) fails the build otherwise.
- Every GameTest run fails unless the number of tests that ran equals the number of `@GameTest(` lines in `SeamGameTests.java`, and all of them passed. The check is `gradle/gametest-verify.gradle`. It closes the "exit 0 with 0 tests" false pass.
- The Forge coexistence run sets `-Dseamkit.test.coexistence=true`. With it, the save-guard tests skip only the ForgeCaps and exact-key checks, which NeoBackports and FFAPI trip themselves. The "no seamkit in the tag" checks stay on every run.

| Purpose | Command |
|---|---|
| Build everything (includes `check`) | `./gradlew build` |
| Unit tests (JUnit 5 via `fabric-loader-junit`, which exercises the common code) | `./gradlew test`; the tests live in `:fabric:test` |
| Build-logic tests (the GameTest source checks and the no-mixin scanner, in `buildSrc`) | `./gradlew -p buildSrc test` |
| No-mixin jar check, all modules (also part of `check`) | `./gradlew :forge:verifyNoMixins :fabric:verifyNoMixins :common:verifyNoMixins` |
| Build-logic tests on the real jars (run after `./gradlew build`; fails if a jar was not scanned) | `./gradlew -p buildSrc test -Pseamkit.requireRealJars` |
| Forge game tests (expect "All N required tests passed") | `./gradlew :forge:runGameTestServer` |
| Fabric game tests (report: `fabric/build/gametest-report.xml`) | `./gradlew :fabric:runGametest` |
| Coexistence game tests, Forge (NeoBackports, Architectury, Connector, FFAPI) | `./gradlew :forge:runCoexistenceGameTestServer` |
| Coexistence game tests, Fabric (Architectury) | `./gradlew :fabric:runCoexistenceGametest` |
| Silent-when-unused check on real installed Forge and Fabric servers (the first run installs them into `.gradle/seamkit-silentcheck/`; report: `<loader>/build/silentcheck/report.txt`) | `./gradlew :forge:silentCheck :fabric:silentCheck` |
| Its planted fault (must FAIL on the planted item, channel and log line; never publish with it) | `./gradlew :forge:silentCheck -Pseamkit.plantEagerRegistration` (same for `:fabric`) |
| Its false-pass guard (must FAIL with `guard: with loaded.txt is seamkit=false`) | `./gradlew :forge:silentCheck -Pseamkit.silentcheck.omitKit` (same for `:fabric`) |
| Connector check (CI job `connector-forge`; the Fabric jar must stop a Forge server running Connector; needs Java 17 in `JAVA_HOME`), and its planted fault (must print `planted fault caught`) | `./gradlew :forge:installSilentcheckServer :forge:connectorCheckJars :fabric:remapJar`, then `bash .github/scripts/connector-check.sh .gradle/seamkit-silentcheck/forge-1.20.1-47.1.3 forge/build/connector-check/mods`; planted fault: `./gradlew :fabric:remapBystanderJar`, then `bash .github/scripts/check-connector-planted.sh` with the same two arguments |
| Network compatibility cases (CI only: jobs `compat-jars-<loader>` and the `compat` matrix, a real client joining a real installed server; see README) | local pieces: `./gradlew :forge:compatJars :fabric:compatJars`, then the same with `-Ptestmod.variant=alt` (adds the `-alt` test-mod jar) |
| Their log check, on saved logs | `bash .github/scripts/check-compat-log.sh <case> <server-log> <client-log> <client-outcome> <watchdog-file> <loader>` (needs gawk) |

**Toolchain:**

- Java 17, at `C:/Program Files/Eclipse Adoptium/jdk-17.0.18.8-hotspot`. The default `java` on this PC is 21; Gradle toolchains select 17.
- No Gradle install is needed; use the wrapper.

## Hard rules (never break these)

- **No mixins, no access transformers or wideners, no coremods, no patching vanilla classes.**
- **Zero effect on mods that don't use Seam Kit.**
  - Installing it alone must not add registry entries, network channels, saved data, tags, commands, or log lines and warnings.
  - Everything registers lazily, only when a mod calls the API. Details are under "Filled-in details".
- **Clean-room code.**
  - You may read decompiled vanilla 1.21 to learn names, signatures and behaviour, but write every line yourself. Never paste or closely paraphrase Mojang code into this repo.
  - Mojang-mapped names in the public API are fine; they are the same names 1.21 mods use.
  - Code from other mods is allowed only if their licence allows it. Record the licence and source in the file header.
  - Never copy from NeoForge or NeoBackports (both LGPL). Mirroring their public names is fine.
- **Shared code stays loader-neutral.** Loader-specific code lives only in the `forge` and `fabric` modules, behind one small interface per feature.
- **Git:**
  - Work on a branch.
  - Ask the owner before every commit, push, merge, tag, release or publish (Modrinth, CurseForge, Maven).
  - Never force-push. Never rewrite `main`.
- **Files not yet committed:**
  - Ask before deleting or overwriting anything not committed.
  - Back up a file before its first edit if it isn't committed.

## Network compatibility (required for every payload and channel)

- Every Seam Kit channel carries a protocol version. A mismatch must give a clear, readable disconnect message, never a crash or silent data corruption.
- Each of these behaviours is defined, and each has a test:
  - Server and client both have Seam Kit, same version: it works.
  - Different Seam Kit protocol versions: a clear disconnect message naming both versions.
  - The server has it and the client doesn't, or the reverse:
    - If the using mod needs it on both sides, the player gets a clear disconnect.
    - The server never sends a Seam Kit packet to a client that can't read it; it checks "can send" first.
  - A vanilla client on a server that has Seam Kit and no mod using it joins normally, per the zero-effect rule.
- Payload size limits match vanilla 1.20.1: 1,048,576 bytes server to client, 32,767 bytes client to server. Oversized payloads fail with a clear error, not a kick loop.

## Item data components (NBT storage rules)

- **One key.** All component data lives under one namespaced NBT key on the item, `seamkit:components`: a compound keyed by component id. It is never at the top level, so it can't collide with a mod's own NBT.
- **Unknown ids are kept.** Component ids whose mod was removed are kept as-is on save, never dropped.
- **Removal is safe.** Removing Seam Kit must not destroy item data. The NBT stays on the item and comes back when the kit is re-installed.
- **Mappings are documented.** Document how each component maps to its real 1.21 component, so a later 1.21 port can carry the data across. This lives in `NOTES/component-mapping.md`.

## Checks before "done"

Each check comes with a planted fault that must fail.

- **Round-trip tests** for every codec: encode then decode equals the input, for normal, empty, maximum-size and bad input.
  - Planted fault: a codec that drops or reorders one field must fail.
- **API shape:**
  - Real 1.21-style calling code compiles against Seam Kit with only import changes. Start with the Bibliocraft Legacy port's usages.
  - The allowed differences are listed in `NOTES/api-differences.md`, each with its reason, for example a type that doesn't exist on 1.20.1.
  - Planted fault: a renamed method must break the compile test.
- **Both loaders:** game tests on Forge and Fabric, covering payloads client ↔ server and an item with components saved and reloaded. One loader passing is not "done".
- **Network compatibility tests** from the section above, including the version-mismatch and missing-side cases.
- **No-mixin check:** the built jars contain no mixin config, no `@Mixin`, and no access transformer or widener.
  - Planted fault: a dummy mixin config in a test copy must be caught.
- **Silent-when-unused check:**
  - Launch each loader with only Seam Kit installed, and compare against a run without it.
  - Registries and network channels must match exactly. The log must match after removing the mod-list lines and timestamps.
  - Planted fault: an eager registration must be caught.
- **NBT safety:**
  - Components survive a save and reload.
  - An item saved without Seam Kit still loads.
  - Unknown component ids survive a save.
  - Removing and re-adding Seam Kit keeps the data.
- **CI:**
  - All of the above run on every push in GitHub Actions, for both loaders.
  - Locally, run long suites in the background and report counts and failures, not walls of logs.

## Versions

- Semantic versioning. Breaking API changes happen only in a new major version, or a new minor version while still 0.x; never in a patch.
- Ask the owner before changing any public API (names, signatures, behaviour) once it's in a release. Record every change in `CHANGELOG.md`.

## Talking to the owner

- Keep updates short and in plain language: what's done, what's proven, and what's NOT done or NOT checked.
- When the owner needs to decide something:
  - Give options with the most correct, most faithful-to-1.21 option first, marked "(Recommended)".
  - Don't recommend the easiest option just because it's easy.
- Before each step, say which programs need to be open (IDE, a Minecraft test instance). Today, none are needed: everything runs headless through Gradle.
- Take every time from `date`; don't guess.

## Long work

- Hand over to a fresh chat at about 55% context. Leave a note in `NOTES/handover/` covering the branch, the last commit, what's proven, what's left, and the exact command for each check.
- When a task finishes, write "RETRO <name>" in `NOTES/retro/`: new lessons only, one line each.

---

## Filled-in details

The owner left these to the assistant. Each is a ruling, recorded on 2026-11-30.

### Commits under "ask before every commit"

- Implementer agents never run `git commit`.
- They stage only their own paths (`git add <paths>`, never `git add -A`). They report the exact commit message and the file list.
- The controller shows the owner the task's review result together with that commit, and commits only after the owner says yes. One approval covers one commit.
- **Where the owner answers** (owner decision, 2026-12-01): the worker chat asks the owner directly, in its own chat, for every commit and push. The coordinator session does not ask again; it gets a one-line notice afterwards with the SHA. A relayed approval from another session is never an approval.

### Task workflow (owner decisions, 2026-12-01)

- Every task's gate file is generated from its brief's test names, then task-specific gates are added by hand.
- Every gate check is tested against a planted failure when it is written, before it is trusted.
- The test gate reruns the unit tests itself; it never reads results left over from an earlier run.
- Gate commands run under bash, never `cmd.exe`.
- The "no username or local paths" scan is automatic. It looks the username up at run time, so it is never written to a file. It tests itself on a planted path, and it runs before every commit (staged files) and every push (all history).
- Implementers run the unit tests and the build only. The controller runs the Forge and Fabric GameTests during its own verification.
- Review findings are rated on five levels. This is R23 from the project rule book, adopted by the owner on 2026-12-12, adapted for Seam Kit, with Coordinator 4's clarifications of 2026-12-12 05:24, which the owner can overrule.
  - **Critical:** item or world data loss or corruption, a crash or kick loop, a break of a Hard rule (mixins, zero-effect, copied code, a local path or username in a commit), or a crafted packet or item that breaks a server. Fix it, then a fresh full review.
  - **High:** wrong behaviour, a missed requirement, a gap against any rule in this file (except an edge case that fits the Info row), a check that cannot fail, or a fix that makes a check weaker than the committed version. Fix it, then a fresh full review.
  - **Medium:** works but is fragile against a realistic mistake or, in shipped library code, open to crafted input that does not break a server; for example an unhandled edge case, a missing test for a stated case, or a misleading error. The reviewer names the realistic way a mistake happens; for crafted input, a player sending it is the realistic way. Fix it, then a fresh full review.
  - **Low:** wording, comments, Javadoc, naming, formatting, line length, or a gate text that slightly over- or under-states its check. When a round finds only Low items: one polish round, then a short scoped check, then done. A new Low found by that check is fixed without another loop. A Low found alongside a higher finding is fixed in that fix round.
  - **Info:** only for internal tools and checkers: an edge case that needs deliberately crafted input and has no realistic way to happen. It is logged on that tool's "accepted by design" list, with no fix round (a one-line fix may still be made). The list is re-read whenever the checker changes, and the gate text says the checker guards against mistakes, not deliberate evasion. The kit's shipped library code is never rated Info for crafted input, because players send crafted packets.
- Every review dispatch states that the rules in this file are requirements, so a gap against one is at least High, except an edge case that fits the Info row.
- A note that is not a defect is not a finding; it is listed separately and needs no fix.
- Every finding except Info is fixed in the current loop; nothing is deferred to a later review.
- Stop rule: when the same component gets a Medium or worse finding in three review rounds in a row, the controller stops the loop and brings the owner, through the coordinator, the pattern and the options, including a simpler design.
- Every rating carries the reviewer's reason. The controller confirms or changes it (the coordinator, when it relays the finding), and says why. When unsure between two levels, the higher one applies, except where the Info row clearly fits.

### Lazy registration (the zero-effect rule)

- **Startup:**
  - The kit's mod entrypoints only record "kit present". They register nothing and log nothing.
  - Any server or client lifecycle listener the kit needs is attached only after the first API call.
  - Exception: lifecycle hooks that read state, such as tracking the running server for `RegistryAccess`, may attach at startup, as long as they log nothing and register nothing visible.
- **Network:**
  - Channels exist only for namespaces that some mod registered payloads in.
  - The kit's own internal channels, such as attachment sync, are created only when a mod registers a synced attachment type.
- **The `seamkit:copy_components` loot function type** is registered only when a mod opts in by calling `SeamLoot.enableCopyComponents()` during its own construction or init.
  - On Forge, that call must happen before registry events.
  - On Fabric, it must happen during `onInitialize`.
  - With no caller, the loot function registry is identical to a run without the kit.
- **Logging:** nothing at INFO or above unless a mod uses the API. Debug logging stays behind a system property, `seamkit.debug`.
- **Forge `mods.toml`:** `displayTest = "IGNORE_ALL_VERSION"`, so the server list and vanilla clients aren't affected by the kit's presence alone.

### Network compatibility details

- **Protocol version:** the version string for each namespace channel is `<mod's version>-<8-hex hash of the payload set>`. The kit's own wire version (`seamkit-net:1`) is mixed into the hash.
- **Disconnect messages** name the namespace, the local version, and the remote version when known. For example: `Seam Kit channel 'bibliocraft' version mismatch: server 1-a1b2c3d4, client 1-9f8e7d6c. Install matching mod versions.`
  - On Forge, the kit adds a login-time check that produces this text before Forge's generic channel-mismatch screen. Where Forge's own screen already shows the channel and both versions, that is acceptable, and the test asserts the text that is actually shown.
- **Missing side:**
  - Required payloads cause a disconnect at join, with the message above.
  - Optional payloads are skipped after a "can send" check.
- **Vanilla client test:** a vanilla 1.20.1 client joins a server running Seam Kit plus a mod that does NOT use it. In CI this runs with HeadlessMC, launching vanilla.

### NBT layout

- **Item tag layout:** `{"seamkit:components": {"<component id>": <value>, ...}, ...other mods' tags...}`.
- **Defaults** are never written.
- **Empty compound:** when the compound becomes empty it is removed, and if the whole tag becomes empty it is removed too. This keeps stacking intact.
- **Unknown ids:**
  - Reads leave unknown ids alone, and writes merge into the compound.
  - The kit never rewrites the compound wholesale, so ids from removed mods survive.
- **Vanilla components** (`DataComponents`) keep writing vanilla's own NBT locations. They are views onto vanilla data, not component data.
- **`CUSTOM_DATA`** (owner decision, 2026-12-01) never wipes another mod's NBT:
  - A plain `set` only adds or overwrites keys.
  - A read-modify-write (`Components.update`, `CustomData.update`) also deletes the keys the mod removed.
  - Removing `CUSTOM_DATA` as a whole throws.
  - Vanilla's own item keys and `seamkit:components` are hidden from it and never written or deleted through it.
- **Upgrade path to 1.21:** the 1.20.5 upgrade moves `seamkit:components` verbatim into `minecraft:custom_data`. A 1.21-side hook then moves each known id into its real component. `NOTES/component-mapping.md` lists every id with its 1.21 target and codec notes.

### API-shape compile test

- A `apishape` source set holds Java files copied in shape from Bibliocraft Legacy 1.21.1 call sites (MIT; the source and licence are recorded in a header). Only the imports are changed to Seam Kit.
- It is compiled by `./gradlew :common:compileApishapeJava`.
- **Planted fault:** a test copy with one renamed method must fail compilation. A JUnit test drives `javax.tools` compilation of that copy and expects an error.

### No-mixin check

- A Gradle task `verifyNoMixins` scans the built forge and fabric jars and fails on any of:
  - a `*.mixins.json`;
  - a `MixinConfigs` or `mixins` entry in the manifest or `fabric.mod.json`;
  - any class with `@Mixin` (via ASM scan);
  - an `accesstransformer.cfg` or `*.accesswidener`.
- **Planted fault:** a JUnit test runs the scanner on a copy of the jar with a dummy `seamkit.mixins.json` added, and expects failure.

### Silent-when-unused check

- A dedicated server boots twice per loader: once without Seam Kit, and once with only Seam Kit. Each run dumps:
  - every registry's key set;
  - the network channel list;
  - the log, with timestamps, thread names and mod-list lines removed.
- A comparison script must find these identical.
- **Planted fault:** a build flag `-Pseamkit.plantEagerRegistration` makes the kit register a dummy item at startup, and the comparison must fail.

## Rule-driven design changes (these override the approved design)

- **Component storage:** under the `seamkit:components` compound, not at the top level. This replaces the design's §6.2 storage rule.
- **Lazy registration:** the design had the kit register `seamkit:copy_components` unconditionally. It is now opt-in.
- **Commits:** the design and plan said "commit after every task". It is now "stage, report, the owner approves, then commit".
- **Vanilla components class name** (owner decision, 2026-12-01): `DataComponents`, 1.21's own name, so ported code changes only its imports. The design called it `VanillaComponents`.
- **`CUSTOM_DATA` writes** (owner decision, 2026-12-01): a plain `set` never deletes, as described under "NBT layout". The design said only that `set` merges.
- **New checks** (beyond the design):
  - the API-shape compile test;
  - the no-mixin jar check;
  - the silent-when-unused comparison;
  - the vanilla-client join test;
  - the NBT safety tests;
  - a planted fault for every check.
