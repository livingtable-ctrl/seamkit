package io.github.livingtablectrl.seamkit.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.CodecAssertions;
import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.compat.Ids;
import io.github.livingtablectrl.seamkit.component.vanilla.CustomData;
import io.github.livingtablectrl.seamkit.component.vanilla.DyedItemColor;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemLore;
import io.github.livingtablectrl.seamkit.component.vanilla.MapId;
import io.github.livingtablectrl.seamkit.component.vanilla.Unbreakable;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.enchantment.Enchantments;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class DataComponentsSimpleTest {
    private static final String ROOT = "seamkit:components";

    /** Every global key CUSTOM_DATA must hide and never delete. Written out here, not read from the kit. */
    private static final List<String> GLOBAL_OWNED = List.of(
            ROOT, "display", "Damage", "RepairCost", "Unbreakable", "CanDestroy", "CanPlaceOn", "HideFlags",
            "Enchantments", "StoredEnchantments", "AttributeModifiers", "CustomModelData", "BlockEntityTag",
            "BlockStateTag", "EntityTag", "Potion", "CustomPotionColor", "CustomPotionEffects", "Trim", "pages",
            "filtered_pages", "title", "filtered_title", "author", "generation", "resolved", "map",
            "map_scale_direction", "map_to_lock", "Decorations", "Charged", "ChargedProjectiles",
            "LodestoneDimension", "LodestonePos", "LodestoneTracked", "Fireworks", "Explosion", "Recipes",
            "DebugProperty", "instrument", "SkullOwner", "BucketVariantTag", "CustomCreativeLock");

    private static final List<DataComponentType<?>> READ_ONLY = List.of(
            DataComponents.MAX_DAMAGE, DataComponents.MAX_STACK_SIZE, DataComponents.RARITY, DataComponents.FOOD);

    /** A registered kit type, to check that its default stream codec names its id in errors too. */
    private static final DataComponentType<Integer> KIT_INT =
            Components.register(Ids.of("seamkit_test", "vanilla_suite_int"), b -> b.persistent(Codec.INT));

    private static RegistryAccess access;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        access = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    private static StringTag json(Component component) {
        return StringTag.valueOf(Component.Serializer.toJson(component));
    }

    private static CompoundTag compound(String key, int value) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(key, value);
        return tag;
    }

    private static CompoundTag displayOf(ItemStack stack) {
        return stack.getTag().getCompound("display");
    }

    private static <T> T decode(Codec<T> codec, Tag tag) {
        return codec.parse(NbtOps.INSTANCE, tag).result().orElseThrow();
    }

    private static <T> Tag encode(Codec<T> codec, T value) {
        return codec.encodeStart(NbtOps.INSTANCE, value).result().orElseThrow();
    }

    private static <V> void encodeToBuffer(StreamCodec<RegistryFriendlyByteBuf, V> codec, V value) {
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        try {
            codec.encode(buf, value);
        } finally {
            buf.release();
        }
    }

    /** Runs the action and returns the WARN-or-worse messages the kit's logger wrote meanwhile (R99). */
    private static List<String> capturedWarnings(Runnable action) {
        List<String> messages = new ArrayList<>();
        AbstractAppender appender = new AbstractAppender("seamkit-test-capture", null, null, true,
                Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getLevel().isMoreSpecificThan(Level.WARN)) {
                    messages.add(event.getMessage().getFormattedMessage());
                }
            }
        };
        appender.start();
        Logger logger = (Logger) LogManager.getLogger("seamkit");
        logger.addAppender(appender);
        try {
            action.run();
        } finally {
            logger.removeAppender(appender);
            appender.stop();
        }
        return messages;
    }

    private static String error(DataResult<?> result) {
        assertTrue(result.result().isEmpty(), "expected an error, got " + result);
        String message = result.error().orElseThrow().message();
        assertFalse(message.isBlank(), "error message is blank");
        return message;
    }

    /** A stick holding a name, a kit compound, foo:1 and keep:2. */
    private static ItemStack stickWithFooAndOwned() {
        ItemStack stack = new ItemStack(Items.STICK);
        stack.setHoverName(Component.literal("owned"));
        stack.getTag().put(ROOT, compound("seamkit_test:x", 3));
        stack.getTag().putInt("RepairCost", 4);
        stack.getTag().putInt("foo", 1);
        stack.getTag().putInt("keep", 2);
        return stack;
    }

    private static void assertFooDeletedOthersKept(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        assertFalse(tag.contains("foo"), "foo should be deleted: " + tag);
        assertEquals(2, tag.getInt("keep"), "keep should stay: " + tag);
        assertTrue(tag.contains("display"), "display should stay: " + tag);
        assertEquals(compound("seamkit_test:x", 3), tag.getCompound(ROOT), "kit compound should stay: " + tag);
        assertEquals(4, tag.getInt("RepairCost"), "RepairCost should stay: " + tag);
    }

    @Test
    void customNameRoundTripMatchesVanilla() {
        Component name = Component.literal("Seam").withStyle(ChatFormatting.GOLD);
        ItemStack stack = new ItemStack(Items.STICK);
        ItemStack twin = new ItemStack(Items.STICK);
        assertNull(Components.set(stack, DataComponents.CUSTOM_NAME, name));
        twin.setHoverName(name);
        assertEquals(twin.getTag(), stack.getTag());
        assertEquals(name, Components.get(stack, DataComponents.CUSTOM_NAME));
        assertTrue(Components.has(stack, DataComponents.CUSTOM_NAME));
    }

    @Test
    void loreRoundTripMatchesVanilla() {
        Component one = Component.literal("one");
        Component two = Component.literal("two").withStyle(ChatFormatting.RED);
        ItemStack stack = new ItemStack(Items.STICK);
        Components.set(stack, DataComponents.LORE, new ItemLore(List.of(one, two)));

        ListTag lines = new ListTag();
        lines.add(json(one));
        lines.add(json(two));
        CompoundTag display = new CompoundTag();
        display.put("Lore", lines);
        ItemStack twin = new ItemStack(Items.STICK);
        twin.getOrCreateTag().put("display", display);

        assertEquals(twin.getTag(), stack.getTag());
        assertEquals(List.of(one, two), Components.get(stack, DataComponents.LORE).lines());
    }

    @Test
    void loreDefaultsToEmpty() {
        ItemStack fresh = new ItemStack(Items.STICK);
        assertEquals(ItemLore.EMPTY, Components.get(fresh, DataComponents.LORE));
        assertTrue(Components.has(fresh, DataComponents.LORE));
        assertNull(fresh.getTag());

        ItemStack only = new ItemStack(Items.STICK);
        Components.set(only, DataComponents.LORE, new ItemLore(List.of(Component.literal("x"))));
        Components.set(only, DataComponents.LORE, ItemLore.EMPTY);
        assertNull(only.getTag(), "lore was the only data, so the tag goes");

        ItemStack named = new ItemStack(Items.STICK);
        named.setHoverName(Component.literal("n"));
        Components.set(named, DataComponents.LORE, new ItemLore(List.of(Component.literal("x"))));
        Components.set(named, DataComponents.LORE, ItemLore.EMPTY);
        assertEquals(Set.of("Name"), displayOf(named).getAllKeys());
        assertEquals(ItemLore.EMPTY, Components.get(named, DataComponents.LORE));
    }

    @Test
    void dyedColorWritesDisplayColorAndHideFlag() {
        ItemStack boots = new ItemStack(Items.LEATHER_BOOTS);
        DyedItemColor dye = new DyedItemColor(0xFF0000, false);
        Components.set(boots, DataComponents.DYED_COLOR, dye);
        assertEquals(16711680, displayOf(boots).getInt("color"));
        assertEquals(64, boots.getTag().getInt("HideFlags"));
        assertEquals(dye, Components.get(boots, DataComponents.DYED_COLOR));
    }

    @Test
    void hideFlagsKeepsOtherBits() {
        ItemStack boots = new ItemStack(Items.LEATHER_BOOTS);
        boots.getTag().putInt("HideFlags", 65);
        Components.set(boots, DataComponents.DYED_COLOR, new DyedItemColor(0x00FF00, true));
        assertEquals(1, boots.getTag().getInt("HideFlags"));

        ItemStack plain = new ItemStack(Items.LEATHER_BOOTS);
        Components.set(plain, DataComponents.DYED_COLOR, new DyedItemColor(0x00FF00, true));
        assertFalse(plain.getTag().contains("HideFlags"), "a shown dye must not create HideFlags");

        ItemStack hiddenThenShown = new ItemStack(Items.LEATHER_BOOTS);
        Components.set(hiddenThenShown, DataComponents.DYED_COLOR, new DyedItemColor(1, false));
        Components.set(hiddenThenShown, DataComponents.DYED_COLOR, new DyedItemColor(1, true));
        assertFalse(hiddenThenShown.getTag().contains("HideFlags"), "HideFlags 0 is removed");

        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.getTag().putInt("HideFlags", 1);
        Components.set(sword, DataComponents.UNBREAKABLE, new Unbreakable(false));
        assertEquals(5, sword.getTag().getInt("HideFlags"));
        Components.remove(sword, DataComponents.UNBREAKABLE);
        assertEquals(1, sword.getTag().getInt("HideFlags"));
    }

    @Test
    void damageZeroStaysWritten() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        Components.set(sword, DataComponents.DAMAGE, 5);
        Components.set(sword, DataComponents.DAMAGE, 0);
        assertTrue(sword.getTag().contains("Damage", Tag.TAG_ANY_NUMERIC));
        assertEquals(0, sword.getTag().getInt("Damage"));
        assertEquals(0, Components.get(sword, DataComponents.DAMAGE));

        ItemStack stick = new ItemStack(Items.STICK);
        Components.set(stick, DataComponents.DAMAGE, 0);
        assertTrue(stick.getTag().contains("Damage", Tag.TAG_ANY_NUMERIC), "a written 0 stays on any item");
        assertEquals(0, Components.get(stick, DataComponents.DAMAGE));
    }

    @Test
    void damageAbsentOnNonDamageable() {
        assertNull(Components.get(new ItemStack(Items.APPLE), DataComponents.DAMAGE));
        assertFalse(Components.has(new ItemStack(Items.APPLE), DataComponents.DAMAGE));
        assertEquals(0, Components.get(new ItemStack(Items.DIAMOND_SWORD), DataComponents.DAMAGE));

        // R64: a damageable item whose tag lacks Damage still reads 0, and the read writes nothing.
        ItemStack noDamage = new ItemStack(Items.DIAMOND_SWORD);
        noDamage.getTag().remove("Damage");
        noDamage.getTag().putInt("foo", 1);
        CompoundTag before = noDamage.getTag().copy();
        assertEquals(0, Components.get(noDamage, DataComponents.DAMAGE));
        assertTrue(Components.has(noDamage, DataComponents.DAMAGE));
        assertEquals(before, noDamage.getTag());
    }

    @Test
    void unbreakableRoundTrip() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        Components.set(sword, DataComponents.UNBREAKABLE, new Unbreakable(false));
        assertEquals(1, sword.getTag().getByte("Unbreakable"));
        assertEquals(4, sword.getTag().getInt("HideFlags"));
        assertEquals(new Unbreakable(false), Components.get(sword, DataComponents.UNBREAKABLE));
        assertFalse(sword.isDamageableItem(), "vanilla must see the sword as unbreakable");

        Components.set(sword, DataComponents.UNBREAKABLE, new Unbreakable(true));
        assertFalse(sword.getTag().contains("HideFlags"));
        assertEquals(new Unbreakable(true), Components.get(sword, DataComponents.UNBREAKABLE));

        Components.set(sword, DataComponents.UNBREAKABLE, new Unbreakable(false));
        Components.remove(sword, DataComponents.UNBREAKABLE);
        assertFalse(sword.getTag().contains("Unbreakable"));
        assertFalse(sword.getTag().contains("HideFlags"));
        assertNull(Components.get(sword, DataComponents.UNBREAKABLE));
    }

    @Test
    void mapIdRoundTrip() {
        ItemStack map = new ItemStack(Items.FILLED_MAP);
        Components.set(map, DataComponents.MAP_ID, new MapId(42));
        assertEquals(42, map.getTag().getInt("map"));
        assertEquals(new MapId(42), Components.get(map, DataComponents.MAP_ID));
        assertEquals(new MapId(42), Components.remove(map, DataComponents.MAP_ID));
        assertNull(Components.get(map, DataComponents.MAP_ID));
        assertNull(map.getTag());
    }

    @Test
    void removeCleansUpEmptyTag() {
        ItemStack named = new ItemStack(Items.STICK);
        Components.set(named, DataComponents.CUSTOM_NAME, Component.literal("n"));
        Components.remove(named, DataComponents.CUSTOM_NAME);
        assertNull(named.getTag());

        ItemStack lore = new ItemStack(Items.STICK);
        Components.set(lore, DataComponents.LORE, new ItemLore(List.of(Component.literal("l"))));
        Components.remove(lore, DataComponents.LORE);
        assertNull(lore.getTag());

        ItemStack dyed = new ItemStack(Items.LEATHER_HORSE_ARMOR);
        Components.set(dyed, DataComponents.DYED_COLOR, new DyedItemColor(7, false));
        Components.remove(dyed, DataComponents.DYED_COLOR);
        assertNull(dyed.getTag());

        ItemStack unbreakable = new ItemStack(Items.STICK);
        Components.set(unbreakable, DataComponents.UNBREAKABLE, new Unbreakable(false));
        Components.remove(unbreakable, DataComponents.UNBREAKABLE);
        assertNull(unbreakable.getTag());

        ItemStack map = new ItemStack(Items.FILLED_MAP);
        Components.set(map, DataComponents.MAP_ID, new MapId(1));
        Components.remove(map, DataComponents.MAP_ID);
        assertNull(map.getTag());

        ItemStack both = new ItemStack(Items.STICK);
        Components.set(both, DataComponents.CUSTOM_NAME, Component.literal("n"));
        Components.set(both, DataComponents.LORE, new ItemLore(List.of(Component.literal("l"))));
        Components.remove(both, DataComponents.CUSTOM_NAME);
        assertEquals(Set.of("Lore"), displayOf(both).getAllKeys());

        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        Components.set(sword, DataComponents.DAMAGE, 9);
        assertEquals(9, Components.remove(sword, DataComponents.DAMAGE));
        assertEquals(0, Components.get(sword, DataComponents.DAMAGE), "1.20.1 puts Damage:0 back");

        // An emptied tag on a damageable item goes through setTag(null), which puts Damage:0 back (stacking).
        for (DataComponentType<?> type : List.of(DataComponents.CUSTOM_NAME, DataComponents.LORE)) {
            ItemStack onlyDisplay = new ItemStack(Items.DIAMOND_SWORD);
            onlyDisplay.getTag().remove("Damage");
            if (type == DataComponents.CUSTOM_NAME) {
                Components.set(onlyDisplay, DataComponents.CUSTOM_NAME, Component.literal("n"));
            } else {
                Components.set(onlyDisplay, DataComponents.LORE, new ItemLore(List.of(Component.literal("l"))));
            }
            assertEquals(Set.of("display"), onlyDisplay.getTag().getAllKeys());
            Components.remove(onlyDisplay, type);
            assertEquals(compound("Damage", 0), onlyDisplay.getTag(), type.id().toString());
            assertTrue(ItemStack.isSameItemSameTags(onlyDisplay, new ItemStack(Items.DIAMOND_SWORD)),
                    type.id() + ": the sword must stack with a fresh one");
        }

        // A null result from update removes a removable vanilla value and cleans up.
        ItemStack updatedName = new ItemStack(Items.STICK);
        Components.set(updatedName, DataComponents.CUSTOM_NAME, Component.literal("n"));
        assertEquals(Component.literal("n"),
                Components.update(updatedName, DataComponents.CUSTOM_NAME, Component.empty(), v -> null));
        assertNull(Components.get(updatedName, DataComponents.CUSTOM_NAME));
        assertNull(updatedName.getTag());

        ItemStack updatedLore = new ItemStack(Items.STICK);
        Components.set(updatedLore, DataComponents.LORE, new ItemLore(List.of(Component.literal("l"))));
        Components.update(updatedLore, DataComponents.LORE, ItemLore.EMPTY, v -> null);
        assertEquals(ItemLore.EMPTY, Components.get(updatedLore, DataComponents.LORE));
        assertNull(updatedLore.getTag());
    }

    @Test
    void corruptVanillaDataReadsAbsentAndKeepsTag() {
        // "2 cups flour" is a JSON number followed by more input: unreadable, never cut to "2".
        List<Tag> badNames = List.of(StringTag.valueOf("{not json"), StringTag.valueOf("null"), IntTag.valueOf(5),
                StringTag.valueOf("2 cups flour"));
        for (Tag bad : badNames) {
            ItemStack stack = new ItemStack(Items.STICK);
            CompoundTag display = new CompoundTag();
            display.put("Name", bad);
            stack.getOrCreateTag().put("display", display);
            CompoundTag before = stack.getTag().copy();
            assertNull(Components.get(stack, DataComponents.CUSTOM_NAME), "bad name " + bad);
            assertEquals(before, stack.getTag(), "a read must not change the tag");
        }

        // F1: the WARN says what set and remove really do with the unreadable name.
        ComponentRegistry.resetDecodeWarnedForTest(DataComponents.CUSTOM_NAME.id());
        ItemStack warned = new ItemStack(Items.STICK);
        CompoundTag warnedDisplay = new CompoundTag();
        warnedDisplay.putString("Name", "2 cups flour");
        warned.getOrCreateTag().put("display", warnedDisplay);
        List<String> warnings = capturedWarnings(() -> Components.get(warned, DataComponents.CUSTOM_NAME));
        assertEquals(1, warnings.size(), "one WARN: " + warnings);
        assertTrue(warnings.get(0).contains("minecraft:custom_name")
                && warnings.get(0).contains("followed by more input")
                && warnings.get(0).endsWith("treating it as absent; set replaces it and remove deletes it"),
                warnings.get(0));

        // M1: the lore-line and non-compound display WARNs say what set and remove really do.
        ComponentRegistry.resetDecodeWarnedForTest(DataComponents.LORE.id());
        ItemStack badLine = new ItemStack(Items.STICK);
        ListTag badLineLore = new ListTag();
        badLineLore.add(StringTag.valueOf("{bad"));
        CompoundTag badLineDisplay = new CompoundTag();
        badLineDisplay.put("Lore", badLineLore);
        badLine.getOrCreateTag().put("display", badLineDisplay);
        List<String> lineWarnings = capturedWarnings(() -> Components.get(badLine, DataComponents.LORE));
        assertEquals(1, lineWarnings.size(), "one WARN: " + lineWarnings);
        assertTrue(lineWarnings.get(0).endsWith("reading it as plain text; set replaces it, remove deletes it, and "
                + "writing the read value back saves the full text as JSON"), lineWarnings.get(0));
        ComponentRegistry.resetDecodeWarnedForTest(DataComponents.CUSTOM_NAME.id());
        ItemStack oddDisplay = new ItemStack(Items.STICK);
        oddDisplay.getOrCreateTag().putString("display", "oops");
        List<String> displayWarnings = capturedWarnings(() -> Components.get(oddDisplay, DataComponents.CUSTOM_NAME));
        assertEquals(1, displayWarnings.size(), "one WARN: " + displayWarnings);
        assertTrue(displayWarnings.get(0).contains("display is not a compound") && displayWarnings.get(0)
                .endsWith("treating it as absent; set replaces it and remove leaves it"), displayWarnings.get(0));

        // R76: a bad lore line reads as its raw string in plain text; the other lines are kept.
        Component good = Component.literal("good");
        ListTag badJson = new ListTag();
        badJson.add(StringTag.valueOf("{bad"));
        ListTag jsonNull = new ListTag();
        jsonNull.add(json(good));
        jsonNull.add(StringTag.valueOf("null"));
        ListTag trailing = new ListTag();
        trailing.add(StringTag.valueOf("2 cups flour"));
        List<Tag> badLines = List.of(badJson, jsonNull, trailing);
        List<List<Component>> expectedLines = List.of(
                List.of(Component.literal("{bad")), List.of(good, Component.literal("null")),
                List.of(Component.literal("2 cups flour")));
        for (int i = 0; i < badLines.size(); i++) {
            ItemStack stack = new ItemStack(Items.STICK);
            CompoundTag display = new CompoundTag();
            display.put("Lore", badLines.get(i));
            stack.getOrCreateTag().put("display", display);
            CompoundTag before = stack.getTag().copy();
            assertEquals(expectedLines.get(i), Components.get(stack, DataComponents.LORE).lines(),
                    "bad lore " + badLines.get(i));
            assertEquals(before, stack.getTag(), "a read must not change the tag");
        }

        ListTag mixed = new ListTag();
        mixed.add(json(good));
        mixed.add(StringTag.valueOf("{bad"));
        mixed.add(json(Component.literal("also good")));
        ItemStack mixedStack = new ItemStack(Items.STICK);
        CompoundTag mixedDisplay = new CompoundTag();
        mixedDisplay.put("Lore", mixed);
        mixedStack.getOrCreateTag().put("display", mixedDisplay);
        Component added = Component.literal("added");
        Components.update(mixedStack, DataComponents.LORE, ItemLore.EMPTY, lore -> lore.withLineAdded(added));
        List<Component> four = List.of(good, Component.literal("{bad"), Component.literal("also good"), added);
        assertEquals(four, Components.get(mixedStack, DataComponents.LORE).lines(), "no good line may be lost");
        ListTag written = displayOf(mixedStack).getList("Lore", Tag.TAG_STRING);
        assertEquals(4, written.size());
        assertEquals(json(Component.literal("{bad")), written.get(1), "the bad line is written back as plain text");

        ListTag ints = new ListTag();
        ints.add(IntTag.valueOf(1));
        List<Tag> badLore = List.of(ints, StringTag.valueOf("not a list"));
        for (Tag bad : badLore) {
            ItemStack stack = new ItemStack(Items.STICK);
            CompoundTag display = new CompoundTag();
            display.put("Lore", bad);
            stack.getOrCreateTag().put("display", display);
            CompoundTag before = stack.getTag().copy();
            assertEquals(ItemLore.EMPTY, Components.get(stack, DataComponents.LORE), "bad lore " + bad);
            assertEquals(before, stack.getTag(), "a read must not change the tag");
        }

        ItemStack wrongDisplay = new ItemStack(Items.STICK);
        wrongDisplay.getOrCreateTag().putString("display", "oops");
        CompoundTag before = wrongDisplay.getTag().copy();
        assertNull(Components.get(wrongDisplay, DataComponents.CUSTOM_NAME));
        assertEquals(ItemLore.EMPTY, Components.get(wrongDisplay, DataComponents.LORE));
        assertNull(Components.get(wrongDisplay, DataComponents.DYED_COLOR));
        assertEquals(before, wrongDisplay.getTag());

        Components.set(wrongDisplay, DataComponents.CUSTOM_NAME, Component.literal("fixed"));
        assertEquals(Component.literal("fixed"), Components.get(wrongDisplay, DataComponents.CUSTOM_NAME),
                "a write replaces a wrong-typed display, as vanilla's setter does");
    }

    @Test
    void readOnlyThrows() {
        UnsupportedOperationException e = assertThrows(UnsupportedOperationException.class,
                () -> Components.set(new ItemStack(Items.STICK), DataComponents.MAX_STACK_SIZE, 1));
        assertEquals("minecraft:max_stack_size is read-only on 1.20.1", e.getMessage());
        assertThrows(UnsupportedOperationException.class,
                () -> Components.set(ItemStack.EMPTY, DataComponents.MAX_STACK_SIZE, 1));
        for (DataComponentType<?> type : READ_ONLY) {
            ItemStack stack = new ItemStack(Items.APPLE);
            UnsupportedOperationException onStack = assertThrows(UnsupportedOperationException.class,
                    () -> Components.remove(stack, type));
            assertTrue(onStack.getMessage().contains(type.id() + " is read-only"), onStack.getMessage());
            assertNull(stack.getTag());
            assertThrows(UnsupportedOperationException.class, () -> Components.remove(ItemStack.EMPTY, type));
        }
        assertThrows(UnsupportedOperationException.class,
                () -> Components.update(new ItemStack(Items.STICK), DataComponents.MAX_STACK_SIZE, 1, v -> v + 1));
    }

    @Test
    void readOnlyReads() {
        assertEquals(16, Components.get(new ItemStack(Items.ENDER_PEARL), DataComponents.MAX_STACK_SIZE));
        assertEquals(64, Components.get(new ItemStack(Items.STICK), DataComponents.MAX_STACK_SIZE));
        assertEquals(Rarity.EPIC, Components.get(new ItemStack(Items.ENCHANTED_GOLDEN_APPLE), DataComponents.RARITY));
        assertEquals(Rarity.COMMON, Components.get(new ItemStack(Items.STICK), DataComponents.RARITY));
    }

    @Test
    void maxDamageOnlyForDamageable() {
        assertEquals(1561, Components.get(new ItemStack(Items.DIAMOND_SWORD), DataComponents.MAX_DAMAGE));
        assertNull(Components.get(new ItemStack(Items.APPLE), DataComponents.MAX_DAMAGE));
    }

    @Test
    void rarityIsBaseRarity() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.enchant(Enchantments.SHARPNESS, 1);
        CompoundTag before = sword.getTag().copy();
        assertEquals(Rarity.COMMON, Components.get(sword, DataComponents.RARITY));
        assertEquals(before, sword.getTag(), "reading the rarity must not change the tag");
        assertEquals(Rarity.RARE, sword.getRarity(), "vanilla still bumps the displayed rarity");
    }

    @Test
    void foodReadsThroughPlatform() {
        FoodProperties apple = Components.get(new ItemStack(Items.APPLE), DataComponents.FOOD);
        assertNotNull(apple);
        assertEquals(4, apple.getNutrition());
        assertNull(Components.get(new ItemStack(Items.STICK), DataComponents.FOOD));
    }

    @Test
    void vanillaTypesRejectDefaults() {
        UnsupportedOperationException e = assertThrows(UnsupportedOperationException.class,
                () -> Components.registerDefault(Items.STICK, DataComponents.CUSTOM_NAME, Component.literal("x")));
        assertTrue(e.getMessage().contains("minecraft:custom_name defaults come from the item"), e.getMessage());
        assertThrows(UnsupportedOperationException.class,
                () -> Components.registerDefault(Items.STICK, DataComponents.MAX_STACK_SIZE, 3));
        assertNull(Components.get(new ItemStack(Items.STICK), DataComponents.CUSTOM_NAME));
    }

    @Test
    void minecraftNamespaceIsReserved() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> Components.<String>register(
                Ids.of("minecraft", "seamkit_test_reserved"), b -> b.persistent(Codec.STRING)));
        assertTrue(e.getMessage().contains("reserved for vanilla components"), e.getMessage());
        assertThrows(IllegalStateException.class, () -> Components.<String>register(
                Ids.of("minecraft", "custom_name"), b -> b.persistent(Codec.STRING)));
    }

    @Test
    void emptyStackIsNeverTouched() {
        List<DataComponentType<?>> all = List.of(DataComponents.CUSTOM_NAME, DataComponents.LORE,
                DataComponents.DYED_COLOR, DataComponents.DAMAGE, DataComponents.UNBREAKABLE, DataComponents.MAP_ID,
                DataComponents.CUSTOM_DATA, DataComponents.MAX_DAMAGE, DataComponents.MAX_STACK_SIZE,
                DataComponents.RARITY, DataComponents.FOOD);
        for (DataComponentType<?> type : all) {
            assertNull(Components.get(ItemStack.EMPTY, type), type.id().toString());
            assertFalse(Components.has(ItemStack.EMPTY, type), type.id().toString());
        }
        assertEquals(7, Components.getOrDefault(ItemStack.EMPTY, DataComponents.DAMAGE, 7));

        assertNull(Components.set(ItemStack.EMPTY, DataComponents.CUSTOM_NAME, Component.literal("x")));
        assertNull(Components.set(ItemStack.EMPTY, DataComponents.LORE, new ItemLore(List.of(Component.empty()))));
        assertNull(Components.set(ItemStack.EMPTY, DataComponents.DYED_COLOR, new DyedItemColor(1, false)));
        assertNull(Components.set(ItemStack.EMPTY, DataComponents.DAMAGE, 3));
        assertNull(Components.set(ItemStack.EMPTY, DataComponents.UNBREAKABLE, new Unbreakable(false)));
        assertNull(Components.set(ItemStack.EMPTY, DataComponents.MAP_ID, new MapId(3)));
        assertNull(Components.set(ItemStack.EMPTY, DataComponents.CUSTOM_DATA, CustomData.of(compound("a", 1))));
        assertNull(Components.remove(ItemStack.EMPTY, DataComponents.CUSTOM_NAME));
        assertNull(Components.update(ItemStack.EMPTY, DataComponents.DAMAGE, 0, v -> v + 1));
        CustomData.update(DataComponents.CUSTOM_DATA, ItemStack.EMPTY, t -> t.putInt("b", 2));
        Components.copy(new ItemStack(Items.NAME_TAG).setHoverName(Component.literal("c")), ItemStack.EMPTY,
                DataComponents.CUSTOM_NAME);
        assertTrue(ItemStack.EMPTY.isEmpty());
        assertNull(ItemStack.EMPTY.getTag());
    }

    @Test
    void setReturnsPreviousValue() {
        ItemStack stick = new ItemStack(Items.STICK);
        Component a = Component.literal("a");
        Component b = Component.literal("b");
        assertNull(Components.set(stick, DataComponents.CUSTOM_NAME, a));
        assertEquals(a, Components.set(stick, DataComponents.CUSTOM_NAME, b));
        assertEquals(b, Components.remove(stick, DataComponents.CUSTOM_NAME));
        assertNull(Components.set(stick, DataComponents.CUSTOM_NAME, null));

        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        assertEquals(0, Components.set(sword, DataComponents.DAMAGE, 5));
        assertEquals(5, Components.set(sword, DataComponents.DAMAGE, 7));
        assertEquals(7, Components.update(sword, DataComponents.DAMAGE, 0, v -> v + 1));
        assertEquals(8, Components.get(sword, DataComponents.DAMAGE));
        assertEquals(8, Components.remove(sword, DataComponents.DAMAGE));
    }

    @Test
    void copyBetweenStacks() {
        ItemStack from = new ItemStack(Items.LEATHER_HELMET);
        Components.set(from, DataComponents.CUSTOM_NAME, Component.literal("hat"));
        Components.set(from, DataComponents.DYED_COLOR, new DyedItemColor(0x123456, false));
        ItemStack to = new ItemStack(Items.LEATHER_HELMET);
        Components.copy(from, to, DataComponents.CUSTOM_NAME);
        Components.copy(from, to, DataComponents.DYED_COLOR);
        assertEquals(Components.get(from, DataComponents.CUSTOM_NAME), Components.get(to, DataComponents.CUSTOM_NAME));
        assertEquals(Components.get(from, DataComponents.DYED_COLOR), Components.get(to, DataComponents.DYED_COLOR));
        assertEquals(from.getTag(), to.getTag());

        ItemStack plain = new ItemStack(Items.LEATHER_HELMET);
        Components.copy(plain, to, DataComponents.CUSTOM_NAME);
        assertNull(Components.get(to, DataComponents.CUSTOM_NAME), "copying an absent value removes it");

        // CUSTOM_DATA merges: the target keeps its own keys, and an absent source changes nothing.
        ItemStack source = new ItemStack(Items.STICK);
        source.getOrCreateTag().putInt("foo", 1);
        ItemStack target = new ItemStack(Items.STICK);
        target.getOrCreateTag().putInt("own", 2);
        Components.copy(source, target, DataComponents.CUSTOM_DATA);
        CompoundTag merged = compound("own", 2);
        merged.putInt("foo", 1);
        assertEquals(merged, target.getTag());
        Components.copy(new ItemStack(Items.STICK), target, DataComponents.CUSTOM_DATA);
        assertEquals(merged, target.getTag(), "an absent source leaves the target unchanged");

        // Custom Items on a stick is owned on a bundle: copying it there throws and writes nothing.
        ItemStack itemsStick = new ItemStack(Items.STICK);
        ListTag items = new ListTag();
        items.add(new CompoundTag());
        itemsStick.getOrCreateTag().put("Items", items);
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> Components.copy(itemsStick, bundle, DataComponents.CUSTOM_DATA));
        assertTrue(e.getMessage().contains("Items"), e.getMessage());
        assertNull(bundle.getTag(), "nothing is written");
    }

    @Test
    void ids() {
        assertEquals("minecraft:custom_name", DataComponents.CUSTOM_NAME.id().toString());
        assertEquals("minecraft:lore", DataComponents.LORE.id().toString());
        assertEquals("minecraft:dyed_color", DataComponents.DYED_COLOR.id().toString());
        assertEquals("minecraft:damage", DataComponents.DAMAGE.id().toString());
        assertEquals("minecraft:unbreakable", DataComponents.UNBREAKABLE.id().toString());
        assertEquals("minecraft:map_id", DataComponents.MAP_ID.id().toString());
        assertEquals("minecraft:custom_data", DataComponents.CUSTOM_DATA.id().toString());
        assertEquals("minecraft:max_damage", DataComponents.MAX_DAMAGE.id().toString());
        assertEquals("minecraft:max_stack_size", DataComponents.MAX_STACK_SIZE.id().toString());
        assertEquals("minecraft:rarity", DataComponents.RARITY.id().toString());
        assertEquals("minecraft:food", DataComponents.FOOD.id().toString());
    }

    @Test
    void customDataExcludesOwnedKeys() {
        ItemStack stack = new ItemStack(Items.STICK);
        stack.setHoverName(Component.literal("n"));
        CompoundTag kit = compound("seamkit_test:x", 3);
        stack.getTag().put(ROOT, kit.copy());
        stack.getTag().putInt("foo", 1);

        assertEquals(CustomData.of(compound("foo", 1)), Components.get(stack, DataComponents.CUSTOM_DATA));

        Components.set(stack, DataComponents.CUSTOM_DATA, CustomData.of(compound("bar", 2)));
        CompoundTag tag = stack.getTag();
        assertTrue(tag.contains("display"), tag.toString());
        assertEquals(kit, tag.getCompound(ROOT));
        assertEquals(1, tag.getInt("foo"));
        assertEquals(2, tag.getInt("bar"));
        assertNull(Components.get(new ItemStack(Items.STICK), DataComponents.CUSTOM_DATA));
    }

    @Test
    void customDataSetNeverDeletes() {
        ItemStack stack = new ItemStack(Items.STICK);
        stack.getOrCreateTag().putInt("foo", 1);
        CustomData previous = Components.set(stack, DataComponents.CUSTOM_DATA, CustomData.of(compound("bar", 2)));
        assertEquals(CustomData.of(compound("foo", 1)), previous);
        assertEquals(1, stack.getTag().getInt("foo"));
        assertEquals(2, stack.getTag().getInt("bar"));

        Components.set(stack, DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        assertEquals(Set.of("foo", "bar"), stack.getTag().getAllKeys());

        ItemStack fresh = new ItemStack(Items.STICK);
        Components.set(fresh, DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        CustomData.set(DataComponents.CUSTOM_DATA, fresh, new CompoundTag());
        assertNull(fresh.getTag(), "an empty value writes nothing");
        CustomData.set(DataComponents.CUSTOM_DATA, fresh, compound("baz", 3));
        assertEquals(3, fresh.getTag().getInt("baz"));
    }

    @Test
    void customDataUpdateDeletesRemovedKeys() {
        ItemStack viaCustomData = stickWithFooAndOwned();
        CustomData.update(DataComponents.CUSTOM_DATA, viaCustomData, t -> t.remove("foo"));
        assertFooDeletedOthersKept(viaCustomData);

        ItemStack viaUnary = stickWithFooAndOwned();
        Components.update(viaUnary, DataComponents.CUSTOM_DATA, CustomData.EMPTY,
                d -> d.update(t -> t.remove("foo")));
        assertFooDeletedOthersKept(viaUnary);

        ItemStack viaBiFunction = stickWithFooAndOwned();
        Components.update(viaBiFunction, DataComponents.CUSTOM_DATA, CustomData.EMPTY, "foo",
                (d, key) -> d.update(t -> t.remove(key)));
        assertFooDeletedOthersKept(viaBiFunction);
    }

    @Test
    void customDataRemoveThrows() {
        ItemStack stack = stickWithFooAndOwned();
        CompoundTag before = stack.getTag().copy();
        UnsupportedOperationException remove = assertThrows(UnsupportedOperationException.class,
                () -> Components.remove(stack, DataComponents.CUSTOM_DATA));
        assertTrue(remove.getMessage().contains("CustomData.update"), remove.getMessage());
        assertTrue(remove.getMessage().contains("other mods"), remove.getMessage());
        assertThrows(UnsupportedOperationException.class,
                () -> Components.set(stack, DataComponents.CUSTOM_DATA, null));
        assertThrows(UnsupportedOperationException.class,
                () -> Components.update(stack, DataComponents.CUSTOM_DATA, CustomData.EMPTY, d -> null));
        assertThrows(UnsupportedOperationException.class,
                () -> Components.remove(ItemStack.EMPTY, DataComponents.CUSTOM_DATA));
        assertEquals(before, stack.getTag());
    }

    @Test
    void customDataOwnedKeyInValueThrows() {
        ItemStack stack = new ItemStack(Items.STICK);
        stack.getOrCreateTag().putInt("foo", 1);
        CompoundTag before = stack.getTag().copy();
        CompoundTag value = compound("bar", 1);
        value.put("display", new CompoundTag());
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> Components.set(stack, DataComponents.CUSTOM_DATA, CustomData.of(value)));
        assertTrue(e.getMessage().contains("display"), e.getMessage());
        assertEquals(before, stack.getTag(), "nothing is written");

        assertThrows(IllegalArgumentException.class, () -> CustomData.update(DataComponents.CUSTOM_DATA, stack,
                t -> t.putInt("RepairCost", 9)));
        assertEquals(before, stack.getTag(), "nothing is written");

        ItemStack fresh = new ItemStack(Items.STICK);
        assertThrows(IllegalArgumentException.class,
                () -> Components.set(fresh, DataComponents.CUSTOM_DATA, CustomData.of(compound(ROOT, 1))));
        assertNull(fresh.getTag());
    }

    @Test
    void customDataKeepsEveryOwnedKey() {
        ItemStack stack = new ItemStack(Items.STICK);
        CompoundTag tag = stack.getOrCreateTag();
        int i = 0;
        for (String key : GLOBAL_OWNED) {
            tag.putInt(key, ++i);
        }
        tag.putInt("foo", 1);
        CompoundTag owned = tag.copy();
        owned.remove("foo");

        assertEquals(CustomData.of(compound("foo", 1)), Components.get(stack, DataComponents.CUSTOM_DATA));
        CustomData.update(DataComponents.CUSTOM_DATA, stack, t -> new HashSet<>(t.getAllKeys()).forEach(t::remove));
        assertEquals(owned, stack.getTag(), "clearing custom data leaves every owned key");
        assertNull(Components.get(stack, DataComponents.CUSTOM_DATA));

        ItemStack named = new ItemStack(Items.STICK);
        named.setHoverName(Component.literal("kept"));
        CompoundTag namedBefore = named.getTag().copy();
        CompoundTag fallback = new CompoundTag();
        fallback.put("display", new CompoundTag());
        Components.update(named, DataComponents.CUSTOM_DATA, CustomData.of(fallback),
                d -> d.update(t -> t.remove("display")));
        assertEquals(namedBefore, named.getTag(), "an owned key in the fallback is never deleted");
    }

    @Test
    void customDataItemSpecificKeys() {
        ListTag items = new ListTag();
        items.add(new CompoundTag());

        ItemStack stick = new ItemStack(Items.STICK);
        stick.getOrCreateTag().put("Items", items.copy());
        assertTrue(Components.get(stick, DataComponents.CUSTOM_DATA).contains("Items"));

        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.getOrCreateTag().put("Items", items.copy());
        assertNull(Components.get(bundle, DataComponents.CUSTOM_DATA));
        CompoundTag withItems = new CompoundTag();
        withItems.put("Items", items.copy());
        ItemStack emptyBundle = new ItemStack(Items.BUNDLE);
        assertThrows(IllegalArgumentException.class,
                () -> Components.set(emptyBundle, DataComponents.CUSTOM_DATA, CustomData.of(withItems)));
        assertNull(emptyBundle.getTag(), "nothing is written");
        ItemStack otherStick = new ItemStack(Items.STICK);
        Components.set(otherStick, DataComponents.CUSTOM_DATA, CustomData.of(withItems));
        assertEquals(items, otherStick.getTag().get("Items"));

        ItemStack healthStick = new ItemStack(Items.STICK);
        healthStick.getOrCreateTag().putFloat("Health", 3f);
        assertTrue(Components.get(healthStick, DataComponents.CUSTOM_DATA).contains("Health"));

        ItemStack bucket = new ItemStack(Items.AXOLOTL_BUCKET);
        for (String key : List.of("NoAI", "Silent", "NoGravity", "Glowing", "Invulnerable", "Health", "Age",
                "Variant", "HuntingCooldown")) {
            bucket.getOrCreateTag().putInt(key, 1);
        }
        assertNull(Components.get(bucket, DataComponents.CUSTOM_DATA));

        ItemStack stew = new ItemStack(Items.SUSPICIOUS_STEW);
        stew.getOrCreateTag().put("Effects", new ListTag());
        assertNull(Components.get(stew, DataComponents.CUSTOM_DATA));
    }

    @Test
    void streamCodecsRoundTrip() {
        CodecAssertions.assertRoundTrip(DataComponents.CUSTOM_NAME.streamCodec(),
                Component.literal("n").withStyle(ChatFormatting.BOLD), access);
        CodecAssertions.assertRoundTrip(DataComponents.CUSTOM_NAME.streamCodec(), Component.empty(), access);
        CodecAssertions.assertRoundTrip(DataComponents.LORE.streamCodec(),
                new ItemLore(List.of(Component.literal("a"), Component.literal("b"))), access);
        CodecAssertions.assertRoundTrip(DataComponents.LORE.streamCodec(), ItemLore.EMPTY, access);
        CodecAssertions.assertRoundTrip(DataComponents.DYED_COLOR.streamCodec(),
                new DyedItemColor(0x123456, false), access);
        CodecAssertions.assertRoundTrip(DataComponents.DYED_COLOR.streamCodec(), new DyedItemColor(0, true), access);
        CodecAssertions.assertRoundTrip(DataComponents.DAMAGE.streamCodec(), 5, access);
        CodecAssertions.assertRoundTrip(DataComponents.DAMAGE.streamCodec(), 0, access);
        CodecAssertions.assertRoundTrip(DataComponents.UNBREAKABLE.streamCodec(), new Unbreakable(false), access);
        CodecAssertions.assertRoundTrip(DataComponents.UNBREAKABLE.streamCodec(), new Unbreakable(true), access);
        CodecAssertions.assertRoundTrip(DataComponents.MAP_ID.streamCodec(), new MapId(77), access);
        CodecAssertions.assertRoundTrip(DataComponents.MAP_ID.streamCodec(), new MapId(0), access);
        CompoundTag data = compound("foo", 1);
        data.putString("bar", "x");
        CodecAssertions.assertRoundTrip(DataComponents.CUSTOM_DATA.streamCodec(), CustomData.of(data), access);
        CodecAssertions.assertRoundTrip(DataComponents.CUSTOM_DATA.streamCodec(), CustomData.EMPTY, access);
        CodecAssertions.assertRoundTrip(DataComponents.MAX_DAMAGE.streamCodec(), 1561, access);
        CodecAssertions.assertRoundTrip(DataComponents.MAX_DAMAGE.streamCodec(), 1, access);
        CodecAssertions.assertRoundTrip(DataComponents.MAX_STACK_SIZE.streamCodec(), 99, access);
        CodecAssertions.assertRoundTrip(DataComponents.MAX_STACK_SIZE.streamCodec(), 1, access);
        CodecAssertions.assertRoundTrip(DataComponents.RARITY.streamCodec(), Rarity.EPIC, access);
        CodecAssertions.assertRoundTrip(DataComponents.RARITY.streamCodec(), Rarity.COMMON, access);

        // Maximum and extreme values.
        CodecAssertions.assertRoundTrip(DataComponents.DAMAGE.streamCodec(), Integer.MAX_VALUE, access);
        CodecAssertions.assertRoundTrip(DataComponents.MAX_DAMAGE.streamCodec(), Integer.MAX_VALUE, access);
        CodecAssertions.assertRoundTrip(DataComponents.MAP_ID.streamCodec(), new MapId(Integer.MAX_VALUE), access);
        CodecAssertions.assertRoundTrip(DataComponents.MAP_ID.streamCodec(), new MapId(-5), access);
        CodecAssertions.assertRoundTrip(DataComponents.DYED_COLOR.streamCodec(), new DyedItemColor(0xFFFFFF, true),
                access);
        CodecAssertions.assertRoundTrip(DataComponents.DYED_COLOR.streamCodec(),
                new DyedItemColor(DyedItemColor.LEATHER_COLOR, false), access);
        // The NBT path writes the name's JSON with writeUTF: at most 65535 UTF-8 bytes. {"text":"..."} adds 11.
        Component longName = Component.literal("n".repeat(65535 - 11));
        assertEquals(65535, Component.Serializer.toJson(longName).length());
        CodecAssertions.assertRoundTrip(DataComponents.CUSTOM_NAME.streamCodec(), longName, access);
        Component tooLong = Component.literal("n".repeat(65535 - 10));
        EncoderException overLimit = assertThrows(EncoderException.class,
                () -> encodeToBuffer(DataComponents.CUSTOM_NAME.streamCodec(), tooLong));
        assertTrue(overLimit.getMessage().contains("too long"), overLimit.getMessage());
        // Vanilla's StringTag would write "" for an over-limit string; the stream path must refuse instead.
        CompoundTag longString = new CompoundTag();
        longString.putString("big", "\u00e9".repeat(40000));
        EncoderException overLimitData = assertThrows(EncoderException.class,
                () -> encodeToBuffer(DataComponents.CUSTOM_DATA.streamCodec(), CustomData.of(longString)));
        assertTrue(overLimitData.getMessage().contains("80000 UTF-8 bytes"), overLimitData.getMessage());
        CompoundTag nested = new CompoundTag();
        CompoundTag level = nested;
        for (int depth = 0; depth < 100; depth++) {
            for (int key = 0; key < 50; key++) {
                level.putString("k" + key, "value " + depth + "/" + key);
            }
            CompoundTag child = new CompoundTag();
            level.put("child", child);
            level = child;
        }
        ListTag bigList = new ListTag();
        for (int i = 0; i < 10000; i++) {
            bigList.add(IntTag.valueOf(i));
        }
        nested.put("list", bigList);
        CodecAssertions.assertRoundTrip(DataComponents.CUSTOM_DATA.streamCodec(), CustomData.of(nested), access);

        assertEquals(Component.literal("n"), decode(DataComponents.CUSTOM_NAME.codec(),
                encode(DataComponents.CUSTOM_NAME.codec(), Component.literal("n"))));
        assertEquals(CustomData.of(data), decode(DataComponents.CUSTOM_DATA.codec(),
                encode(DataComponents.CUSTOM_DATA.codec(), CustomData.of(data))));
    }

    @Test
    void maxSizeLoreRoundTrip() {
        List<Component> lines = new ArrayList<>();
        for (int i = 0; i < ItemLore.MAX_LINES; i++) {
            lines.add(Component.literal("line " + i));
        }
        assertEquals(256, ItemLore.MAX_LINES);
        ItemLore max = new ItemLore(lines);
        assertEquals(max, decode(ItemLore.CODEC, encode(ItemLore.CODEC, max)));
        CodecAssertions.assertRoundTrip(DataComponents.LORE.streamCodec(), max, access);
        ItemStack stack = new ItemStack(Items.STICK);
        Components.set(stack, DataComponents.LORE, max);
        assertEquals(max, Components.get(stack, DataComponents.LORE));

        lines.add(Component.literal("one too many"));
        ItemLore tooLong = new ItemLore(lines);
        assertTrue(error(ItemLore.CODEC.encodeStart(NbtOps.INSTANCE, tooLong)).contains("256"));
        ListTag tooLongTag = new ListTag();
        for (Component line : lines) {
            tooLongTag.add(json(line));
        }
        assertTrue(error(ItemLore.CODEC.parse(NbtOps.INSTANCE, tooLongTag)).contains("256"));
    }

    @Test
    void codecsRejectBadInput() {
        error(DataComponents.MAX_STACK_SIZE.codec().parse(NbtOps.INSTANCE, IntTag.valueOf(100)));
        error(DataComponents.MAX_STACK_SIZE.codec().encodeStart(NbtOps.INSTANCE, 100));
        error(DataComponents.MAX_STACK_SIZE.codec().parse(NbtOps.INSTANCE, IntTag.valueOf(0)));
        error(DataComponents.DAMAGE.codec().parse(NbtOps.INSTANCE, IntTag.valueOf(-1)));
        error(DataComponents.MAX_DAMAGE.codec().parse(NbtOps.INSTANCE, IntTag.valueOf(0)));
        assertTrue(error(DataComponents.RARITY.codec().parse(NbtOps.INSTANCE, StringTag.valueOf("legendary")))
                .contains("legendary"));
        error(DataComponents.DYED_COLOR.codec().parse(NbtOps.INSTANCE, StringTag.valueOf("red")));
        CompoundTag badRgb = new CompoundTag();
        badRgb.putString("rgb", "red");
        error(DataComponents.DYED_COLOR.codec().parse(NbtOps.INSTANCE, badRgb));
        CompoundTag badFlag = compound("rgb", 1);
        badFlag.putString("show_in_tooltip", "no");
        error(DataComponents.DYED_COLOR.codec().parse(NbtOps.INSTANCE, badFlag));
        error(DataComponents.CUSTOM_NAME.codec().parse(NbtOps.INSTANCE, StringTag.valueOf("{bad")));
        error(DataComponents.CUSTOM_NAME.codec().parse(NbtOps.INSTANCE, StringTag.valueOf("null")));
        // R97: trailing input after one JSON value is an error naming the text, never cut to "2".
        String trailingName = error(DataComponents.CUSTOM_NAME.codec().parse(NbtOps.INSTANCE,
                StringTag.valueOf("2 cups flour")));
        assertTrue(trailingName.contains("followed by more input") && trailingName.contains("2 cups flour"),
                trailingName);
        String deep = "[".repeat(10000) + "\"x\"" + "]".repeat(10000);
        String deepName = error(DataComponents.CUSTOM_NAME.codec().parse(NbtOps.INSTANCE, StringTag.valueOf(deep)));
        assertTrue(deepName.contains("nested too deeply") && deepName.contains("(20003 characters)"), deepName);
        assertTrue(deepName.length() < 400, "the message quotes at most 200 characters: " + deepName.length());
        // M2: the cause's message is capped too, in both parsers (CUSTOM_NAME here, the value classes via LORE).
        String hugeObject = "{\"a\":\"" + "x".repeat(32000) + "\"}";
        String deepWord = "[".repeat(10000) + "x";
        for (String input : List.of(hugeObject, deepWord)) {
            String nameError = error(DataComponents.CUSTOM_NAME.codec().parse(NbtOps.INSTANCE,
                    StringTag.valueOf(input)));
            assertTrue(nameError.length() < 600, "name error is " + nameError.length() + " characters");
            ListTag loreInput = new ListTag();
            loreInput.add(StringTag.valueOf(input));
            String loreError = error(ItemLore.CODEC.parse(NbtOps.INSTANCE, loreInput));
            assertTrue(loreError.length() < 600, "lore error is " + loreError.length() + " characters");
        }
        ListTag trailingLore = new ListTag();
        trailingLore.add(StringTag.valueOf("2 cups flour"));
        assertTrue(error(ItemLore.CODEC.parse(NbtOps.INSTANCE, trailingLore)).contains("2 cups flour"));
        error(DataComponents.MAP_ID.codec().parse(NbtOps.INSTANCE, StringTag.valueOf("map_1")));
        error(DataComponents.UNBREAKABLE.codec().parse(NbtOps.INSTANCE, IntTag.valueOf(1)));
        CompoundTag badUnbreakable = new CompoundTag();
        badUnbreakable.putString("show_in_tooltip", "no");
        error(DataComponents.UNBREAKABLE.codec().parse(NbtOps.INSTANCE, badUnbreakable));
        error(DataComponents.CUSTOM_DATA.codec().parse(NbtOps.INSTANCE, IntTag.valueOf(1)));

        // R77: an out-of-range read-only value fails to encode with an error naming the range.
        EncoderException stackSize = assertThrows(EncoderException.class,
                () -> encodeToBuffer(DataComponents.MAX_STACK_SIZE.streamCodec(), 100));
        assertTrue(stackSize.getMessage().startsWith("minecraft:max_stack_size: "), stackSize.getMessage());
        assertTrue(stackSize.getMessage().contains("[1;99]"), stackSize.getMessage());
        assertTrue(stackSize.getCause() instanceof EncoderException, "the original error is kept as the cause");

        // The same naming applies to a registered kit type's default stream codec, on decode too.
        RegistryFriendlyByteBuf garbage = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        try {
            ByteBufCodecs.TAG.encode(garbage, StringTag.valueOf("not a number"));
            DecoderException kitDecode = assertThrows(DecoderException.class,
                    () -> KIT_INT.streamCodec().decode(garbage));
            assertTrue(kitDecode.getMessage().startsWith("seamkit_test:vanilla_suite_int: "), kitDecode.getMessage());
            assertTrue(kitDecode.getCause() instanceof DecoderException, "the original error is kept as the cause");
        } finally {
            garbage.release();
        }

        // A type that was never registered has no id; its errors say so.
        DataComponentType<Integer> unregistered = DataComponentType.<Integer>builder().persistent(Codec.INT).build();
        RegistryFriendlyByteBuf unregisteredGarbage = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        try {
            ByteBufCodecs.TAG.encode(unregisteredGarbage, StringTag.valueOf("not a number"));
            DecoderException noId = assertThrows(DecoderException.class,
                    () -> unregistered.streamCodec().decode(unregisteredGarbage));
            assertTrue(noId.getMessage().startsWith("unregistered data component: "), noId.getMessage());
            assertTrue(noId.getCause() instanceof DecoderException, "the original error is kept as the cause");
        } finally {
            unregisteredGarbage.release();
        }

        FoodProperties apple = Items.APPLE.getFoodProperties();
        assertTrue(error(DataComponents.FOOD.codec().encodeStart(NbtOps.INSTANCE, apple)).contains("minecraft:food"));
        assertTrue(error(DataComponents.FOOD.codec().parse(NbtOps.INSTANCE, new CompoundTag()))
                .contains("minecraft:food"));
    }

    @Test
    void codecShapesMatchVanilla() {
        CompoundTag hidden = compound("rgb", 16711680);
        hidden.put("show_in_tooltip", ByteTag.valueOf(false));
        assertEquals(hidden, encode(DyedItemColor.CODEC, new DyedItemColor(0xFF0000, false)));
        assertEquals(compound("rgb", 16711680), encode(DyedItemColor.CODEC, new DyedItemColor(0xFF0000, true)));
        assertEquals(new DyedItemColor(255, true), decode(DyedItemColor.CODEC, IntTag.valueOf(255)));
        assertEquals(new DyedItemColor(0xFF0000, false), decode(DyedItemColor.CODEC, hidden));

        assertEquals(new Unbreakable(true), decode(Unbreakable.CODEC, new CompoundTag()));
        assertEquals(new CompoundTag(), encode(Unbreakable.CODEC, new Unbreakable(true)));
        CompoundTag shownFalse = new CompoundTag();
        shownFalse.put("show_in_tooltip", ByteTag.valueOf(false));
        assertEquals(shownFalse, encode(Unbreakable.CODEC, new Unbreakable(false)));

        assertEquals(IntTag.valueOf(42), encode(MapId.CODEC, new MapId(42)));
        assertEquals(StringTag.valueOf("epic"), encode(DataComponents.RARITY.codec(), Rarity.EPIC));
        assertEquals(Rarity.UNCOMMON, decode(DataComponents.RARITY.codec(), StringTag.valueOf("uncommon")));
        assertEquals(json(Component.literal("n")), encode(DataComponents.CUSTOM_NAME.codec(), Component.literal("n")));
        ListTag lore = new ListTag();
        lore.add(json(Component.literal("l")));
        assertEquals(lore, encode(ItemLore.CODEC, new ItemLore(List.of(Component.literal("l")))));
        assertEquals(compound("foo", 1), encode(CustomData.CODEC, CustomData.of(compound("foo", 1))));
        assertEquals(IntTag.valueOf(3), encode(DataComponents.DAMAGE.codec(), 3));
    }

    @Test
    void customDataCodecNeverSharesTags() {
        CompoundTag source = new CompoundTag();
        ListTag ints = new ListTag();
        ints.add(IntTag.valueOf(1));
        ints.add(IntTag.valueOf(2));
        source.put("ints", ints);
        source.put("nested", compound("x", 1));
        CustomData data = CustomData.of(source);
        CompoundTag prefix = compound("p", 7);
        prefix.putString("nested", "prefix value");
        CompoundTag prefixBefore = prefix.copy();
        List<DynamicOps<Tag>> allOps = List.of(NbtOps.INSTANCE, RegistryOps.create(NbtOps.INSTANCE, access));
        for (DynamicOps<Tag> ops : allOps) {
            for (Tag start : List.of(ops.empty(), prefix)) {
                Tag encoded = CustomData.CODEC.encode(data, ops, start).result().orElseThrow();
                CompoundTag out = (CompoundTag) encoded;
                String where = ops + (start == prefix ? " with a prefix" : "");
                if (start == prefix) {
                    assertEquals(7, out.getInt("p"), where + ": prefix keys are kept");
                    assertEquals(compound("x", 1), out.get("nested"), where + ": a data key replaces the prefix's");
                }
                assertTrue(out.get("ints") instanceof ListTag, where + ": an int list must stay a ListTag");
                assertEquals(ints, out.get("ints"), where);
                out.getCompound("nested").putInt("x", 99);
                ((ListTag) out.get("ints")).add(IntTag.valueOf(3));
                out.putInt("added", 1);
                assertEquals(source, data.copyTag(), where + ": changing the output must not change the data");

                CustomData decoded = CustomData.CODEC.parse(ops, encoded).result().orElseThrow();
                out.putInt("later", 1);
                assertFalse(decoded.contains("later"), where + ": decoding must copy");
            }
        }
        assertEquals(prefixBefore, prefix, "the prefix itself is never changed");
        for (DynamicOps<Tag> ops : allOps) {
            assertTrue(CustomData.CODEC.encode(data, ops, IntTag.valueOf(1)).error().isPresent(),
                    ops + ": a non-compound prefix is an error");
        }
    }

    @Test
    void valueClassesMirrorMinecraft() {
        assertEquals(new DyedItemColor(5, false), new DyedItemColor(5, true).withTooltip(false));
        assertEquals(new Unbreakable(false), new Unbreakable(true).withTooltip(false));
        assertEquals("map_3", new MapId(3).key());
        assertEquals(-6265536, DyedItemColor.LEATHER_COLOR);

        Component a = Component.literal("a");
        assertEquals(List.of(a), ItemLore.EMPTY.withLineAdded(a).lines());
        assertTrue(ItemLore.EMPTY.lines().isEmpty(), "withLineAdded must not change the original");
        List<Component> source = new ArrayList<>(List.of(a));
        ItemLore copied = new ItemLore(source);
        source.add(Component.literal("b"));
        assertEquals(List.of(a), copied.lines());
        assertThrows(UnsupportedOperationException.class, () -> copied.lines().add(a));

        ItemLore styled = new ItemLore(List.of(a, Component.literal("r").withStyle(ChatFormatting.RED)));
        Component plain = styled.styledLines().get(0);
        assertEquals(TextColor.fromLegacyFormat(ChatFormatting.DARK_PURPLE), plain.getStyle().getColor());
        assertTrue(plain.getStyle().isItalic());
        Component red = styled.styledLines().get(1);
        assertEquals(TextColor.fromLegacyFormat(ChatFormatting.RED), red.getStyle().getColor());
        assertTrue(red.getStyle().isItalic());
        assertNull(a.getStyle().getColor(), "styledLines must not change the stored line");

        ItemStack boots = new ItemStack(Items.LEATHER_BOOTS);
        assertEquals(7, DyedItemColor.getOrDefault(boots, 7));
        Components.set(boots, DataComponents.DYED_COLOR, new DyedItemColor(0x123456, true));
        assertEquals(0xFF123456, DyedItemColor.getOrDefault(boots, 7));

        CompoundTag src = compound("foo", 1);
        CustomData data = CustomData.of(src);
        src.putInt("foo", 2);
        assertEquals(1, data.copyTag().getInt("foo"), "of must copy");
        data.copyTag().putInt("foo", 3);
        assertEquals(1, data.copyTag().getInt("foo"), "copyTag must copy");
        assertTrue(data.contains("foo"));
        assertFalse(data.contains("bar"));
        assertFalse(data.isEmpty());
        assertTrue(CustomData.EMPTY.isEmpty());
        CustomData updated = data.update(t -> t.putInt("bar", 2));
        assertTrue(updated.contains("bar"));
        assertFalse(data.contains("bar"), "update returns a new instance");
        assertTrue(updated.matchedBy(compound("foo", 1)));
        assertFalse(updated.matchedBy(compound("foo", 9)));
        assertEquals(CustomData.of(compound("foo", 1)), data);
        assertEquals(CustomData.of(compound("foo", 1)).hashCode(), data.hashCode());
        assertNotEquals(data, updated);
        assertEquals(compound("foo", 1).toString(), data.toString());
        assertSame(CustomData.EMPTY, CustomData.EMPTY);
    }
}
