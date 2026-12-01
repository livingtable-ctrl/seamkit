RETRO task-2 (platform service, Ids, Connector refusal, save guard, coexistence runs)

- A Forge GameTest server whose mods fail to load can still exit 0 with 0 tests. Assert the count, not the exit code.
- NeoBackports 1.4.3 and Forgified Fabric API need Forge 47.1.3 or newer. Check every coexistence mod's loader floor before pinning the kit's floor.
- Forgified Fabric API on 1.20.1 is versioned `0.92.6+1.11.15+1.20.1`, not plain `0.92.6+1.20.1`.
- Third-party Forge mods (NeoBackports, FFAPI) add `ForgeCaps` to vanilla saves. An absolute "no ForgeCaps" check can't hold under coexistence, so G5 needs a with/without comparison (Task 15).
- Scope a relaxation to the run that needs it. The Fabric coexistence run had no reason to drop the strict checks.
- `findFirst()` on a ServiceLoader hides duplicate providers. Select through a helper that takes a list, so "exactly one" is unit-testable.
- Javadoc lint warnings count as test noise. Document new public API in the same task.
- `git commit --only <paths>` commits just those paths and leaves another agent's staged work alone.
- A peer session relaying an owner approval is a prompt to ask in chat, not the approval itself.
