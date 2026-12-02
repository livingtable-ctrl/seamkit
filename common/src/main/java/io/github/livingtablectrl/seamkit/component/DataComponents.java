package io.github.livingtablectrl.seamkit.component;

import com.mojang.serialization.Codec;
import io.github.livingtablectrl.seamkit.compat.Ids;
import io.github.livingtablectrl.seamkit.component.vanilla.CustomData;
import io.github.livingtablectrl.seamkit.component.vanilla.DyedItemColor;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemLore;
import io.github.livingtablectrl.seamkit.component.vanilla.MapId;
import io.github.livingtablectrl.seamkit.component.vanilla.Unbreakable;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Rarity;

/**
 * Vanilla data components, the 1.20.1 stand-in for 1.21's {@code DataComponents}: same class name, same field names,
 * same ids. Each type works with every {@link Components} method, but it is a view onto vanilla 1.20.1's own NBT
 * (for example {@code display.Name} for {@link #CUSTOM_NAME}), never stored under {@code seamkit:components}, so
 * vanilla and other mods see the same data. Loading this class registers nothing.
 *
 * <p>Differences from 1.21 (also in {@code NOTES/api-differences.md}):
 * <ul>
 *   <li>{@link #MAX_DAMAGE}, {@link #MAX_STACK_SIZE}, {@link #RARITY} and {@link #FOOD} are read-only, because
 *   1.20.1 takes them from the item: {@code set} and {@code remove} throw {@link UnsupportedOperationException}.</li>
 *   <li>{@code Components.registerDefault} throws for every type here: the defaults come from the item.</li>
 *   <li>{@link #FOOD} holds 1.20.1's {@code FoodProperties} class, and its codec always fails.</li>
 *   <li>{@link #CUSTOM_DATA} shares the item tag with other mods, so {@code set} only adds or overwrites keys,
 *   {@code remove} throws, and keys vanilla or the kit own are hidden and rejected. Delete keys with
 *   {@code CustomData.update}.</li>
 *   <li>The codecs keep 1.21's ranges ({@link #MAX_STACK_SIZE} 1 to 99, {@link #DAMAGE} non-negative,
 *   {@link #MAX_DAMAGE} positive), but the read-only values come straight from the item and are not clamped: a Forge
 *   item may report a stack size above 99, which reads fine and fails only when encoded with the codec.</li>
 * </ul>
 *
 * <p>Not mirrored:
 * <ul>
 *   <li>{@code ENCHANTMENT_GLINT_OVERRIDE}: 1.20.1 has no NBT for it; override {@code Item#isFoil} instead.</li>
 *   <li>{@code TOOL} and {@code INTANGIBLE_PROJECTILE}: 1.20.1 has no storage for them.</li>
 * </ul>
 * Enchantments, stored enchantments, written books and container contents come later: enchantments use
 * {@code HideFlags} bits 1 and 32, container contents use {@code BlockEntityTag}, and books use their own keys.
 */
public final class DataComponents {
    /** The custom name, {@code display.Name} on 1.20.1. Absent when the item has no custom name. */
    public static final DataComponentType<Component> CUSTOM_NAME =
            vanilla("custom_name", VanillaCodecs.TEXT, VanillaAccessors::customName, false);

    /** The lore lines, {@code display.Lore} on 1.20.1. Reads {@link ItemLore#EMPTY} when absent, as in 1.21. */
    public static final DataComponentType<ItemLore> LORE =
            vanilla("lore", ItemLore.CODEC, VanillaAccessors::lore, false);

    /** The dye colour, {@code display.color} plus {@code HideFlags} bit 64 on 1.20.1. */
    public static final DataComponentType<DyedItemColor> DYED_COLOR =
            vanilla("dyed_color", DyedItemColor.CODEC, VanillaAccessors::dyedColor, false);

    /** The damage, {@code Damage} on 1.20.1. Reads 0 on a damageable item without it, as in 1.21. */
    public static final DataComponentType<Integer> DAMAGE =
            vanilla("damage", ExtraCodecs.NON_NEGATIVE_INT, id -> VanillaAccessors.damage(), false);

    /** Unbreakable, {@code Unbreakable:1b} plus {@code HideFlags} bit 4 on 1.20.1. */
    public static final DataComponentType<Unbreakable> UNBREAKABLE =
            vanilla("unbreakable", Unbreakable.CODEC, id -> VanillaAccessors.unbreakable(), false);

    /** The map id, the int {@code map} on 1.20.1. */
    public static final DataComponentType<MapId> MAP_ID =
            vanilla("map_id", MapId.CODEC, id -> VanillaAccessors.mapId(), false);

    /**
     * The custom data: the item tag minus the keys vanilla and Seam Kit own. {@code set} adds or overwrites keys and
     * never deletes; {@code remove} and {@code set(null)} throw; a value holding an owned key throws
     * {@link IllegalArgumentException}. {@code Components.update} and {@code CustomData.update} also delete the keys
     * the function removed.
     */
    public static final DataComponentType<CustomData> CUSTOM_DATA =
            vanilla("custom_data", CustomData.CODEC, id -> new CustomDataAccessor(), false);

    /** Read-only: the item's maximum damage, present only for damageable items. */
    public static final DataComponentType<Integer> MAX_DAMAGE =
            vanilla("max_damage", ExtraCodecs.POSITIVE_INT, id -> VanillaAccessors.maxDamage(), true);

    /** Read-only: the item's maximum stack size. Never absent. */
    public static final DataComponentType<Integer> MAX_STACK_SIZE =
            vanilla("max_stack_size", ExtraCodecs.intRange(1, 99), id -> VanillaAccessors.maxStackSize(), true);

    /** Read-only: the item's base rarity, before the bump enchantments add to the displayed rarity. Never absent. */
    public static final DataComponentType<Rarity> RARITY =
            vanilla("rarity", VanillaCodecs.RARITY, id -> VanillaAccessors.rarity(), true);

    /** Read-only: the item's food properties (stack-aware on Forge), absent for items that are not food. */
    public static final DataComponentType<FoodProperties> FOOD =
            vanilla("food", VanillaCodecs.FOOD, id -> VanillaAccessors.food(), true);

    private DataComponents() {}

    private static <T> DataComponentType<T> vanilla(String path, Codec<T> codec,
            Function<ResourceLocation, VanillaAccessor<T>> accessor, boolean readOnly) {
        ResourceLocation id = Ids.withDefaultNamespace(path);
        return DataComponentType.vanilla(id, codec, accessor.apply(id), readOnly);
    }
}
