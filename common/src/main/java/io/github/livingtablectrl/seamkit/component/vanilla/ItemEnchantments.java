package io.github.livingtablectrl.seamkit.component.vanilla;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.netty.handler.codec.DecoderException;
import it.unimi.dsi.fastutil.objects.AbstractObject2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.enchantment.Enchantment;

/**
 * Enchantments and their levels, the 1.20.1 stand-in for 1.21's {@code ItemEnchantments}. On 1.20.1 they are the item
 * tag's {@code Enchantments} or {@code StoredEnchantments} list, and a hidden tooltip is a {@code HideFlags} bit.
 * Instances are immutable; change them through {@link Mutable}.
 *
 * <p>Enchantments are a static registry on 1.20.1, so a holder comes from
 * {@code BuiltInRegistries.ENCHANTMENT.wrapAsHolder(enchantment)}. The order the enchantments were added in is kept,
 * and is the order they are written to the item; equality ignores it, as 1.21's does.
 *
 * <p>Not mirrored: 1.21's {@code addToTooltip}, since 1.20.1 has no {@code TooltipProvider} or
 * {@code TooltipContext}; vanilla 1.20.1 draws the tooltip from the item tag itself.
 */
public final class ItemEnchantments {
    /** No enchantments, shown in the tooltip. */
    public static final ItemEnchantments EMPTY = new ItemEnchantments(new Object2IntLinkedOpenHashMap<>(), true);

    private static final int MAX_LEVEL = 255;

    private static final Codec<Holder<Enchantment>> ENCHANTMENT_CODEC =
            BuiltInRegistries.ENCHANTMENT.holderByNameCodec();

    private static final Codec<Map<Holder<Enchantment>, Integer>> LEVELS_CODEC =
            Codec.unboundedMap(ENCHANTMENT_CODEC, Codec.intRange(0, MAX_LEVEL));

    // Built through a DataResult: DFU 6 hands a partial map (holding the out-of-range level) to the next step.
    private static final Codec<ItemEnchantments> FULL_CODEC = RecordCodecBuilder.<Parts>create(instance -> instance
                    .group(LEVELS_CODEC.fieldOf("levels").forGetter(Parts::levels),
                            ValueCodecs.SHOW_IN_TOOLTIP.forGetter(Parts::showInTooltip))
                    .apply(instance, Parts::new))
            .flatXmap(parts -> build(parts.levels(), parts.showInTooltip()),
                    value -> DataResult.success(new Parts(value.levels(), value.showInTooltip)));

    /**
     * {@code {levels: {"<enchantment id>": 0..255}, show_in_tooltip: bool}}, the flag defaulting to true and left
     * out when true; the bare levels map also decodes, with the tooltip shown. The same shapes as 1.21. An unknown
     * enchantment id is an error naming it.
     */
    public static final Codec<ItemEnchantments> CODEC = ValueCodecs.withAlternative(FULL_CODEC,
            LEVELS_CODEC.flatXmap(levels -> build(levels, true), value -> DataResult.success(value.levels())));

    /**
     * The enchantments as registry ids with var-int levels, then the tooltip flag, as 1.21. Encoding a holder that
     * is not a bound registry holder (a direct holder, even of a registered enchantment, or an unbound one) or an
     * enchantment that is not in the registry throws {@code EncoderException}; decoding a level outside 0 to 255
     * throws {@link DecoderException}.
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, ItemEnchantments> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.<RegistryFriendlyByteBuf, Holder<Enchantment>, Integer,
                    Object2IntLinkedOpenHashMap<Holder<Enchantment>>>map(Object2IntLinkedOpenHashMap::new,
                    ByteBufCodecs.holderRegistry(Registries.ENCHANTMENT), ByteBufCodecs.VAR_INT),
            enchantments -> enchantments.enchantments,
            ByteBufCodecs.BOOL, ItemEnchantments::showInTooltip,
            ItemEnchantments::fromStream);

    private final Object2IntLinkedOpenHashMap<Holder<Enchantment>> enchantments;
    private final boolean showInTooltip;
    private final Set<Object2IntMap.Entry<Holder<Enchantment>>> entries;

    /** The two fields of the full codec shape. */
    private record Parts(Map<Holder<Enchantment>, Integer> levels, boolean showInTooltip) { }

