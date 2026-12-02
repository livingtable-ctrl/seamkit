package io.github.livingtablectrl.seamkit.component;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Rarity;

/** Codecs of the vanilla components whose value types are vanilla classes. */
final class VanillaCodecs {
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
