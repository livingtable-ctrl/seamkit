package io.github.livingtablectrl.seamkit.component.vanilla;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Decoder;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.network.chat.Component;

/** Codec pieces shared by the value classes in this package. */
final class ValueCodecs {
    private static final String SHOW_IN_TOOLTIP_FIELD = "show_in_tooltip";

    /** Reads one JSON value; the reader it is given decides strictness. */
    private static final TypeAdapter<JsonElement> JSON = new Gson().getAdapter(JsonElement.class);
    private static final int QUOTE_LIMIT = 200;
    private static final int ALTERNATIVE_LIMIT = 600;

    /**
     * The optional {@code show_in_tooltip} field, true when missing and left out when true. Unlike DFU 6's
     * {@code optionalFieldOf}, a present but unreadable value is an error rather than a silent default, as in 1.21.
     */
    static final MapCodec<Boolean> SHOW_IN_TOOLTIP = strictOptional(SHOW_IN_TOOLTIP_FIELD, Codec.BOOL, true);

    /**
     * A text component stored as its JSON string, the NBT shape 1.21.1 uses for lore lines and custom names. JSON
     * {@code null}, empty or malformed input is an error.
     */
    static final Codec<Component> FLAT_TEXT = flatText(Integer.MAX_VALUE);

    private ValueCodecs() {}

    /**
     * An optional field with a default, as DFU 7's {@code optionalFieldOf(name, default)} in 1.21: a missing field
     * decodes as the default, a present but unreadable one is an error, and the default is left out when encoding.
     */
    static <T> MapCodec<T> strictOptional(String name, Codec<T> codec, T defaultValue) {
        return new MapCodec<>() {
            @Override
            public <O> Stream<O> keys(DynamicOps<O> ops) {
                return Stream.of(ops.createString(name));
            }

            @Override
            public <O> DataResult<T> decode(DynamicOps<O> ops, MapLike<O> input) {
                O value = input.get(name);
                return isMissing(ops, value) ? DataResult.success(defaultValue) : codec.parse(ops, value);
            }

            @Override
            public <O> RecordBuilder<O> encode(T value, DynamicOps<O> ops, RecordBuilder<O> prefix) {
                return Objects.equals(value, defaultValue) ? prefix : prefix.add(name, codec.encodeStart(ops, value));
            }

            @Override
            public String toString() {
                return "StrictOptional[" + name + " = " + defaultValue + "]";
            }
        };
    }

    /**
     * An optional field without a default, as DFU 7's {@code optionalFieldOf(name)} in 1.21: a present but
     * unreadable value is an error, and an empty value is left out when encoding.
     */
    static <T> MapCodec<Optional<T>> strictOptional(String name, Codec<T> codec) {
        return new MapCodec<>() {
            @Override
            public <O> Stream<O> keys(DynamicOps<O> ops) {
                return Stream.of(ops.createString(name));
            }

            @Override
            public <O> DataResult<Optional<T>> decode(DynamicOps<O> ops, MapLike<O> input) {
                O value = input.get(name);
                return isMissing(ops, value)
                        ? DataResult.success(Optional.empty())
                        : codec.parse(ops, value).map(Optional::of);
            }

            @Override
            public <O> RecordBuilder<O> encode(Optional<T> value, DynamicOps<O> ops, RecordBuilder<O> prefix) {
                return value.isPresent() ? prefix.add(name, codec.encodeStart(ops, value.get())) : prefix;
            }

            @Override
            public String toString() {
                return "StrictOptional[" + name + "]";
            }
        };
    }

