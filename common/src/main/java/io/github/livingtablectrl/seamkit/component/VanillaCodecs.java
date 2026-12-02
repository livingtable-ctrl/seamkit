package io.github.livingtablectrl.seamkit.component;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import java.io.IOException;
import java.io.StringReader;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Rarity;

/** Codecs of the vanilla components whose value types are vanilla classes. */
final class VanillaCodecs {
    /** Reads one JSON value; the reader it is given decides strictness. */
    private static final TypeAdapter<JsonElement> JSON = new Gson().getAdapter(JsonElement.class);
    private static final int QUOTE_LIMIT = 200;

    /**
     * A text component stored as its JSON string, the NBT shape 1.21.1 uses for {@code minecraft:custom_name}.
     * JSON {@code null}, empty or malformed input is an error. (The lore codec in {@code component.vanilla} has its
     * own copy; the two packages cannot share a package-private class.)
     */
    static final Codec<Component> TEXT = Codec.STRING.flatXmap(VanillaCodecs::parseText, VanillaCodecs::writeText);

    /** The lowercase enum name, as 1.21's {@code Rarity} codec. */
    static final Codec<Rarity> RARITY = Codec.STRING.flatXmap(VanillaCodecs::parseRarity,
            rarity -> DataResult.success(rarity.name().toLowerCase(Locale.ROOT)));

    /** Always fails: 1.20.1's {@code FoodProperties} has no codec, and its effects hold live effect instances. */
    static final Codec<FoodProperties> FOOD = Codec.PASSTHROUGH.flatXmap(
            ignored -> DataResult.error(VanillaCodecs::noFoodCodec),
            ignored -> DataResult.error(VanillaCodecs::noFoodCodec));

    private VanillaCodecs() {}

    private static String noFoodCodec() {
        return "minecraft:food has no codec on 1.20.1: FoodProperties cannot be saved or sent";
    }

    private static DataResult<Rarity> parseRarity(String name) {
        for (Rarity rarity : Rarity.values()) {
            if (rarity.name().toLowerCase(Locale.ROOT).equals(name)) {
                return DataResult.success(rarity);
            }
        }
        return DataResult.error(() -> "Unknown rarity: " + name);
    }

    /**
     * Parses a text component from a JSON string that must be exactly one strict JSON value: trailing input (as in
     * {@code 2 cups flour}, which vanilla's {@code Component.Serializer.fromJson(String)} would cut to {@code 2}),
     * malformed, empty, too deeply nested or JSON {@code null} input is an error quoting the start of the text and
     * its length; a {@link StackOverflowError} inside the parse is turned into an error. The NBT accessors use it too
     * ({@code VanillaAccessors.parseText}); its twin for the value classes is {@code ValueCodecs.parseText} in
     * {@code component.vanilla}, which a package-private class here cannot share; keep the two the same.
     */
    static DataResult<Component> parseText(String json) {
        try {
            JsonReader reader = new JsonReader(new StringReader(json));
            reader.setLenient(false);
            JsonElement element = JSON.read(reader);
            boolean trailing;
            try {
                // A strict reader throws here, rather than answering, when more input follows the value.
                trailing = reader.peek() != JsonToken.END_DOCUMENT;
            } catch (IOException | RuntimeException e) {
                trailing = true;
            }
            if (trailing) {
                return DataResult.error(() -> "Text component JSON is followed by more input: " + quote(json));
            }
            Component text = Component.Serializer.fromJson(element);
            return text != null
                    ? DataResult.success(text)
                    : DataResult.error(() -> "Text component JSON is empty or null: " + quote(json));
        } catch (IOException | RuntimeException e) {
            return DataResult.error(() -> "Malformed text component JSON " + quote(json) + ": " + cap(e.getMessage()));
        } catch (StackOverflowError e) {
            // Deeply nested JSON must never crash the reading thread.
            return DataResult.error(() -> "Text component JSON is nested too deeply: " + quote(json));
        }
    }

    /** The first 200 characters of the input, quoted, plus its length, so a huge input never floods a message. */
    private static String quote(String json) {
        String shown = json.length() <= QUOTE_LIMIT ? json : json.substring(0, QUOTE_LIMIT) + "...";
        return "\"" + shown + "\" (" + json.length() + " characters)";
    }

    /**
     * A cause's message capped like {@link #quote}: vanilla's "Don't know how to turn ... into a Component" holds the
     * whole element, and Gson's error path grows with the nesting depth.
     */
    private static String cap(String message) {
        if (message == null || message.length() <= QUOTE_LIMIT) {
            return String.valueOf(message);
        }
        return message.substring(0, QUOTE_LIMIT) + "... (message of " + message.length() + " characters)";
    }

    private static DataResult<String> writeText(Component text) {
        try {
            return DataResult.success(Component.Serializer.toJson(text));
        } catch (RuntimeException e) {
            return DataResult.error(() -> "Could not write text component " + cap(String.valueOf(text)) + ": "
                    + cap(e.getMessage()));
        }
    }
}
