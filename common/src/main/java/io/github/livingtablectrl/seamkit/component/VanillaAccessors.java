package io.github.livingtablectrl.seamkit.component;

import com.mojang.serialization.DataResult;
import io.github.livingtablectrl.seamkit.SeamKit;
import io.github.livingtablectrl.seamkit.component.vanilla.DyedItemColor;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemLore;
import io.github.livingtablectrl.seamkit.component.vanilla.MapId;
import io.github.livingtablectrl.seamkit.component.vanilla.Unbreakable;
import io.github.livingtablectrl.seamkit.platform.Services;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;

/**
 * The accessors behind {@link DataComponents}, each a view onto vanilla 1.20.1's own NBT for that data. Reads never
 * change the stack. Writes follow vanilla's setters. A removal also removes a {@code display} compound or a tag it
 * emptied, so stacks keep stacking.
 */
final class VanillaAccessors {
    private static final String DISPLAY = "display";
    private static final String NAME = "Name";
    private static final String LORE = "Lore";
    private static final String COLOR = "color";
    private static final String UNBREAKABLE = "Unbreakable";
    private static final String MAP = "map";
    private static final String DAMAGE = "Damage";
    private static final String ENCHANTMENTS = "Enchantments";
    /** What happens to an unreadable name or lore: the reads, then what set and remove do to it. */
    static final String UNREADABLE_TEXT = "treating it as absent; set replaces it and remove deletes it";
    /** What happens to a non-compound display: set replaces it with a compound; remove leaves it. */
    private static final String UNREADABLE_DISPLAY = "treating it as absent; set replaces it and remove leaves it";
    /**
     * What happens to a lore line or book page that is not valid JSON text: set replaces it, remove deletes it
     * ({@code remove} of the lore or of the written book content drops the line or page with the rest), and writing
     * the read value back saves the full text as JSON.
     */
    static final String TEXT_AS_PLAIN = "reading it as plain text; set replaces it, remove deletes it, and writing "
            + "the read value back saves the full text as JSON";

    private VanillaAccessors() {}

    /**
     * {@code display.Name}, a JSON string. Read here, never through {@code getHoverName}, which deletes bad data; an
     * unreadable name reads as absent. Removed here too, not through {@code resetHoverName}, which drops an emptied
     * tag without {@code setTag(null)} and so loses a damageable item's {@code Damage:0}.
     */
    static VanillaAccessor<Component> customName(ResourceLocation id) {
        return new VanillaAccessor<>() {
            @Override
            public Component get(ItemStack stack) {
                CompoundTag display = display(stack, id);
                if (display == null || !display.contains(NAME)) {
                    return null;
                }
                Tag name = display.get(NAME);
                if (!(name instanceof StringTag)) {
                    warnUnreadable(id, "display.Name is not a string", UNREADABLE_TEXT);
                    return null;
                }
                return parseText(id, name.getAsString(), UNREADABLE_TEXT);
            }

            @Override
            public void set(ItemStack stack, Component value) {
                stack.setHoverName(value);
            }

            @Override
            public void remove(ItemStack stack) {
                removeFromDisplay(stack, NAME);
            }
        };
    }

    /**
     * {@code display.Lore}, a list of JSON strings. Absent lore reads as {@link ItemLore#EMPTY}, and writing it
     * removes the list. A line that is not valid JSON text (or is JSON {@code null}) reads as that raw string in plain
     * text, as 1.20.5's upgrade turns it; a {@code Lore} that is not a list of strings reads as empty. No line limit
     * on writes, as in vanilla.
     */
    static VanillaAccessor<ItemLore> lore(ResourceLocation id) {
        return new VanillaAccessor<>() {
            @Override
            public ItemLore get(ItemStack stack) {
                CompoundTag display = display(stack, id);
                if (display == null || !display.contains(LORE)) {
                    return ItemLore.EMPTY;
                }
                if (!(display.get(LORE) instanceof ListTag list)
                        || !list.isEmpty() && list.getElementType() != Tag.TAG_STRING) {
                    warnUnreadable(id, "display.Lore is not a list of strings", UNREADABLE_TEXT);
                    return ItemLore.EMPTY;
                }
                List<Component> lines = new ArrayList<>(list.size());
                for (int i = 0; i < list.size(); i++) {
                    String raw = list.getString(i);
                    Component line = parseText(id, raw, TEXT_AS_PLAIN);
                    lines.add(line != null ? line : Component.literal(raw));
                }
                return new ItemLore(lines);
            }

            @Override
            public void set(ItemStack stack, ItemLore value) {
                if (value.lines().isEmpty()) {
                    remove(stack);
                    return;
                }
                ListTag list = new ListTag();
                for (Component line : value.lines()) {
                    list.add(StringTag.valueOf(Component.Serializer.toJson(line)));
                }
                stack.getOrCreateTagElement(DISPLAY).put(LORE, list);
            }

            @Override
            public void remove(ItemStack stack) {
                removeFromDisplay(stack, LORE);
            }
        };
    }

