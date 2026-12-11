RETRO ci-apt-check (check apt's refresh before installing the game's packages, commit `a665d82`)

- GitHub Actions job logs are virtualised in the browser view: lines off screen are not in the page. Scroll and collect the whole log, or read the raw log, before diagnosing a failure.
- setup-gradle can keep a broken Gradle home for a job, because each failing run saves it again. A fast, identical failure on every push points at a re-saved bad cache: list the repository's caches through the GitHub API (public repo, no auth) and delete that entry, with the owner's yes.
- `apt-get update` exits 0 even when it reached only packages.microsoft.com. Judge the refresh by a clock limit and by what it fetched, not by its exit code, and give each cause a planted fault (`--plant <fault>`) that CI runs on the runner's real apt.
