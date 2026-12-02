package io.github.livingtablectrl.seamkit.component;

import io.github.livingtablectrl.seamkit.component.vanilla.ItemEnchantments;
import it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;

/**
 * {@code minecraft:enchantments} and {@code minecraft:stored_enchantments} on 1.20.1: a list of
 * {@code {id: "<namespace:path>", lvl: <short>}} entries (the format {@code EnchantmentHelper.storeEnchantment}
 * writes) under {@code Enchantments} or {@code StoredEnchantments}, with the tooltip setting in a {@code HideFlags}
 * bit. The list is written here directly, never through {@code EnchantmentHelper.setEnchantments}, which writes an
 * enchanted book's enchantments to {@code StoredEnchantments} instead.
 *
 * <p>Reads clamp levels to 0 to 255 and keep the first entry of a duplicated id, as vanilla's level lookup does.
 * Entries the kit cannot read (an id that is not a registered enchantment, perhaps from a removed mod, or a malformed
 * entry) are not in the value but are never deleted: writes keep them, in their original order, before the written
 * entries, with one WARN per component id. An {@code Enchantments} or {@code StoredEnchantments} tag that is not a
 * list of compounds reads as absent (with one WARN per component id), is replaced by {@code set} as vanilla's setters
 * do, and is left alone by {@code remove}.
 *
 * <p>Only registry holders ({@code Holder.Reference}) of registered enchantments can be written; any other holder,
 * a direct holder of a registered enchantment included, throws {@link IllegalArgumentException} and writes nothing.
 */
final class EnchantmentListAccessor implements VanillaAccessor<ItemEnchantments> {
    private static final String ID = "id";
    private static final String LEVEL = "lvl";

    private final ResourceLocation id;
    private final String key;
    private final int hideBit;
    private final Predicate<ItemStack> hasDefault;

    private EnchantmentListAccessor(ResourceLocation id, String key, int hideBit, Predicate<ItemStack> hasDefault) {
        this.id = id;
        this.key = key;
        this.hideBit = hideBit;
        this.hasDefault = hasDefault;
    }

    /** {@code Enchantments} and {@code HideFlags} bit 1; absent reads as empty on every item, as in 1.21. */
    static EnchantmentListAccessor enchantments(ResourceLocation id) {
        return new EnchantmentListAccessor(id, "Enchantments", HideFlags.ENCHANTMENTS, stack -> true);
    }

    /** {@code StoredEnchantments} and {@code HideFlags} bit 32; absent reads as empty on enchanted books only. */
    static EnchantmentListAccessor storedEnchantments(ResourceLocation id) {
        return new EnchantmentListAccessor(id, "StoredEnchantments", HideFlags.ADDITIONAL,
                stack -> stack.is(Items.ENCHANTED_BOOK));
    }

    @Override
    @Nullable
    public ItemEnchantments get(ItemStack stack) {
        boolean shown = !HideFlags.isHidden(stack, hideBit);
        ListTag list = readableList(stack);
        if (list == null) {
            return hasDefault.test(stack) ? ItemEnchantments.EMPTY.withTooltip(shown) : null;
        }
        Object2IntLinkedOpenHashMap<Holder<Enchantment>> levels = new Object2IntLinkedOpenHashMap<>();
        boolean unreadable = false;
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            Holder<Enchantment> enchantment = enchantmentOf(entry);
            if (enchantment == null) {
                unreadable = true;
            } else if (!levels.containsKey(enchantment)) {
                levels.put(enchantment, Mth.clamp(entry.getInt(LEVEL), 0, 255));
            }
        }
        if (unreadable) {
            VanillaAccessors.warnUnreadable(id, key + " holds entries with an unknown enchantment id or a malformed "
                    + "shape", "reading the other entries; writes keep those entries");
        }
        return new ItemEnchantments(levels, shown);
    }

    @Override
    public void set(ItemStack stack, ItemEnchantments value) {
        List<CompoundTag> written = new ArrayList<>(value.size());
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : value.entrySet()) {
            Holder<Enchantment> holder = entry.getKey();
            ResourceLocation enchantmentId = holder instanceof Holder.Reference<Enchantment> reference
                    && reference.isBound() ? BuiltInRegistries.ENCHANTMENT.getKey(reference.value()) : null;
            if (enchantmentId == null) {
                throw new IllegalArgumentException("Cannot write " + id + ": " + holder
                        + " is not a holder from the enchantment registry");
            }
            CompoundTag tag = new CompoundTag();
            tag.putString(ID, enchantmentId.toString());
            tag.putShort(LEVEL, (short) entry.getIntValue());
            written.add(tag);
        }
        writeList(stack, written);
        HideFlags.setShown(stack, hideBit, value.showInTooltip());
        VanillaAccessors.cleanUpTag(stack);
    }

    @Override
    public void remove(ItemStack stack) {
        // A wrong-typed tag is left alone; a list keeps only its unreadable entries.
        if (readableList(stack) != null) {
            writeList(stack, List.of());
        }
        HideFlags.setShown(stack, hideBit, true);
        VanillaAccessors.cleanUpTag(stack);
    }

    /**
     * The list, or null when absent or not a list of compounds (warned once). An empty list of any element type
     * counts as an empty list of compounds.
     */
    @Nullable
    private ListTag readableList(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        Tag raw = tag == null ? null : tag.get(key);
        if (raw == null) {
            return null;
        }
        if (raw instanceof ListTag list && (list.isEmpty() || list.getElementType() == Tag.TAG_COMPOUND)) {
            return list;
        }
        VanillaAccessors.warnUnreadable(id, key + " is not a list of compounds",
                "treating it as absent; set replaces it and remove leaves it");
        return null;
    }

    /**
     * Writes the kept unreadable entries (warned once), then the given ones; removes the key when there are none. A
     * wrong-typed tag has no entries to keep and is replaced.
     */
    private void writeList(ItemStack stack, List<CompoundTag> written) {
        ListTag list = new ListTag();
        ListTag existing = readableList(stack);
        if (existing != null) {
            for (int i = 0; i < existing.size(); i++) {
                CompoundTag entry = existing.getCompound(i);
                if (enchantmentOf(entry) == null) {
                    list.add(entry.copy());
                }
            }
        }
        if (!list.isEmpty()) {
            VanillaAccessors.warnUnreadable(id, key + " holds entries with an unknown enchantment id or a malformed "
                    + "shape", "keeping them on this write");
        }
        list.addAll(written);
        CompoundTag tag = stack.getTag();
        if (!list.isEmpty()) {
            stack.getOrCreateTag().put(key, list);
        } else if (tag != null) {
            tag.remove(key);
        }
    }

    /**
     * The registered enchantment an entry names, or null when the entry is unreadable: an id that is not a string,
     * does not parse, or is not registered, or a level that is present but not a number.
     */
    @Nullable
    private static Holder<Enchantment> enchantmentOf(CompoundTag entry) {
        if (!(entry.get(ID) instanceof StringTag idTag)
                || entry.contains(LEVEL) && !entry.contains(LEVEL, Tag.TAG_ANY_NUMERIC)) {
            return null;
        }
        ResourceLocation enchantmentId = ResourceLocation.tryParse(idTag.getAsString());
        if (enchantmentId == null) {
            return null;
        }
        Enchantment enchantment = BuiltInRegistries.ENCHANTMENT.get(enchantmentId);
        return enchantment == null ? null : BuiltInRegistries.ENCHANTMENT.wrapAsHolder(enchantment);
    }
}
