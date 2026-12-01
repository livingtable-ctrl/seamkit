RETRO cleanup-1 (deferred minors from Tasks 1–4)

- A `.gitignore` line `build/` also ignores source folders named `build`, such as the package `seamkit/build`. A file the build needs can then sit missing from the index, while every check in the working tree still passes. Keep the `!**/src/**/build/` negation, and gate commits on a build of a fresh `git checkout-index` export.
- Task actions written as Groovy closures in a `.gradle` script break the configuration cache ("Cannot reference a Gradle script object"). That includes a `doFirst` that calls `file(...)`. Put the action in a buildSrc class that holds only Files and Strings.
- Stripping comments with a regex before strings are recognised is wrong: a `"/*"` string hides real code. Scan Java source in one left-to-right pass, and pin each lexical case with a permanent test from the start. Patching one case per review round cost three rounds.
- A text check written before the code exists must be re-run as a positive control once the code lands. The first "zero bytes" docs check missed the "zero-byte" wording.
- Facts in retro notes can be wrong. The Task 4 note said `writeComponent` caps at 32767; a 300000-character test showed both limits are 262144.
- A planted-fault script cut off by a restart leaves its planted file behind. After a restart, check `git status` before running anything.
- Under Forge's patched Minecraft, javac reports vanilla `BuiltInRegistries` fields as deprecated. Common code keeps them, with a narrow `@SuppressWarnings("deprecation")`, because `ForgeRegistries` would break loader neutrality.
