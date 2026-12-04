RETRO task-15 (silent-when-unused comparison: silentCheck)

- Forge 47 builds and selects a `mod:<modid>` pack for every mod file, whatever the jar holds, so an installed mod always shows in `/datapack list`. The check allows exactly `mod:seamkit` on Forge, and only while the kit jar has no `data/` or `assets/`.
- Forge prints jar URLs as `union:/<path>%23<n>!`, where `<n>` counts the jars opened before. One extra mod jar shifts the number in unrelated lines.
- Forge writes paths in its log as URLs, so a space appears as `%20`. Path normalisation must match the URL-encoded form too.
- Fabric prints the biome-modification time in ms or in microseconds, depending on speed. On Windows the micro sign comes out as a replaced byte.
- `BuiltInRegistries.REGISTRY` misses Forge registries built without a vanilla wrapper. The complete set is `RegistryManager.ACTIVE`'s package-private map.
- Comparing only registry keys and root command names misses tag entries and subcommands. Dump tag members and every command path.
- Forge's log date uses the server JVM's locale. Fix the locale with `-Duser.language=en -Duser.country=US` on every server the check launches.
- `server-port=0` works on 1.20.1 dedicated servers. Add `server-ip=127.0.0.1` so no Windows firewall prompt appears.
- 1.20.1 has no system property that accepts the EULA. Only `eula.txt` does, apart from the IDE and Forge GameTest exceptions.
- Run the setup without the kit twice before trusting the comparison. The flaky lines only show up there.
- A comparison with real servers needs a guard showing the kit actually loaded in the run that has it. Prove that guard with a switch that leaves the kit out.
- On Windows a killed process can keep its redirected console file locked for a moment. Tests that delete it must retry.
- headlesshq/mc-runtime-test 5.0.0 apt-installs its xvfb drivers without `apt-get update`. A stale runner list then fetched a removed package (404, exit 100) before the game started. The runtime jobs now run `sudo apt-get update` first.
