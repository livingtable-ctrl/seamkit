package io.github.livingtablectrl.seamkit.component;

import io.github.livingtablectrl.seamkit.component.vanilla.ItemContainerContents;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ShulkerBoxBlock;

/**
 * {@code minecraft:container} on 1.20.1: {@code BlockEntityTag.Items}, a list of {@code {Slot: <byte>, ...stack}}
 * entries for the non-empty slots in slot order, the format {@code ContainerHelper.saveAllItems} writes. Reads take
 * the slot as {@code Slot & 255} and keep the last entry of a duplicated slot, as {@code ContainerHelper.loadAllItems}
 * does; the value runs to the highest readable slot.
 *
 * <p>An entry that loads as an empty stack (an unknown item id, perhaps from a removed mod) is not in the value but
 * is never deleted: writes keep it in place unless the new value puts an item in its slot, with one WARN per
 * component id. Other {@code BlockEntityTag} keys ({@code Lock}, {@code CustomName}, {@code LootTable} and so on)
 * are kept. A {@code BlockEntityTag} that is not a compound, or an {@code Items} that is not a list of compounds,
 * reads as absent (with one WARN per component id), is replaced by a {@code set} that writes items, as vanilla's
 * setters do, and is left alone by {@code remove}. A {@code set} of an empty value removes wrong-typed storage of
 * either shape, as vanilla's {@code BlockItem.setBlockEntityData} does with empty data.
 */
final class ContainerAccessor implements VanillaAccessor<ItemContainerContents> {
    private static final String BLOCK_ENTITY_TAG = "BlockEntityTag";
    private static final String ITEMS = "Items";
    private static final String SLOT = "Slot";

    private final ResourceLocation id;

    ContainerAccessor(ResourceLocation id) {
        this.id = id;
    }

    @Override
    @Nullable
    public ItemContainerContents get(ItemStack stack) {
        ListTag items = readableItems(stack);
        if (items == null) {
            return Block.byItem(stack.getItem()) instanceof ShulkerBoxBlock ? ItemContainerContents.EMPTY : null;
        }
        TreeMap<Integer, ItemStack> slots = new TreeMap<>();
        boolean unreadable = false;
        for (int i = 0; i < items.size(); i++) {
            CompoundTag entry = items.getCompound(i);
            ItemStack loaded = ItemStack.of(entry);
            if (loaded.isEmpty()) {
                unreadable = true;
            } else {
                slots.put(slotOf(entry), loaded);
            }
        }
        if (unreadable) {
            VanillaAccessors.warnUnreadable(id, "BlockEntityTag.Items holds entries that load as empty stacks",
                    "reading the other entries; writes keep those entries");
        }
        if (slots.isEmpty()) {
            return ItemContainerContents.EMPTY;
        }
        List<ItemStack> list = new ArrayList<>();
        for (int i = 0; i <= slots.lastKey(); i++) {
            list.add(slots.getOrDefault(i, ItemStack.EMPTY));
        }
        return ItemContainerContents.fromItems(list);
    }

    @Override
    public void set(ItemStack stack, ItemContainerContents value) {
        List<ItemStack> slots = value.stream().toList();
        // Kept unreadable entries and new entries, merged by slot; a stable sort keeps the kept entries' order.
        List<CompoundTag> merged = new ArrayList<>();
        ListTag existing = readableItems(stack);
        if (existing != null) {
            for (int i = 0; i < existing.size(); i++) {
                CompoundTag entry = existing.getCompound(i);
                int slot = slotOf(entry);
                boolean filled = slot < slots.size() && !slots.get(slot).isEmpty();
                if (!filled && ItemStack.of(entry).isEmpty()) {
                    merged.add(entry.copy());
                }
            }
        }
        if (!merged.isEmpty()) {
            VanillaAccessors.warnUnreadable(id, "BlockEntityTag.Items holds entries that load as empty stacks",
                    "keeping them on this write");
        }
        for (int i = 0; i < slots.size(); i++) {
            if (!slots.get(i).isEmpty()) {
                CompoundTag entry = new CompoundTag();
                entry.putByte(SLOT, (byte) i);
                slots.get(i).save(entry);
                merged.add(entry);
            }
        }
        merged.sort((a, b) -> Integer.compare(slotOf(a), slotOf(b)));
        write(stack, merged);
    }

    @Override
    public void remove(ItemStack stack) {
        // A wrong-typed tag is left alone; a list keeps only its unreadable entries.
        if (readableItems(stack) != null) {
            set(stack, ItemContainerContents.EMPTY);
        }
    }

    private static int slotOf(CompoundTag entry) {
        return entry.getByte(SLOT) & 255;
    }

    /** {@code BlockEntityTag.Items}, or null when absent or wrong-typed (warned once). */
    @Nullable
    private ListTag readableItems(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        Tag blockEntity = tag == null ? null : tag.get(BLOCK_ENTITY_TAG);
        if (blockEntity == null) {
            return null;
        }
        if (!(blockEntity instanceof CompoundTag compound)) {
            VanillaAccessors.warnUnreadable(id, "BlockEntityTag is not a compound",
                    "treating it as absent; set replaces it and remove leaves it");
            return null;
        }
        Tag items = compound.get(ITEMS);
        if (items == null) {
            return null;
        }
        if (items instanceof ListTag list && (list.isEmpty() || list.getElementType() == Tag.TAG_COMPOUND)) {
            return list;
        }
        VanillaAccessors.warnUnreadable(id, "BlockEntityTag.Items is not a list of compounds",
                "treating it as absent; set replaces it and remove leaves it");
        return null;
    }

    /**
     * Writes the entries, or removes an emptied {@code Items}, then an emptied {@code BlockEntityTag}; with no entries,
     * wrong-typed storage of either shape is removed.
     */
    private static void write(ItemStack stack, List<CompoundTag> entries) {
        if (!entries.isEmpty()) {
            ListTag list = new ListTag();
            list.addAll(entries);
            stack.getOrCreateTagElement(BLOCK_ENTITY_TAG).put(ITEMS, list);
            return;
        }
        CompoundTag tag = stack.getTag();
        if (tag == null) {
            return;
        }
        Tag blockEntity = tag.get(BLOCK_ENTITY_TAG);
        if (blockEntity instanceof CompoundTag compound) {
            compound.remove(ITEMS);
            if (compound.isEmpty()) {
                tag.remove(BLOCK_ENTITY_TAG);
            }
        } else if (blockEntity != null) {
            // A non-compound BlockEntityTag holds no items; an empty set replaces it with nothing (R96).
            tag.remove(BLOCK_ENTITY_TAG);
        }
        VanillaAccessors.cleanUpTag(stack);
    }
}
