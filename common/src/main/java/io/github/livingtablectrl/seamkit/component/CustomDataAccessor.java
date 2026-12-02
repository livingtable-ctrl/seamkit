package io.github.livingtablectrl.seamkit.component;

import io.github.livingtablectrl.seamkit.component.vanilla.CustomData;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MobBucketItem;
import net.minecraft.world.item.SuspiciousStewItem;

/**
 * {@code minecraft:custom_data} on 1.20.1: the item tag minus its owned keys. Owned keys are the kit's own compound
 * and every vanilla 1.20.1 item-tag key that 1.20.5's item componentization moves out of custom data. They are never
 * shown, written or deleted through this component.
 *
 * <p>Other mods' NBT shares the tag, so a plain write ({@link #set}) only adds or overwrites keys. Only a
 * read-modify-write ({@link #replace}) deletes, and only keys the function was shown and dropped.
 */
final class CustomDataAccessor implements VanillaAccessor<CustomData> {
    /** Owned on every item. Each name was checked against the vanilla 1.20.1 sources. */
    static final Set<String> GLOBAL_OWNED_KEYS = Set.of(
            "seamkit:components",
            // ItemStack
            "display", "Damage", "RepairCost", "Unbreakable", "CanDestroy", "CanPlaceOn", "HideFlags",
            "Enchantments", "AttributeModifiers",
            // EnchantedBookItem, client ItemProperties, BlockItem, spawn eggs and hanging entities, PotionUtils
            "StoredEnchantments", "CustomModelData", "BlockEntityTag", "BlockStateTag", "EntityTag",
            "Potion", "CustomPotionColor", "CustomPotionEffects",
            // ArmorTrim, written and writable books
            "Trim", "pages", "filtered_pages", "title", "filtered_title", "author", "generation", "resolved",
            // MapItem, MapItemSavedData, CrossbowItem, CompassItem
            "map", "map_scale_direction", "map_to_lock", "Decorations", "Charged", "ChargedProjectiles",
            "LodestoneDimension", "LodestonePos", "LodestoneTracked",
            // fireworks, KnowledgeBookItem, DebugStickItem, InstrumentItem, PlayerHeadItem, MobBucketItem
            "Fireworks", "Explosion", "Recipes", "DebugProperty", "instrument", "SkullOwner", "BucketVariantTag",
            // CreativeModeInventoryScreen's hotbar slot marker (1.21: minecraft:creative_slot_lock)
            "CustomCreativeLock");

    /** Owned on bundles: their contents. */
    static final Set<String> BUNDLE_OWNED_KEYS = Set.of("Items");

    /** Owned on suspicious stew: its effects. */
    static final Set<String> STEW_OWNED_KEYS = Set.of("Effects");

    /** Owned on mob buckets: what {@code Bucketable} and the bucketed mobs save into the bucket. */
    static final Set<String> MOB_BUCKET_OWNED_KEYS = Set.of(
            "NoAI", "Silent", "NoGravity", "Glowing", "Invulnerable", "Health", "Age", "Variant", "HuntingCooldown");

    private static final String REMOVAL_REFUSAL = "minecraft:custom_data cannot be removed or set to null on 1.20.1: "
            + "other mods' NBT shares the item tag. Delete keys with CustomData.update instead.";

    @Override
    @Nullable
    public CustomData get(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null) {
            return null;
        }
        Item item = stack.getItem();
        CompoundTag visible = new CompoundTag();
        for (String key : tag.getAllKeys()) {
            if (!isOwned(item, key)) {
                visible.put(key, tag.get(key));
            }
        }
        // CustomData.of copies, so the stack's own tags are never shared.
        return visible.isEmpty() ? null : CustomData.of(visible);
    }

    @Override
    public void set(ItemStack stack, CustomData value) {
        CompoundTag after = value.copyTag();
        requireNoOwnedKeys(stack.getItem(), after);
        write(stack, after);
    }

    @Override
    public void replace(ItemStack stack, @Nullable CustomData before, CustomData value) {
        Item item = stack.getItem();
        CompoundTag after = value.copyTag();
        requireNoOwnedKeys(item, after);
        write(stack, after);
        CompoundTag tag = stack.getTag();
        if (before == null || tag == null) {
            return;
        }
        for (String key : before.copyTag().getAllKeys()) {
            if (!after.contains(key) && !isOwned(item, key)) {
                tag.remove(key);
            }
        }
        VanillaAccessors.cleanUpTag(stack);
    }

    @Override
    public void remove(ItemStack stack) {
        throw new UnsupportedOperationException(REMOVAL_REFUSAL);
    }

    @Override
    public String removalRefusal() {
        return REMOVAL_REFUSAL;
    }

    /** Whether the key belongs to vanilla or the kit on this item, and so is not custom data. */
    static boolean isOwned(Item item, String key) {
        return GLOBAL_OWNED_KEYS.contains(key)
                || item instanceof BundleItem && BUNDLE_OWNED_KEYS.contains(key)
                || item instanceof SuspiciousStewItem && STEW_OWNED_KEYS.contains(key)
                || item instanceof MobBucketItem && MOB_BUCKET_OWNED_KEYS.contains(key);
    }

    private static void requireNoOwnedKeys(Item item, CompoundTag value) {
        for (String key : value.getAllKeys()) {
            if (isOwned(item, key)) {
                throw new IllegalArgumentException("Custom data may not hold '" + key + "' on " + item
                        + ": that key is owned by vanilla or Seam Kit data; write it through its own component");
            }
        }
    }

    /** Adds or overwrites every key of {@code after}; the tag is created only when there is something to write. */
    private static void write(ItemStack stack, CompoundTag after) {
        if (after.isEmpty()) {
            return;
        }
        CompoundTag tag = stack.getOrCreateTag();
        for (String key : after.getAllKeys()) {
            tag.put(key, after.get(key));
        }
    }
}