    /**
     * Builds a value from a map of levels, keeping the map's iteration order. 1.21 keeps this constructor
     * package-private; {@link Mutable} is the usual way to build one.
     *
     * @param enchantments the levels; copied
     * @param showInTooltip whether the enchantments are listed in the tooltip
     * @throws IllegalArgumentException if a level is outside 0 to 255, naming the enchantment and level
     */
    public ItemEnchantments(Object2IntMap<Holder<Enchantment>> enchantments, boolean showInTooltip) {
        this.enchantments = new Object2IntLinkedOpenHashMap<>(enchantments);
        this.showInTooltip = showInTooltip;
        Set<Object2IntMap.Entry<Holder<Enchantment>>> snapshot = new LinkedHashSet<>();
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : this.enchantments.object2IntEntrySet()) {
            int level = entry.getIntValue();
            if (level < 0 || level > MAX_LEVEL) {
                throw new IllegalArgumentException(
                        "Enchantment " + entry.getKey() + " has invalid level " + level + "; levels are 0 to 255");
            }
            snapshot.add(new AbstractObject2IntMap.BasicEntry<>(entry.getKey(), level));
        }
        this.entries = Collections.unmodifiableSet(snapshot);
    }

    private static DataResult<ItemEnchantments> build(Map<Holder<Enchantment>, Integer> levels,
            boolean showInTooltip) {
        Object2IntLinkedOpenHashMap<Holder<Enchantment>> map = new Object2IntLinkedOpenHashMap<>();
        levels.forEach((enchantment, level) -> map.put(enchantment, level.intValue()));
        try {
            return DataResult.success(new ItemEnchantments(map, showInTooltip));
        } catch (IllegalArgumentException e) {
            return DataResult.error(e::getMessage);
        }
    }

    private static ItemEnchantments fromStream(Object2IntLinkedOpenHashMap<Holder<Enchantment>> levels,
            boolean showInTooltip) {
        try {
            return new ItemEnchantments(levels, showInTooltip);
        } catch (IllegalArgumentException e) {
            throw new DecoderException(e.getMessage(), e);
        }
    }

    private Map<Holder<Enchantment>, Integer> levels() {
        return Collections.unmodifiableMap(enchantments);
    }

    /**
     * The level of an enchantment.
     *
     * @param enchantment the enchantment
     * @return its level, or 0 when absent
     */
    public int getLevel(Holder<Enchantment> enchantment) {
        return enchantments.getInt(enchantment);
    }

    /**
     * Whether the enchantments are listed in the tooltip. 1.21 keeps this as a package-private field; Seam Kit
     * exposes it so the 1.20.1 {@code HideFlags} bit can be written.
     *
     * @return true if shown
     */
    public boolean showInTooltip() {
        return showInTooltip;
    }

    /**
     * A copy with a different tooltip setting.
     *
     * @param showInTooltip whether the enchantments are listed in the tooltip
     * @return the copy
     */
    public ItemEnchantments withTooltip(boolean showInTooltip) {
        return new ItemEnchantments(enchantments, showInTooltip);
    }

    /**
     * The enchantments, in the order they were added.
     *
     * @return an unmodifiable view
     */
    public Set<Holder<Enchantment>> keySet() {
        return Collections.unmodifiableSet(enchantments.keySet());
    }

    /**
     * The enchantments and levels, in the order they were added.
     *
     * @return an unmodifiable set of unmodifiable entries
     */
    public Set<Object2IntMap.Entry<Holder<Enchantment>>> entrySet() {
        return entries;
    }

    /**
     * The number of enchantments.
     *
     * @return the count
     */
    public int size() {
        return enchantments.size();
    }

    /**
     * Whether there are no enchantments.
     *
     * @return true if empty
     */
    public boolean isEmpty() {
        return enchantments.isEmpty();
    }

    @Override
    public boolean equals(Object other) {
        return other == this || other instanceof ItemEnchantments that
                && showInTooltip == that.showInTooltip && enchantments.equals(that.enchantments);
    }

    @Override
    public int hashCode() {
        return 31 * enchantments.hashCode() + (showInTooltip ? 1 : 0);
    }

    @Override
    public String toString() {
        return "ItemEnchantments{enchantments=" + enchantments + ", showInTooltip=" + showInTooltip + "}";
    }

    /** A changeable copy of an {@link ItemEnchantments}, as 1.21's {@code ItemEnchantments.Mutable}. */
    public static class Mutable {
        private final Object2IntLinkedOpenHashMap<Holder<Enchantment>> enchantments;
        private final boolean showInTooltip;

        /**
         * Starts from a value's enchantments and tooltip setting.
         *
         * @param enchantments the value to copy
         */
        public Mutable(ItemEnchantments enchantments) {
            this.enchantments = new Object2IntLinkedOpenHashMap<>(enchantments.enchantments);
            this.showInTooltip = enchantments.showInTooltip;
        }

        /**
         * Sets a level. A level of 0 or less removes the enchantment; a level above 255 is stored as 255.
         *
         * @param enchantment the enchantment
         * @param level the level
         */
        public void set(Holder<Enchantment> enchantment, int level) {
            if (level <= 0) {
                enchantments.removeInt(enchantment);
            } else {
                enchantments.put(enchantment, Math.min(level, MAX_LEVEL));
            }
        }

        /**
         * Raises a level to at least the given one; a level of 0 or less does nothing, and above 255 counts as 255.
         *
         * @param enchantment the enchantment
         * @param level the level
         */
        public void upgrade(Holder<Enchantment> enchantment, int level) {
            if (level > 0) {
                enchantments.mergeInt(enchantment, Math.min(level, MAX_LEVEL), Integer::max);
            }
        }

        /**
         * Removes the enchantments that match.
         *
         * @param predicate picks the enchantments to remove
         */
        public void removeIf(Predicate<Holder<Enchantment>> predicate) {
            enchantments.keySet().removeIf(predicate);
        }

        /**
         * The level of an enchantment.
         *
         * @param enchantment the enchantment
         * @return its level, or 0 when absent
         */
        public int getLevel(Holder<Enchantment> enchantment) {
            return enchantments.getInt(enchantment);
        }

        /**
         * The enchantments, in the order they were added.
         *
         * @return a live view
         */
        public Set<Holder<Enchantment>> keySet() {
            return enchantments.keySet();
        }

        /**
         * An immutable value with these enchantments and the source's tooltip setting.
         *
         * @return the value
         */
        public ItemEnchantments toImmutable() {
            return new ItemEnchantments(enchantments, showInTooltip);
        }
    }
}
