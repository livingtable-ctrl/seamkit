RETRO task-19 (STYLE and STYLE_CODEC keep click and hover events)

- The gate runner stops a gate after 1200 s, but the gate's script keeps running detached. A fault script of 108 faults (about 90 minutes) needs its own `--timeout`, and after any timeout the old script must be stopped by PID first, or two runs share one output folder.
- The gate runner's `--only` skips a gate whose definition is unchanged and already met, even after the code changed. After every code change, rerun with `--reverify`, or the build and GameTests silently do not run again.
- Claims about 1.21 behaviour from memory were wrong or incomplete three times (argument types, colour range, entity id). Decompile 1.21.1 (ModDevGradle vanilla mode, NeoForm `1.21.1-20240808.144430`, about 2 minutes) and read the code, and javap the DFU jar for `JsonOps`, before ruling on any 1.21 parity question.
- In 1.21, JSON text narrows numbers to the smallest type (5 reads as a Byte) and NBT turns `true` into the byte 1. "Keeps its type" has to be stated per path, not once.
- On Forge, `TranslatableContents` formats a translation through MessageFormat when the key has no `%s`, so a number argument and its text form do not display the same. Fabric and vanilla do.
- Forge 47 builds `ItemStack` capabilities lazily, so a stack built from client data runs `isDamageable(ItemStack)` and `verifyTagAfterLoad`, not `initCapabilities` or `AttachCapabilitiesEvent`. A test signal must use the path that really runs; prove it with a positive control first.
- An unregistered `EntityType` or `Item` prints as the defaulted registry's entry (`entity.minecraft.pig`, `air`), and `toString` caches that id on the object. Never put such a value's `toString` in a message.
- 1.20.1's `Component.Serializer` reads only the keys of the one component kind it picks (first present: text, translate, score, selector, keybind, nbt); 1.21.1 tries text, translatable, keybind, score, selector, nbt and takes the first that decodes. A strictness check on "every string key" over-refuses: walk only the chosen kind's keys, and only on objects vanilla reads as components.
- A check made stricter in one review round needs its own "accepted" cases in the same round. Each new refusal rule this task added without them produced the next round's Medium.
- Java's `String.isBlank` counts characters as blank (`\u000b`, ` `) that Gson's strict parser rejects. Match the parser's own whitespace set.
- A test-mod Forge item that counts calls is a cheap, exact way to prove "no ItemStack is built": four rewrite sites, four planted faults, each caught.
- Planted faults that target a line also edited in a later round must be re-anchored and re-proven with `--dry-run`, or the totals quietly count edits that no longer apply.
- A test name chosen in a brief can contain the username as a case-insensitive substring. Run the username scan on briefs and gate files too, not only on staged files.