    /**
     * Encodes with the primary codec; decodes with the primary codec, else the alternative, as 1.21's
     * {@code Codec.withAlternative}. When both fail, the error names both reasons.
     */
    static <T> Codec<T> withAlternative(Codec<T> primary, Codec<? extends T> alternative) {
        return Codec.of(primary, new Decoder<T>() {
            @Override
            public <O> DataResult<Pair<T, O>> decode(DynamicOps<O> ops, O input) {
                DataResult<Pair<T, O>> first = primary.decode(ops, input);
                if (first.result().isPresent()) {
                    return first;
                }
                DataResult<Pair<T, O>> second = alternative.decode(ops, input)
                        .map(pair -> Pair.<T, O>of(pair.getFirst(), pair.getSecond()));
                if (second.result().isPresent()) {
                    return second;
                }
                String firstError = first.error().map(DataResult.PartialResult::message).orElse("unknown error");
                String secondError = second.error().map(DataResult.PartialResult::message).orElse("unknown error");
                // DFU's own messages can hold the whole input, so the primary form's message is capped.
                return DataResult.error(() -> capAlternative(firstError) + "; alternative form: "
                        + capAlternative(secondError));
            }
        });
    }

    /**
     * Whether a field value counts as missing: no value, or the ops' empty value, which ops that compress maps put
     * in the place of a field the record left out.
     */
    private static <O> boolean isMissing(DynamicOps<O> ops, O value) {
        return value == null || value.equals(ops.empty());
    }

    /**
     * One side of {@link #withAlternative}'s error, capped above the longest {@link #parseText} error so a JSON
     * parser's cause survives, while DFU's own messages, which can hold the whole input, stay short.
     */
    private static String capAlternative(String message) {
        return message.length() <= ALTERNATIVE_LIMIT
                ? message
                : message.substring(0, ALTERNATIVE_LIMIT) + "... (message of " + message.length() + " characters)";
    }

    /** A list of at most {@code maxSize} elements, both ways, as 1.21's {@code sizeLimitedListOf}. */
    static <T> Codec<List<T>> sizeLimitedList(Codec<T> element, int maxSize) {
        return element.listOf().flatXmap(list -> checkSize(list, maxSize), list -> checkSize(list, maxSize));
    }

    /** A string of at most {@code maxLength} characters, both ways, as 1.21's {@code Codec.string(0, max)}. */
    static Codec<String> sizeLimitedString(int maxLength) {
        return Codec.STRING.flatXmap(s -> checkLength(s, maxLength), s -> checkLength(s, maxLength));
    }

    /**
     * A text component stored as its JSON string of at most {@code maxLength} characters, as 1.21's
     * {@code ComponentSerialization.flatCodec(maxLength)}, but parsed strictly: the whole string must be one JSON
     * value. JSON {@code null}, empty, malformed or trailing input is an error.
     */
    static Codec<Component> flatText(int maxLength) {
        return Codec.STRING.flatXmap(json -> checkLength(json, maxLength).flatMap(ValueCodecs::parseText),
                text -> writeText(text).flatMap(json -> checkLength(json, maxLength)));
    }

    private static <T> DataResult<List<T>> checkSize(List<T> list, int maxSize) {
        return list.size() <= maxSize
                ? DataResult.success(list)
                : DataResult.error(() -> "List has " + list.size() + " entries; at most " + maxSize + " are allowed");
    }

    private static DataResult<String> checkLength(String value, int maxLength) {
        return value.length() <= maxLength
                ? DataResult.success(value)
                : DataResult.error(() -> "String is " + value.length() + " characters long; at most " + maxLength
                        + " are allowed");
    }

    /**
     * Parses a text component from a JSON string that must be exactly one strict JSON value: trailing input (as in
     * {@code 2 cups flour}, which vanilla's {@code Component.Serializer.fromJson(String)} would cut to {@code 2}),
     * malformed, empty, too deeply nested or JSON {@code null} input is an error quoting the start of the text and
     * its length; a {@link StackOverflowError} inside the parse is turned into an error. Twin of
     * {@code VanillaCodecs.parseText} in {@code component}, which a package-private class here cannot share; keep the
     * two the same.
     */
    private static DataResult<Component> parseText(String json) {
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
