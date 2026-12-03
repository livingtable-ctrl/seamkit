RETRO task-14 (no-mixin jar check: verifyNoMixins)

- Everything on buildSrc's runtime classpath sits in a parent class loader of every plugin, so an ASM there would shadow Fabric Loom's. Keep such libraries `compileOnly` in buildSrc and run the code in a `classLoaderIsolation` worker that gets the library from a configuration.
- Gradle's `--rerun` applies only to the task named just before it. `:a:x :b:x --rerun` reruns `:b:x` alone; write `--rerun` after each task.
- An init script passed with `-I` also runs for the buildSrc build, which does not get the `-P` properties. Have it do nothing when its property is absent.
- A `filter` added to `processResources` is not a task input, so the task stays up to date and nothing changes. Add an input property too. That also makes the next run without it rebuild the file.
- Loom 1.9's `remapJar` writes into an existing output jar without removing old entries. A file planted in one build survived a rebuild in the release jar but not in the dev jar. A gate that plants faults through the real build must delete the built jars before every run.
- A buildSrc test that reads the main build's outputs must declare them as inputs. Otherwise it stays up to date, and a skip recorded before the jars existed stays a skip.
- A test that is skipped when its inputs are missing can never fail in CI if CI runs it before building them. Give it a switch that turns the skip into a failure, and run it after the build.
- Self-test code that plants into a real jar must tolerate a broken jar. The manifest plant re-read the jar's manifest and threw on an unreadable one, which replaced the scan's clear finding with an `IOException`.
