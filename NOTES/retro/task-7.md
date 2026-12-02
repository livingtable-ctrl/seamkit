RETRO task-7 (vanilla DataComponents: enchantments, books, container)

- `Component.Serializer.fromJsonLenient` reads the first unquoted token, so a plain page "hello world" becomes "hello". Strict `fromJson(String)` still reads only one JSON value: "2 cups flour" becomes 2. Require `END_DOCUMENT` after the value, or a write-back saves the cut text.
- After a strict Gson read, `peek()` on trailing input throws a `MalformedJsonException` that advises `setLenient(true)`. Catch it and give your own "followed by more input" message.
- Deeply nested JSON (about 8000 levels) throws `StackOverflowError` in `Component.Serializer.fromJson(JsonElement)`, an `Error` that a `RuntimeException` catch misses. Vanilla crashes the same way.
- Error texts can embed the whole input: DFU's "Not a map: <input>", the serializer's "Don't know how to turn <element> into a Component", and Gson's `$[0][0]...` path. Cap the cause message as well as the quoted input.
- `Components.set` and `remove` read the old value first, so a "read" WARN fires inside writes. Word every outcome text so it is true for get, set and remove alike.
- 1.20.1 `EnchantmentHelper.setEnchantments` writes `StoredEnchantments` on an enchanted book; 1.21 keeps the two components apart. Write the `Enchantments` list directly.
- 1.20.1 written and writable books share the `pages` key, so the two 1.21 components cannot both be present. Setting one over the other throws instead of silently overwriting.
- Vanilla's own writers drop list entries they cannot read (an unknown enchantment id, an item from a removed mod). A read-modify-write through the kit must keep them.
- A short-cut decoder that skips a codec form on non-map input breaks under ops where `compressMaps()` is true, which write records as lists.
- A plan's simplified records (`Map<Enchantment,Integer>`, `List<String> pages`) were replaced by 1.21's real shapes (`Holder<Enchantment>`, `Filterable`), because the first user's port calls those members.
