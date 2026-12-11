RETRO task-13 (0.1.0 release preparation)

- A manual release-checklist item rots unseen. The Connector refusal checked mod id `connector`, but Connector
  1.0.0-beta.49's Forge mod id is `connectormod`, so the refusal never fired. Only a real Forge server with Connector,
  FFAPI and the Fabric jar showed it. Every "manual" check now needs a CI job with its own planted fault.
- Read a third-party mod's id from its own jar (`META-INF/mods.toml`, including jar-in-jar entries), never from the
  plan or memory.
- Vanilla 1.20.1 `Main` catches a startup exception, logs `Failed to start the minecraft server` and exits 0. A server
  check must judge the log, not the exit code.
- A check that only looks for the failure text can pass for the wrong reason if the mod never loaded. Add a clause
  that proves the loader loaded the jar (Forge debug.log `Found valid mod file ... with {id}`, Connector `Jar <name>
  transformed in`).
- `printf | grep -q` under `pipefail` can fail on SIGPIPE when grep exits early; use a here-string.
- The MultiLoader template's `archivesName` adds the Minecraft version to the artifactId, although the version
  already ends in `+1.20.1`. Check published coordinates against the plan before the first publish.
- The template's common module ships its `reobfJar` (SRG names, `minecraft_mappings=srg`). Consumers use
  `modCompileOnly`, not `compileOnly`.
- A gate's EXPECT regex over multi-line output must allow lines in between (`[\s\S]*`): the script printed progress
  lines between the two lines the gate wanted.
- `git worktree remove` fails on Windows long paths. `git -c core.longpaths=true worktree remove` works. A half-done
  removal leaves the folder behind after git has already dropped the worktree.
- GameTest mock players that join through `placeNewPlayer` land at the world spawn plus the random spawn radius,
  which can be inside another test's area and block its block placement. Park every test-made player at one fixed
  point outside the grid before it joins.
- Forge 47's GameTest server runs in the normal dedicated-server world (noise terrain, mob spawning on, tests in
  cleared rooms underground); Fabric's is flat with mob spawning off. Check both worlds before reasoning about
  positions or mobs.