    /** {@code display.color}, with the tooltip setting in {@code HideFlags} bit 64. */
    static VanillaAccessor<DyedItemColor> dyedColor(ResourceLocation id) {
        return new VanillaAccessor<>() {
            @Override
            public DyedItemColor get(ItemStack stack) {
                CompoundTag display = display(stack, id);
                if (display == null || !display.contains(COLOR, Tag.TAG_ANY_NUMERIC)) {
                    return null;
                }
                return new DyedItemColor(display.getInt(COLOR), !HideFlags.isHidden(stack, HideFlags.DYE));
            }

            @Override
            public void set(ItemStack stack, DyedItemColor value) {
                stack.getOrCreateTagElement(DISPLAY).putInt(COLOR, value.rgb());
                HideFlags.setShown(stack, HideFlags.DYE, value.showInTooltip());
            }

            @Override
            public void remove(ItemStack stack) {
                HideFlags.setShown(stack, HideFlags.DYE, true);
                removeFromDisplay(stack, COLOR);
            }
        };
    }

    /**
     * {@code Damage}. Present on damageable items (reading 0 when the tag lacks it, as 1.21 items always carry it)
     * and wherever the tag holds a number. Writes go through {@code setDamageValue}, so a 0 stays written.
     */
    static VanillaAccessor<Integer> damage() {
        return new VanillaAccessor<>() {
            @Override
            public Integer get(ItemStack stack) {
                CompoundTag tag = stack.getTag();
                boolean stored = tag != null && tag.contains(DAMAGE, Tag.TAG_ANY_NUMERIC);
                return stored || stack.getMaxDamage() > 0 ? stack.getDamageValue() : null;
            }

            @Override
            public void set(ItemStack stack, Integer value) {
                stack.setDamageValue(value);
            }

            @Override
            public void remove(ItemStack stack) {
                CompoundTag tag = stack.getTag();
                if (tag != null) {
                    tag.remove(DAMAGE);
                    cleanUpTag(stack);
                }
            }
        };
    }

    /** {@code Unbreakable:1b}, with the tooltip setting in {@code HideFlags} bit 4. */
    static VanillaAccessor<Unbreakable> unbreakable() {
        return new VanillaAccessor<>() {
            @Override
            public Unbreakable get(ItemStack stack) {
                CompoundTag tag = stack.getTag();
                if (tag == null || !tag.getBoolean(UNBREAKABLE)) {
                    return null;
                }
                return new Unbreakable(!HideFlags.isHidden(stack, HideFlags.UNBREAKABLE));
            }

            @Override
            public void set(ItemStack stack, Unbreakable value) {
                stack.getOrCreateTag().putBoolean(UNBREAKABLE, true);
                HideFlags.setShown(stack, HideFlags.UNBREAKABLE, value.showInTooltip());
            }

            @Override
            public void remove(ItemStack stack) {
                CompoundTag tag = stack.getTag();
                if (tag != null) {
                    HideFlags.setShown(stack, HideFlags.UNBREAKABLE, true);
                    tag.remove(UNBREAKABLE);
                    cleanUpTag(stack);
                }
            }
        };
    }

    /** The int {@code map}. */
    static VanillaAccessor<MapId> mapId() {
        return new VanillaAccessor<>() {
            @Override
            public MapId get(ItemStack stack) {
                CompoundTag tag = stack.getTag();
                return tag != null && tag.contains(MAP, Tag.TAG_ANY_NUMERIC) ? new MapId(tag.getInt(MAP)) : null;
            }

            @Override
            public void set(ItemStack stack, MapId value) {
                stack.getOrCreateTag().putInt(MAP, value.id());
            }

            @Override
            public void remove(ItemStack stack) {
                CompoundTag tag = stack.getTag();
                if (tag != null) {
                    tag.remove(MAP);
                    cleanUpTag(stack);
                }
            }
        };
    }

