package io.github.livingtablectrl.seamkit.component.vanilla;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import java.util.stream.Stream;
import net.minecraft.network.chat.Component;

/** Codec pieces shared by the value classes in this package. */
final class ValueCodecs {
    private static final String SHOW_IN_TOOLTIP_FIELD = "show_in_tooltip";

    /**
     * The optional {@code show_in_tooltip} field, true when missing and left out when true. Unlike DFU 6's
     * {@code optionalFieldOf}, a present but unreadable value is an error rather than a silent default, as in 1.21.
     */
    static final MapCodec<Boolean> SHOW_IN_TOOLTIP = new MapCodec<>() {
        @Override
        public <T> Stream<T> keys(DynamicOps<T> ops) {
            return Stream.of(ops.createString(SHOW_IN_TOOLTIP_FIELD));
        }

        @Override
        public <T> DataResult<Boolean> decode(DynamicOps<T> ops, MapLike<T> input) {
            T value = input.get(SHOW_IN_TOOLTIP_FIELD);
            return value == null ? DataResult.success(true) : Codec.BOOL.parse(ops, value);
        }

        @Override
        public <T> RecordBuilder<T> encode(Boolean value, DynamicOps<T> ops, RecordBuilder<T> prefix) {
            return value ? prefix : prefix.add(SHOW_IN_TOOLTIP_FIELD, Codec.BOOL.encodeStart(ops, value));
        }

        @Override
        public String toString() {
            return "ShowInTooltip";
        }
    };

    /**
     * A text component stored as its JSON string, the NBT shape 1.21.1 uses for lore lines and custom names. JSON
     * {@code null}, empty or malformed input is an error.
     */
    static final Codec<Component> FLAT_TEXT = Codec.STRING.flatXmap(ValueCodecs::parseText, ValueCodecs::writeText);

    private ValueCodecs() {}

    private static DataResult<Component> parseText(String json) {
        try {
            Component text = Component.Serializer.fromJson(json);
            return text != null
                    ? DataResult.success(text)
                    : DataResult.error(() -> "Text component JSON is empty or null: " + json);
        } catch (RuntimeException e) {
            return DataResult.error(() -> "Malformed text component JSON " + json + ": " + e.getMessage());
        }
    }

    private static DataResult<String> writeText(Component text) {
        try {
            return DataResult.success(Component.Serializer.toJson(text));
        } catch (RuntimeException e) {
            return DataResult.error(() -> "Could not write text component " + text + ": " + e.getMessage());
        }
    }
}
