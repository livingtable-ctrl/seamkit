# Handover: Seam Kit foundations, 2026-11-30 23:31 EST

## Where things are

- **Repo:** this repository (`seamkit/`, inside the owner's backporting workspace folder).
  - Remote: `https://github.com/livingtable-ctrl/seamkit` (public).
  - Branch: `foundations-0.1`.
  - **No commits yet.** The repo is empty. Task 1 makes the root commit, and only after the owner approves it.
- **Git identity** is repo-local: `livingtable-ctrl <274907398+livingtable-ctrl@users.noreply.github.com>`. Do not change it.
- **Rules:** `CLAUDE.md` (the owner's rules plus the filled-in details). Read it first.
- **Design:** `..\docs\specs\2026-11-30-seam-kit-design.md` (revision 2, approved). `CLAUDE.md` overrides it where they differ.
- **Plan:** `..\docs\superpowers\plans\2026-11-30-seam-kit-foundations.md`. It has 18 tasks:
  - Read its "Owner rules" section first.
  - Order: 1–12, then 14–18, then 13.
- **Execution method:** subagent-driven development, chosen by the owner. The `superpowers:subagent-driven-development` skill runs one implementer agent per task plus a task review, then a final whole-branch review.
- **Progress log:** `.superpowers\sdd\2026-11-30-seam-kit-foundations\progress.md` (git-ignored). It holds the pre-flight scan and rulings R1–R8, and is the source of truth for progress.
- **Owner approvals so far:**
  - Gradle downloads, including the Modrinth coexistence mods: YES.
  - Commits: ask every time, with the review result and the exact message and file list.
  - Push: NOT approved yet.

## In flight at handover

- **Task 1** (skeleton, test mod, GameTest runs, CI) was dispatched to an implementer agent in the previous chat. Its report goes to `.superpowers\sdd\2026-11-30-seam-kit-foundations\task-1-report.md`.
  - The agent was told mid-run not to commit, to stage only its own paths, to keep startup silent, and to add no access transformers or wideners.
  - It may still be running, or may have finished.

## What's proven

Nothing has been built or tested yet.

## Next steps

1. Run `date`, then `git status` and `git diff --cached --stat`.
   - If `task-1-report.md` exists, read it.
   - If it doesn't, and no files are staged, Task 1 may not have finished. Check for running agents, then re-dispatch Task 1 using the brief `task-1-brief.md`, plus `CLAUDE.md` and the plan's "Owner rules".
2. Verify Task 1 yourself:
   - `./gradlew build`
   - `./gradlew :forge:runGameTestServer`
   - `./gradlew :fabric:runGametest`
3. Dispatch the task reviewer (the skill's `task-reviewer-prompt.md`). The review package comes from `scripts/review-package`; for the root commit, use the staged diff `git diff --cached`.
4. Ask the owner to approve the Task 1 commit. Show the review result, the message, and the files.
5. After the commit, fix the "Commands" section of `CLAUDE.md` to match the real build. Then write `NOTES/retro/task-1.md`.
6. Continue with Task 2.

## Checks and their commands, once they exist

| Check | Command |
|---|---|
| Unit tests | `./gradlew test` |
| Game tests, Forge | `./gradlew :forge:runGameTestServer` |
| Game tests, Fabric | `./gradlew :fabric:runGametest` |
| Coexistence (Task 2) | `./gradlew :forge:runCoexistenceGameTestServer :fabric:runCoexistenceGametest` |
| No-mixin check (Task 14) | `./gradlew :forge:verifyNoMixins :fabric:verifyNoMixins` |
| Silent when unused (Task 15) | `./gradlew :forge:silentCheck :fabric:silentCheck` |
| API shape (Task 16) | `./gradlew :common:compileApishapeJava` plus `ApiShapeCompileTest` |
| CI | GitHub Actions on push; the owner must approve a push first |