    /** {@code getMaxDamage()}, present only when positive. Forge's per-stack override is honoured. */
    static VanillaAccessor<Integer> maxDamage() {
        return readOnly(stack -> stack.getMaxDamage() > 0 ? stack.getMaxDamage() : null);
    }

    /** {@code getMaxStackSize()}. Forge's per-stack override is honoured. */
    static VanillaAccessor<Integer> maxStackSize() {
        return readOnly(ItemStack::getMaxStackSize);
    }

    /**
     * The base rarity, as 1.21's component (1.21 adds the enchantment bump only in {@code getRarity()}): for an
     * enchanted stack, the item's rarity for a copy without {@code Enchantments}.
     */
    static VanillaAccessor<Rarity> rarity() {
        return readOnly(stack -> {
            if (!stack.isEnchanted()) {
                return stack.getItem().getRarity(stack);
            }
            ItemStack unenchanted = stack.copy();
            unenchanted.removeTagKey(ENCHANTMENTS);
            return unenchanted.getItem().getRarity(unenchanted);
        });
    }

    /** The loader's stack-aware food properties; null for items that are not food. */
    static VanillaAccessor<FoodProperties> food() {
        return readOnly(stack -> Services.PLATFORM.foodProperties(stack));
    }

    private static <T> VanillaAccessor<T> readOnly(Function<ItemStack, T> getter) {
        return new VanillaAccessor<>() {
            @Override
            public T get(ItemStack stack) {
                return getter.apply(stack);
            }

            @Override
            public void set(ItemStack stack, T value) {
                throw new UnsupportedOperationException("read-only on 1.20.1");
            }

            @Override
            public void remove(ItemStack stack) {
                throw new UnsupportedOperationException("read-only on 1.20.1");
            }
        };
    }

    /** The {@code display} compound, or null. A non-compound {@code display} reads as absent and is warned about. */
    @Nullable
    private static CompoundTag display(ItemStack stack, ResourceLocation id) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(DISPLAY)) {
            return null;
        }
        if (tag.get(DISPLAY) instanceof CompoundTag display) {
            return display;
        }
        warnUnreadable(id, "display is not a compound", UNREADABLE_DISPLAY);
        return null;
    }

    /**
     * A JSON text component, or null (warned once per id) when the string is not exactly one strict JSON value, or is
     * empty or JSON null. Vanilla's {@code Component.Serializer.fromJson(String)} stops after the first value, so
     * {@code 2 cups flour} would read as {@code 2} and a write-back would save the cut; here it is unreadable. The
     * parse is {@link VanillaCodecs#parseText}, shared with the codecs.
     *
     * @param outcome what the caller does instead, for the warning
     */
    @Nullable
    static Component parseText(ResourceLocation id, String json, String outcome) {
        DataResult<Component> text = VanillaCodecs.parseText(json);
        text.error().ifPresent(error -> warnUnreadable(id, error.message(), outcome));
        return text.result().orElse(null);
    }

    /**
     * Logs one WARN per component id about data that could not be read.
     *
     * @param outcome exactly what reads, set and remove do with that data, for example {@link #UNREADABLE_TEXT}
     *     or "keeping them on this write"
     */
    static void warnUnreadable(ResourceLocation id, String why, String outcome) {
        if (ComponentRegistry.markDecodeWarned(id)) {
            SeamKit.LOGGER.warn("Could not read vanilla data component {} ({}); {}", id, why, outcome);
        }
    }

    private static void removeFromDisplay(ItemStack stack, String key) {
        CompoundTag tag = stack.getTag();
        if (tag == null) {
            return;
        }
        if (tag.get(DISPLAY) instanceof CompoundTag display) {
            display.remove(key);
            if (display.isEmpty()) {
                tag.remove(DISPLAY);
            }
        }
        cleanUpTag(stack);
    }

    /** Removes an emptied tag through {@code setTag(null)}, which puts {@code Damage:0} back on damageable items. */
    static void cleanUpTag(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag != null && tag.isEmpty()) {
            stack.setTag(null);
        }
    }
}
