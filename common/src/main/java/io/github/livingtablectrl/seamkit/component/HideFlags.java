package io.github.livingtablectrl.seamkit.component;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

/**
 * The 1.20.1 item tag's {@code HideFlags} int, which holds the {@code show_in_tooltip} settings of several 1.21
 * components. Only the given bit is ever changed.
 */
final class HideFlags {
    /** {@code ItemStack.TooltipPart.ENCHANTMENTS}; {@code minecraft:enchantments}. */
    static final int ENCHANTMENTS = 1;
    /** {@code ItemStack.TooltipPart.UNBREAKABLE}. */
    static final int UNBREAKABLE = 4;
    /** {@code ItemStack.TooltipPart.ADDITIONAL}; {@code minecraft:stored_enchantments}, and other extra lines. */
    static final int ADDITIONAL = 32;
    /** {@code ItemStack.TooltipPart.DYE}. */
    static final int DYE = 64;

    private static final String KEY = "HideFlags";

    private HideFlags() {}

    /**
     * Whether the bit is set. A missing or non-numeric {@code HideFlags} hides nothing, as in vanilla.
     *
     * @param stack the stack
     * @param bit the mask
     * @return true if hidden
     */
    static boolean isHidden(ItemStack stack, int bit) {
        CompoundTag tag = stack.getTag();
        return tag != null && tag.contains(KEY, Tag.TAG_ANY_NUMERIC) && (tag.getInt(KEY) & bit) != 0;
    }

    /**
     * Sets or clears the bit. Hiding creates {@code HideFlags} if needed and replaces a non-numeric one, as
     * vanilla's {@code hideTooltipPart} does. Showing never creates it, leaves a non-numeric one alone, and
     * removes it when it becomes 0. Does not remove an emptied tag; the caller cleans up.
     *
     * @param stack the stack
     * @param bit the mask
     * @param show false to set the bit, true to clear it
     */
    static void setShown(ItemStack stack, int bit, boolean show) {
        CompoundTag tag = stack.getTag();
        boolean numeric = tag != null && tag.contains(KEY, Tag.TAG_ANY_NUMERIC);
        if (!show) {
            int current = numeric ? tag.getInt(KEY) : 0;
            stack.getOrCreateTag().putInt(KEY, current | bit);
        } else if (numeric) {
            int cleared = tag.getInt(KEY) & ~bit;
            if (cleared == 0) {
                tag.remove(KEY);
            } else {
                tag.putInt(KEY, cleared);
            }
        }
    }
}
