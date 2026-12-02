package io.github.livingtablectrl.seamkit.component.vanilla;

import com.google.common.collect.Iterables;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.SeamCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import net.minecraft.core.NonNullList;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.item.ItemStack;

/**
 * The items of a container item, such as a shulker box, the 1.20.1 stand-in for 1.21's
 * {@code ItemContainerContents}. On 1.20.1 they are the item tag's {@code BlockEntityTag.Items}, a list of
 * {@code {Slot: byte, id, Count, tag}} entries for the non-empty slots.
 *
 * <p>An instance holds at most {@link #MAX_SIZE} slots and never ends in an empty slot when built with
 * {@link #fromItems}. Its stacks are copied in and out, except through {@link #nonEmptyItems()}, which shows them
 * directly, as in 1.21: do not change them.
 */
public final class ItemContainerContents {
    /** The most slots a value may hold, as 1.21. */
    public static final int MAX_SIZE = 256;

    /** No items. */
    public static final ItemContainerContents EMPTY = new ItemContainerContents(NonNullList.create());

    /**
     * A list of at most {@link #MAX_SIZE} {@code {slot: 0..255, item: <stack>}} entries for the non-empty slots,
     * 1.21's shape. The item uses 1.20.1's {@code ItemStack.CODEC} ({@code {id, Count, tag}}), where 1.21's is
     * {@code {id, count, components}}. A slot given twice keeps the later entry.
     */
    public static final Codec<ItemContainerContents> CODEC = ValueCodecs.sizeLimitedList(Slot.CODEC, MAX_SIZE)
            .xmap(ItemContainerContents::fromSlots, ItemContainerContents::asSlots);

    /**
     * Every slot, empty ones included, as {@code SeamCodecs.OPTIONAL_ITEM_STACK}, at most {@link #MAX_SIZE}, as 1.21.
     * The item tags are carried as they are, so a list of ints stays a list.
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, ItemContainerContents> STREAM_CODEC =
            SeamCodecs.OPTIONAL_ITEM_STACK.apply(ByteBufCodecs.list(MAX_SIZE))
                    .map(ItemContainerContents::ofOwned, contents -> contents.items);

    private final NonNullList<ItemStack> items;

    private ItemContainerContents(NonNullList<ItemStack> items) {
        if (items.size() > MAX_SIZE) {
            throw new IllegalArgumentException("Got " + items.size() + " items, but at most " + MAX_SIZE
                    + " are allowed");
        }
        this.items = items;
    }

    /** Wraps decoded stacks without copying them. */
    private static ItemContainerContents ofOwned(List<ItemStack> stacks) {
        NonNullList<ItemStack> list = NonNullList.withSize(stacks.size(), ItemStack.EMPTY);
        for (int i = 0; i < stacks.size(); i++) {
            list.set(i, stacks.get(i));
        }
        return new ItemContainerContents(list);
    }

    /**
     * Copies a list of slots, dropping empty slots at the end.
     *
     * @param items the slots; the stacks are copied
     * @return the contents, or {@link #EMPTY} when every slot is empty
     * @throws IllegalArgumentException if more than {@link #MAX_SIZE} slots remain
     */
    public static ItemContainerContents fromItems(List<ItemStack> items) {
        int last = items.size() - 1;
        while (last >= 0 && items.get(last).isEmpty()) {
            last--;
        }
        if (last < 0) {
            return EMPTY;
        }
        if (last + 1 > MAX_SIZE) {
            throw new IllegalArgumentException("Got " + (last + 1) + " items, but at most " + MAX_SIZE
                    + " are allowed");
        }
        NonNullList<ItemStack> copy = NonNullList.withSize(last + 1, ItemStack.EMPTY);
        for (int i = 0; i <= last; i++) {
            copy.set(i, items.get(i).copy());
        }
        return new ItemContainerContents(copy);
    }

    private static ItemContainerContents fromSlots(List<Slot> slots) {
        int size = 0;
        for (Slot slot : slots) {
            size = Math.max(size, slot.index() + 1);
        }
        if (size == 0) {
            return EMPTY;
        }
        NonNullList<ItemStack> list = NonNullList.withSize(size, ItemStack.EMPTY);
        for (Slot slot : slots) {
            list.set(slot.index(), slot.item());
        }
        return new ItemContainerContents(list);
    }

    private List<Slot> asSlots() {
        List<Slot> slots = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            if (!items.get(i).isEmpty()) {
                slots.add(new Slot(i, items.get(i)));
            }
        }
        return slots;
    }

    /**
     * Copies the slots into a container list; slots past these contents are emptied.
     *
     * @param list the list to fill, all of it
     */
    public void copyInto(NonNullList<ItemStack> list) {
        for (int i = 0; i < list.size(); i++) {
            list.set(i, i < items.size() ? items.get(i).copy() : ItemStack.EMPTY);
        }
    }

    /**
     * A copy of the first slot.
     *
     * @return the copy, or an empty stack
     */
    public ItemStack copyOne() {
        return items.isEmpty() ? ItemStack.EMPTY : items.get(0).copy();
    }

    /**
     * Copies of every slot, empty ones included.
     *
     * @return the copies in slot order
     */
    public Stream<ItemStack> stream() {
        return items.stream().map(ItemStack::copy);
    }

    /**
     * Copies of the non-empty slots.
     *
     * @return the copies in slot order
     */
    public Stream<ItemStack> nonEmptyStream() {
        return items.stream().filter(stack -> !stack.isEmpty()).map(ItemStack::copy);
    }

    /**
     * The non-empty stacks themselves, not copies, as in 1.21. Do not change them.
     *
     * @return a view in slot order
     */
    public Iterable<ItemStack> nonEmptyItems() {
        return Iterables.filter(items, stack -> !stack.isEmpty());
    }

    /**
     * Copies of the non-empty stacks.
     *
     * @return the copies in slot order, made as they are iterated
     */
    public Iterable<ItemStack> nonEmptyItemsCopy() {
        return Iterables.transform(nonEmptyItems(), ItemStack::copy);
    }

    /**
     * Equal when both hold the same number of slots and each pair of stacks has the same item, count and tag.
     *
     * @param other the other object
     * @return true if equal
     */
    @Override
    public boolean equals(Object other) {
        if (other == this) {
            return true;
        }
        if (!(other instanceof ItemContainerContents that) || items.size() != that.items.size()) {
            return false;
        }
        for (int i = 0; i < items.size(); i++) {
            if (!ItemStack.matches(items.get(i), that.items.get(i))) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        int hash = 0;
        for (ItemStack stack : items) {
            int stackHash = stack.isEmpty()
                    ? 0
                    : (31 * stack.getItem().hashCode() + stack.getCount()) * 31 + Objects.hashCode(stack.getTag());
            hash = 31 * hash + stackHash;
        }
        return hash;
    }

    @Override
    public String toString() {
        return "ItemContainerContents" + items;
    }

    /** One non-empty slot in {@link #CODEC}. */
    private record Slot(int index, ItemStack item) {
        static final Codec<Slot> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        ExtraCodecs.intRange(0, MAX_SIZE - 1).fieldOf("slot").forGetter(Slot::index),
                        ItemStack.CODEC.fieldOf("item").forGetter(Slot::item))
                .apply(instance, Slot::new));
    }
}
