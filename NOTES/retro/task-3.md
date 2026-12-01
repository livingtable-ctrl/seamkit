RETRO task-3 (StreamCodec core and ByteBufCodecs)

- Under `fabric-loader-junit`, the Knot class loader and the JUnit launcher each load their own opentest4j, so `assertThrows(AssertionFailedError.class, ...)` never matches. Match the failure by class name instead (`CodecAssertions.assertFailsAssertion`).
- Vanilla 1.20.1 read helpers fail with plain `RuntimeException` ("VarInt too big", the `NbtAccounter` quota, the NBT depth check), and `readNbt` throws `EncoderException` on bad input. Wrap them into `DecoderException` at the codec boundary so callers get one clear error type.
- A hostile collection count must not size the collection. Clamp the initial capacity and let the short buffer fail the read; a test with count `Integer.MAX_VALUE` and two payload bytes proves it.
- ModDevGradle prints "WARNING: ... mcp_config ... is not present in the artifact manifest" on every build. A "no warnings" check must match javac's `File.java:N: warning:` form, not the bare word.
- `:fabric:test` leaves an untracked `fabric/logs/` folder once a test touches logging. It is not in `.gitignore` yet.
- A minor review finding that is really a gap against an owner rule (here "bad input for every codec") is worth one fix round, not a deferral.
