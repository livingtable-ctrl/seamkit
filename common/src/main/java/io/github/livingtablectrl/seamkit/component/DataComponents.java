package io.github.livingtablectrl.seamkit.component;

import com.mojang.serialization.Codec;
import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.compat.Ids;
import io.github.livingtablectrl.seamkit.component.vanilla.CustomData;
import io.github.livingtablectrl.seamkit.component.vanilla.DyedItemColor;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemContainerContents;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemEnchantments;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemLore;
import io.github.livingtablectrl.seamkit.component.vanilla.MapId;
import io.github.livingtablectrl.seamkit.component.vanilla.Unbreakable;
import io.github.livingtablectrl.seamkit.component.vanilla.WritableBookContent;
import io.github.livingtablectrl.seamkit.component.vanilla.WrittenBookContent;
import java.util.function.Function;
import javax.annotation.Nullable;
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
 *   <li>{@link #WRITABLE_BOOK_CONTENT} and {@link #WRITTEN_BOOK_CONTENT} share 1.20.1's {@code pages} key, so a stack
 *   holds at most one of them: setting one while the other is present throws {@link IllegalStateException}.</li>
 *   <li>An empty {@link #ENCHANTMENTS}, {@link #STORED_ENCHANTMENTS}, {@link #WRITABLE_BOOK_CONTENT} or
 *   {@link #CONTAINER} value is stored as absent, as vanilla 1.20.1 does; on an item without a 1.21 default for it,
 *   {@code has} is then false.</li>
 *   <li>Enchantment and container entries the kit cannot read (an unknown id from a removed mod, or a malformed
 *   entry) are kept on every write, never dropped.</li>
 *   <li>{@link #STORED_ENCHANTMENTS} hides its tooltip with {@code HideFlags} bit 32, which on 1.20.1 also hides
 *   the item's other "additional" tooltip lines.</li>
 * </ul>
 *
 * <p>Not mirrored:
 * <ul>
 *   <li>{@code ENCHANTMENT_GLINT_OVERRIDE}: 1.20.1 has no NBT for it; override {@code Item#isFoil} instead.</li>
 *   <li>{@code TOOL} and {@code INTANGIBLE_PROJECTILE}: 1.20.1 has no storage for them.</li>
 * </ul>
 */
public final class DataComponents {
    /** The custom name, {@code display.Name} on 1.20.1. Absent when the item has no custom name. */
    public static final DataComponentType<Component> CUSTOM_NAME =
            vanilla("custom_name", VanillaCodecs.TEXT, null, VanillaAccessors::customName, false);

    /** The lore lines, {@code display.Lore} on 1.20.1. Reads {@link ItemLore#EMPTY} when absent, as in 1.21. */
    public static final DataComponentType<ItemLore> LORE =
            vanilla("lore", ItemLore.CODEC, ItemLore.STREAM_CODEC, VanillaAccessors::lore, false);

    /** The dye colour, {@code display.color} plus {@code HideFlags} bit 64 on 1.20.1. */
    public static final DataComponentType<DyedItemColor> DYED_COLOR =
            vanilla("dyed_color", DyedItemColor.CODEC, DyedItemColor.STREAM_CODEC, VanillaAccessors::dyedColor, false);

    /** The damage, {@code Damage} on 1.20.1. Reads 0 on a damageable item without it, as in 1.21. */
    public static final DataComponentType<Integer> DAMAGE =
            vanilla("damage", ExtraCodecs.NON_NEGATIVE_INT, null, id -> VanillaAccessors.damage(), false);

    /** Unbreakable, {@code Unbreakable:1b} plus {@code HideFlags} bit 4 on 1.20.1. */
    public static final DataComponentType<Unbreakable> UNBREAKABLE =
            vanilla("unbreakable", Unbreakable.CODEC, Unbreakable.STREAM_CODEC, id -> VanillaAccessors.unbreakable(),
                    false);

    /** The map id, the int {@code map} on 1.20.1. */
    public static final DataComponentType<MapId> MAP_ID =
            vanilla("map_id", MapId.CODEC, MapId.STREAM_CODEC, id -> VanillaAccessors.mapId(), false);

    /**
     * The custom data: the item tag minus the keys vanilla and Seam Kit own. {@code set} adds or overwrites keys and
     * never deletes; {@code remove} and {@code set(null)} throw; a value holding an owned key throws
     * {@link IllegalArgumentException}. {@code Components.update} and {@code CustomData.update} also delete the keys
     * the function removed.
     */
    public static final DataComponentType<CustomData> CUSTOM_DATA =
            vanilla("custom_data", CustomData.CODEC, CustomData.STREAM_CODEC, id -> new CustomDataAccessor(), false);

    /** Read-only: the item's maximum damage, present only for damageable items. */
    public static final DataComponentType<Integer> MAX_DAMAGE =
            vanilla("max_damage", ExtraCodecs.POSITIVE_INT, null, id -> VanillaAccessors.maxDamage(), true);

    /** Read-only: the item's maximum stack size. Never absent. */
    public static final DataComponentType<Integer> MAX_STACK_SIZE =
            vanilla("max_stack_size", ExtraCodecs.intRange(1, 99), null, id -> VanillaAccessors.maxStackSize(),
                    true);

    /** Read-only: the item's base rarity, before the bump enchantments add to the displayed rarity. Never absent. */
    public static final DataComponentType<Rarity> RARITY =
            vanilla("rarity", VanillaCodecs.RARITY, null, id -> VanillaAccessors.rarity(), true);

    /** Read-only: the item's food properties (stack-aware on Forge), absent for items that are not food. */
    public static final DataComponentType<FoodProperties> FOOD =
            vanilla("food", VanillaCodecs.FOOD, null, id -> VanillaAccessors.food(), true);

    /**
     * The enchantments, {@code Enchantments} plus {@code HideFlags} bit 1 on 1.20.1, written in the value's order on
     * every item (an enchanted book included). Reads {@link ItemEnchantments#EMPTY} when absent, as in 1.21; an
     * empty value removes the list. Writing an enchantment that is not in the registry throws
     * {@link IllegalArgumentException} and writes nothing.
     */
    public static final DataComponentType<ItemEnchantments> ENCHANTMENTS = vanilla("enchantments",
            ItemEnchantments.CODEC, ItemEnchantments.STREAM_CODEC, EnchantmentListAccessor::enchantments, false);

    /**
     * The enchantments an enchanted book stores, {@code StoredEnchantments} plus {@code HideFlags} bit 32 on 1.20.1.
     * Reads {@link ItemEnchantments#EMPTY} when absent on an enchanted book, as in 1.21, and null on other items.
     */
    public static final DataComponentType<ItemEnchantments> STORED_ENCHANTMENTS = vanilla("stored_enchantments",
            ItemEnchantments.CODEC, ItemEnchantments.STREAM_CODEC, EnchantmentListAccessor::storedEnchantments,
            false);

    /**
     * A book and quill's pages, {@code pages} (plain strings) plus {@code filtered_pages} on 1.20.1. Reads
     * {@link WritableBookContent#EMPTY} when absent on a book and quill, as in 1.21, and null on other items. Setting
     * it on a stack that holds {@link #WRITTEN_BOOK_CONTENT} throws {@link IllegalStateException}.
     */
    public static final DataComponentType<WritableBookContent> WRITABLE_BOOK_CONTENT =
            vanilla("writable_book_content", WritableBookContent.CODEC, WritableBookContent.STREAM_CODEC,
                    id -> BookAccessors.writable(id, Ids.withDefaultNamespace("written_book_content")), false);

    /**
     * A signed book, {@code title}, {@code author}, {@code generation}, {@code pages} (JSON text) and their filtered
     * and resolved keys on 1.20.1. Absent when the item has no string {@code title}. Setting it on a stack that holds
     * {@link #WRITABLE_BOOK_CONTENT} throws {@link IllegalStateException}.
     */
    public static final DataComponentType<WrittenBookContent> WRITTEN_BOOK_CONTENT =
            vanilla("written_book_content", WrittenBookContent.CODEC, WrittenBookContent.STREAM_CODEC,
                    id -> BookAccessors.written(id, Ids.withDefaultNamespace("writable_book_content")), false);

    /**
     * A container item's contents, {@code BlockEntityTag.Items} on 1.20.1. Reads
     * {@link ItemContainerContents#EMPTY} when absent on a shulker box, as in 1.21, and null on other items; an empty
     * value removes {@code Items}, and then an emptied {@code BlockEntityTag}. Other {@code BlockEntityTag} keys are
     * kept.
     */
    public static final DataComponentType<ItemContainerContents> CONTAINER = vanilla("container",
            ItemContainerContents.CODEC, ItemContainerContents.STREAM_CODEC, ContainerAccessor::new, false);

    private DataComponents() {}

    private static <T> DataComponentType<T> vanilla(String path, Codec<T> codec,
            @Nullable StreamCodec<? super RegistryFriendlyByteBuf, T> streamCodec,
            Function<ResourceLocation, VanillaAccessor<T>> accessor, boolean readOnly) {
        ResourceLocation id = Ids.withDefaultNamespace(path);
        return DataComponentType.vanilla(id, codec, streamCodec, accessor.apply(id), readOnly);
    }
}
