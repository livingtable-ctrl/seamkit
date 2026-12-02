package io.github.livingtablectrl.seamkit.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.CodecAssertions;
import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.component.vanilla.BookContent;
import io.github.livingtablectrl.seamkit.component.vanilla.CustomData;
import io.github.livingtablectrl.seamkit.component.vanilla.DyedItemColor;
import io.github.livingtablectrl.seamkit.component.vanilla.Filterable;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemContainerContents;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemEnchantments;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemLore;
import io.github.livingtablectrl.seamkit.component.vanilla.MapId;
import io.github.livingtablectrl.seamkit.component.vanilla.Unbreakable;
import io.github.livingtablectrl.seamkit.component.vanilla.WritableBookContent;
import io.github.livingtablectrl.seamkit.component.vanilla.WrittenBookContent;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FilterMask;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.network.FilteredText;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.WrittenBookItem;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentCategory;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class DataComponentsContentTest {
    private static RegistryAccess access;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        access = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    // ---- helpers ----

    private static Holder<Enchantment> holder(Enchantment enchantment) {
        return BuiltInRegistries.ENCHANTMENT.wrapAsHolder(enchantment);
    }

    /** Enchantments built through Mutable, in the order given: alternating Enchantment and Integer level. */
    private static ItemEnchantments enchantments(boolean show, Object... pairs) {
        ItemEnchantments.Mutable mutable = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        for (int i = 0; i < pairs.length; i += 2) {
            mutable.set(holder((Enchantment) pairs[i]), (Integer) pairs[i + 1]);
        }
        return mutable.toImmutable().withTooltip(show);
    }

    private static CompoundTag entry(String id, int level) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        tag.putShort("lvl", (short) level);
        return tag;
    }

    private static List<String> ids(ListTag list) {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            ids.add(list.getCompound(i).getString("id"));
        }
        return ids;
    }

    private static StringTag json(Component component) {
        return StringTag.valueOf(Component.Serializer.toJson(component));
    }

    private static ListTag strings(String... values) {
        ListTag list = new ListTag();
        for (String value : values) {
            list.add(StringTag.valueOf(value));
        }
        return list;
    }

    private static CompoundTag tagOf(ItemStack stack) {
        return stack.getTag() == null ? null : stack.getTag().copy();
    }

    private static <T> T decode(Codec<T> codec, Tag tag) {
        return codec.parse(NbtOps.INSTANCE, tag).result().orElseThrow();
    }

    private static <T> Tag encode(Codec<T> codec, T value) {
        return codec.encodeStart(NbtOps.INSTANCE, value).result().orElseThrow();
    }

    private static String error(DataResult<?> result) {
        assertTrue(result.result().isEmpty(), "expected an error, got " + result);
        String message = result.error().orElseThrow().message();
        assertFalse(message.isBlank(), "error message is blank");
        return message;
    }

    private static <V> void encodeToBuffer(StreamCodec<RegistryFriendlyByteBuf, V> codec, V value) {
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        try {
            codec.encode(buf, value);
        } finally {
            buf.release();
        }
    }

    private static <T> void assertPersistentRoundTrip(Codec<T> codec, T value) {
        assertEquals(value, decode(codec, encode(codec, value)));
    }

    private static CommandSourceStack commandSource() {
        return new CommandSourceStack(CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, null, 4, "test",
                Component.literal("test"), null, null);
    }

    private static WrittenBookContent book(int generation, boolean resolved, Component... pages) {
        List<Filterable<Component>> list = new ArrayList<>();
        for (Component page : pages) {
            list.add(Filterable.passThrough(page));
        }
        return new WrittenBookContent(Filterable.passThrough("Title"), "Author", generation, list, resolved);
    }

    private static CompoundTag containerEntry(int slot, String id, int count) {
        CompoundTag tag = new CompoundTag();
        tag.putByte("Slot", (byte) slot);
        tag.putString("id", id);
        tag.putByte("Count", (byte) count);
        return tag;
    }

    private static ListTag itemsOf(ItemStack stack) {
        return stack.getTag().getCompound("BlockEntityTag").getList("Items", Tag.TAG_COMPOUND);
    }

    /** An unregistered enchantment, for the "not in the registry" cases. */
    private static Enchantment unregisteredEnchantment() {
        return new Enchantment(Enchantment.Rarity.COMMON, EnchantmentCategory.WEAPON, new EquipmentSlot[0]) { };
    }

    // ---- ENCHANTMENTS ----

    @Test
    void enchantmentsMatchVanillaWriter() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        ItemStack twin = new ItemStack(Items.DIAMOND_SWORD);
        Components.set(sword, DataComponents.ENCHANTMENTS, enchantments(true, Enchantments.SHARPNESS, 3));
        EnchantmentHelper.setEnchantments(Map.of(Enchantments.SHARPNESS, 3), twin);
        assertEquals(twin.getTag(), sword.getTag());
        assertEquals(3, Components.get(sword, DataComponents.ENCHANTMENTS).getLevel(holder(Enchantments.SHARPNESS)));
        assertEquals(3, EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SHARPNESS, sword));
    }

    @Test
    void enchantmentsReadVanillaData() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        ListTag list = new ListTag();
        list.add(entry("minecraft:sharpness", 3));
        list.add(entry("minecraft:unbreaking", 300));
        sword.getTag().put("Enchantments", list);
        CompoundTag before = tagOf(sword);

        ItemEnchantments read = Components.get(sword, DataComponents.ENCHANTMENTS);
        assertEquals(3, read.getLevel(holder(Enchantments.SHARPNESS)));
        assertEquals(255, read.getLevel(holder(Enchantments.UNBREAKING)));
        assertEquals(2, read.size());
        assertTrue(read.showInTooltip());
        assertEquals(before, sword.getTag(), "reading must not change the tag");

        ItemStack duplicated = new ItemStack(Items.DIAMOND_SWORD);
        ListTag twice = new ListTag();
        twice.add(entry("minecraft:sharpness", 5));
        twice.add(entry("minecraft:sharpness", 1));
        duplicated.getTag().put("Enchantments", twice);
        ItemEnchantments first = Components.get(duplicated, DataComponents.ENCHANTMENTS);
        assertEquals(5, first.getLevel(holder(Enchantments.SHARPNESS)), "a duplicated id keeps the first entry");
        assertEquals(1, first.size());
        assertEquals(5, EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SHARPNESS, duplicated));
    }

    @Test
    void enchantmentsKeepOrder() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        ItemEnchantments value = enchantments(true, Enchantments.UNBREAKING, 2, Enchantments.SHARPNESS, 1,
                Enchantments.MOB_LOOTING, 3);
        Components.set(sword, DataComponents.ENCHANTMENTS, value);
        assertEquals(List.of("minecraft:unbreaking", "minecraft:sharpness", "minecraft:looting"),
                ids(sword.getTag().getList("Enchantments", Tag.TAG_COMPOUND)));
        ItemEnchantments read = Components.get(sword, DataComponents.ENCHANTMENTS);
        assertEquals(List.of(holder(Enchantments.UNBREAKING), holder(Enchantments.SHARPNESS),
                holder(Enchantments.MOB_LOOTING)), new ArrayList<>(read.keySet()));
        assertEquals(value, read);
    }

    @Test
    void hiddenEnchantmentsSetBit1() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        Components.set(sword, DataComponents.ENCHANTMENTS, enchantments(false, Enchantments.SHARPNESS, 3));
        assertEquals(1, sword.getTag().getInt("HideFlags"), "bit 1 only");
        assertFalse(Components.get(sword, DataComponents.ENCHANTMENTS).showInTooltip());

        sword.getTag().putInt("HideFlags", 1 | 64);
        Components.set(sword, DataComponents.ENCHANTMENTS, enchantments(true, Enchantments.SHARPNESS, 3));
        assertEquals(64, sword.getTag().getInt("HideFlags"), "showing clears bit 1 and keeps the others");
        assertTrue(Components.get(sword, DataComponents.ENCHANTMENTS).showInTooltip());

        Components.set(sword, DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY.withTooltip(false));
        assertFalse(sword.getTag().contains("Enchantments"), "an empty value removes the list");
        assertEquals(65, sword.getTag().getInt("HideFlags"), "the bit still follows showInTooltip");
        assertEquals(ItemEnchantments.EMPTY.withTooltip(false), Components.get(sword, DataComponents.ENCHANTMENTS));
    }

    @Test
    void enchantmentsDefaultToEmpty() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        CompoundTag swordBefore = tagOf(sword);
        assertEquals(ItemEnchantments.EMPTY, Components.get(sword, DataComponents.ENCHANTMENTS));
        assertTrue(Components.has(sword, DataComponents.ENCHANTMENTS));
        assertEquals(swordBefore, sword.getTag(), "reading the default must not change the tag");
        ItemStack stick = new ItemStack(Items.STICK);
        assertEquals(ItemEnchantments.EMPTY, Components.get(stick, DataComponents.ENCHANTMENTS));
        assertNull(stick.getTag(), "the tag stays null");

        ItemStack enchanted = new ItemStack(Items.DIAMOND_SWORD);
        Components.set(enchanted, DataComponents.ENCHANTMENTS, enchantments(true, Enchantments.SHARPNESS, 3));
        Components.set(enchanted, DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        assertFalse(enchanted.getTag().contains("Enchantments"), "an empty value removes the list");
        assertEquals(swordBefore, enchanted.getTag());

        ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
        EnchantedBookItem.addEnchantment(book, new EnchantmentInstance(Enchantments.MENDING, 1));
        Tag stored = book.getTag().get("StoredEnchantments").copy();
        Components.set(book, DataComponents.ENCHANTMENTS, enchantments(true, Enchantments.SHARPNESS, 3));
        assertEquals(List.of("minecraft:sharpness"), ids(book.getTag().getList("Enchantments", Tag.TAG_COMPOUND)));
        assertEquals(stored, book.getTag().get("StoredEnchantments"), "StoredEnchantments is never touched");
        assertEquals(3, Components.get(book, DataComponents.ENCHANTMENTS).getLevel(holder(Enchantments.SHARPNESS)));
    }

    @Test
    void unknownEnchantmentsSurviveWrites() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        CompoundTag unknown = entry("gone_mod:old_magic", 2);
        CompoundTag malformed = new CompoundTag();
        malformed.putInt("id", 5);
        malformed.putShort("lvl", (short) 1);
        ListTag list = new ListTag();
        list.add(unknown.copy());
        list.add(malformed.copy());
        list.add(entry("minecraft:sharpness", 1));
        sword.getTag().put("Enchantments", list);

        ItemEnchantments read = Components.get(sword, DataComponents.ENCHANTMENTS);
        assertEquals(enchantments(true, Enchantments.SHARPNESS, 1), read, "unreadable entries are not in the value");

        Components.set(sword, DataComponents.ENCHANTMENTS, enchantments(true, Enchantments.MOB_LOOTING, 2));
        ListTag afterSet = sword.getTag().getList("Enchantments", Tag.TAG_COMPOUND);
        assertEquals(3, afterSet.size());
        assertEquals(unknown, afterSet.get(0));
        assertEquals(malformed, afterSet.get(1));
        assertEquals("minecraft:looting", afterSet.getCompound(2).getString("id"));

        Components.update(sword, DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY, value -> {
            ItemEnchantments.Mutable mutable = new ItemEnchantments.Mutable(value);
            mutable.set(holder(Enchantments.MENDING), 1);
            return mutable.toImmutable();
        });
        ListTag afterUpdate = sword.getTag().getList("Enchantments", Tag.TAG_COMPOUND);
        assertEquals(List.of("gone_mod:old_magic", "", "minecraft:looting", "minecraft:mending"), ids(afterUpdate));
        assertEquals(malformed, afterUpdate.get(1));

        Components.remove(sword, DataComponents.ENCHANTMENTS);
        ListTag afterRemove = sword.getTag().getList("Enchantments", Tag.TAG_COMPOUND);
        assertEquals(2, afterRemove.size());
        assertEquals(unknown, afterRemove.get(0));
        assertEquals(malformed, afterRemove.get(1));
        assertEquals(ItemEnchantments.EMPTY, Components.get(sword, DataComponents.ENCHANTMENTS));

        ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
        ListTag stored = new ListTag();
        stored.add(unknown.copy());
        stored.add(entry("minecraft:mending", 1));
        book.getOrCreateTag().put("StoredEnchantments", stored);
        assertEquals(enchantments(true, Enchantments.MENDING, 1),
                Components.get(book, DataComponents.STORED_ENCHANTMENTS));
        Components.set(book, DataComponents.STORED_ENCHANTMENTS, enchantments(true, Enchantments.SHARPNESS, 2));
        assertEquals(List.of("gone_mod:old_magic", "minecraft:sharpness"),
                ids(book.getTag().getList("StoredEnchantments", Tag.TAG_COMPOUND)));
        Components.update(book, DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY, value -> {
            ItemEnchantments.Mutable mutable = new ItemEnchantments.Mutable(value);
            mutable.upgrade(holder(Enchantments.MENDING), 1);
            return mutable.toImmutable();
        });
        assertEquals(List.of("gone_mod:old_magic", "minecraft:sharpness", "minecraft:mending"),
                ids(book.getTag().getList("StoredEnchantments", Tag.TAG_COMPOUND)));
        Components.remove(book, DataComponents.STORED_ENCHANTMENTS);
        ListTag storedAfterRemove = book.getTag().getList("StoredEnchantments", Tag.TAG_COMPOUND);
        assertEquals(1, storedAfterRemove.size());
        assertEquals(unknown, storedAfterRemove.get(0));

        // M3/N4: a write that keeps unreadable entries warns, even with no read before it.
        ItemStack keeper = new ItemStack(Items.STICK);
        ListTag keep = new ListTag();
        keep.add(unknown.copy());
        keeper.getOrCreateTag().put("Enchantments", keep);
        ComponentRegistry.resetDecodeWarnedForTest(DataComponents.ENCHANTMENTS.id());
        DataComponents.ENCHANTMENTS.vanillaAccessor().set(keeper, enchantments(true, Enchantments.SHARPNESS, 1));
        assertTrue(ComponentRegistry.isDecodeWarned(DataComponents.ENCHANTMENTS.id()),
                "a write that keeps unreadable entries logs the id's WARN");
        assertEquals(unknown, keeper.getTag().getList("Enchantments", Tag.TAG_COMPOUND).get(0));

        // R92: storage of the wrong type reads as absent, is replaced by set, and is left alone by remove.
        ItemStack wrongTyped = new ItemStack(Items.STICK);
        wrongTyped.getOrCreateTag().putString("Enchantments", "not a list");
        CompoundTag wrongBefore = tagOf(wrongTyped);
        assertEquals(ItemEnchantments.EMPTY, Components.get(wrongTyped, DataComponents.ENCHANTMENTS));
        Components.remove(wrongTyped, DataComponents.ENCHANTMENTS);
        assertEquals(wrongBefore, wrongTyped.getTag(), "remove leaves wrong-typed storage alone");
        Components.set(wrongTyped, DataComponents.ENCHANTMENTS, enchantments(true, Enchantments.SHARPNESS, 1));
        assertEquals(List.of("minecraft:sharpness"),
                ids(wrongTyped.getTag().getList("Enchantments", Tag.TAG_COMPOUND)), "set replaces it");
        ItemStack wrongList = new ItemStack(Items.ENCHANTED_BOOK);
        wrongList.getOrCreateTag().put("StoredEnchantments", strings("a", "b"));
        Components.set(wrongList, DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY);
        assertNull(wrongList.getTag(), "an empty set replaces a wrong-typed list with nothing");
    }

    @Test
    void unregisteredEnchantmentThrows() {
        Holder<Enchantment> direct = Holder.direct(unregisteredEnchantment());
        ItemEnchantments.Mutable mutable = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        mutable.set(holder(Enchantments.SHARPNESS), 1);
        mutable.set(direct, 2);
        ItemEnchantments value = mutable.toImmutable();

        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        Components.set(sword, DataComponents.ENCHANTMENTS, enchantments(true, Enchantments.MENDING, 1));
        CompoundTag before = tagOf(sword);
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> Components.set(sword, DataComponents.ENCHANTMENTS, value));
        assertTrue(thrown.getMessage().contains(direct.toString()), thrown.getMessage());
        assertEquals(before, sword.getTag(), "nothing is written");

        Holder<Enchantment> directSharpness = Holder.direct(Enchantments.SHARPNESS);
        ItemEnchantments.Mutable registeredDirect = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        registeredDirect.set(directSharpness, 3);
        IllegalArgumentException notReference = assertThrows(IllegalArgumentException.class,
                () -> Components.set(sword, DataComponents.ENCHANTMENTS, registeredDirect.toImmutable()));
        assertTrue(notReference.getMessage().contains(directSharpness.toString()), notReference.getMessage());
        assertEquals(before, sword.getTag(), "a direct holder of a registered enchantment writes nothing either");

        ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
        assertThrows(IllegalArgumentException.class,
                () -> Components.set(book, DataComponents.STORED_ENCHANTMENTS, value));
        assertNull(book.getTag(), "nothing is written");
    }

    // ---- STORED_ENCHANTMENTS ----

    @Test
    void storedEnchantmentsMatchEnchantedBook() {
        ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
        ItemStack twin = new ItemStack(Items.ENCHANTED_BOOK);
        Components.set(book, DataComponents.STORED_ENCHANTMENTS, enchantments(true, Enchantments.MENDING, 1));
        EnchantedBookItem.addEnchantment(twin, new EnchantmentInstance(Enchantments.MENDING, 1));
        assertEquals(twin.getTag(), book.getTag());
        assertEquals(1, Components.get(book, DataComponents.STORED_ENCHANTMENTS)
                .getLevel(holder(Enchantments.MENDING)));
        assertEquals(ItemEnchantments.EMPTY, Components.get(book, DataComponents.ENCHANTMENTS));
    }

    @Test
    void storedEnchantmentsHideWithBit32() {
        ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
        Components.set(book, DataComponents.STORED_ENCHANTMENTS, enchantments(false, Enchantments.MENDING, 1));
        assertEquals(32, book.getTag().getInt("HideFlags"));
        assertFalse(Components.get(book, DataComponents.STORED_ENCHANTMENTS).showInTooltip());
        assertTrue(Components.get(book, DataComponents.ENCHANTMENTS).showInTooltip(), "bit 1 is not touched");

        book.getTag().putInt("HideFlags", 32 | 4);
        Components.set(book, DataComponents.STORED_ENCHANTMENTS, enchantments(true, Enchantments.MENDING, 1));
        assertEquals(4, book.getTag().getInt("HideFlags"));
        assertTrue(Components.get(book, DataComponents.STORED_ENCHANTMENTS).showInTooltip());
    }

    @Test
    void storedEnchantmentsDefaultOnlyOnBook() {
        ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
        assertEquals(ItemEnchantments.EMPTY, Components.get(book, DataComponents.STORED_ENCHANTMENTS));
        assertTrue(Components.has(book, DataComponents.STORED_ENCHANTMENTS));
        assertNull(book.getTag());
        ItemStack stick = new ItemStack(Items.STICK);
        assertNull(Components.get(stick, DataComponents.STORED_ENCHANTMENTS));
        assertFalse(Components.has(stick, DataComponents.STORED_ENCHANTMENTS));

        book.getOrCreateTag().putInt("HideFlags", 32);
        assertEquals(ItemEnchantments.EMPTY.withTooltip(false),
                Components.get(book, DataComponents.STORED_ENCHANTMENTS));
    }

    @Test
    void itemEnchantmentsMirrorMinecraft() {
        Holder<Enchantment> sharpness = holder(Enchantments.SHARPNESS);
        Holder<Enchantment> mending = holder(Enchantments.MENDING);
        Holder<Enchantment> looting = holder(Enchantments.MOB_LOOTING);
        assertTrue(ItemEnchantments.EMPTY.isEmpty());
        assertEquals(0, ItemEnchantments.EMPTY.size());
        assertTrue(ItemEnchantments.EMPTY.showInTooltip());
        assertEquals(0, ItemEnchantments.EMPTY.getLevel(sharpness), "an absent enchantment has level 0");

        ItemEnchantments.Mutable mutable = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY.withTooltip(false));
        mutable.set(sharpness, 300);
        assertEquals(255, mutable.getLevel(sharpness), "set clamps to 255");
        mutable.set(sharpness, 0);
        assertEquals(0, mutable.getLevel(sharpness), "a level of 0 removes");
        assertFalse(mutable.keySet().contains(sharpness));
        mutable.set(sharpness, 2);
        mutable.upgrade(sharpness, 1);
        assertEquals(2, mutable.getLevel(sharpness), "upgrade keeps the higher level");
        mutable.upgrade(sharpness, 4);
        assertEquals(4, mutable.getLevel(sharpness));
        mutable.upgrade(mending, 0);
        assertFalse(mutable.keySet().contains(mending), "upgrade with 0 does nothing");
        mutable.upgrade(mending, 1);
        mutable.set(looting, 3);
        mutable.removeIf(h -> h.equals(mending));
        assertEquals(List.of(sharpness, looting), new ArrayList<>(mutable.keySet()));
        ItemEnchantments built = mutable.toImmutable();
        assertFalse(built.showInTooltip(), "toImmutable keeps the source's showInTooltip");
        assertEquals(2, built.size());
        assertFalse(built.isEmpty());
        assertEquals(4, built.getLevel(sharpness));
        assertEquals(List.of(sharpness, looting), new ArrayList<>(built.keySet()));
        List<String> entries = built.entrySet().stream()
                .map(e -> e.getKey().unwrapKey().orElseThrow().location() + "=" + e.getIntValue())
                .collect(Collectors.toList());
        assertEquals(List.of("minecraft:sharpness=4", "minecraft:looting=3"), entries);
        assertThrows(UnsupportedOperationException.class, () -> built.keySet().remove(sharpness));
        assertThrows(UnsupportedOperationException.class, () -> built.entrySet().clear());

        mutable.set(sharpness, 9);
        assertEquals(4, built.getLevel(sharpness), "the built value does not follow the mutable");
        assertTrue(built.withTooltip(true).showInTooltip());
        assertFalse(built.showInTooltip(), "withTooltip returns a copy");

        ItemEnchantments same = enchantments(false, Enchantments.MOB_LOOTING, 3, Enchantments.SHARPNESS, 4);
        assertEquals(built, same, "equality ignores order, as 1.21's map equality");
        assertEquals(built.hashCode(), same.hashCode());
        assertNotEquals(built, built.withTooltip(true));
        assertNotEquals(built, enchantments(false, Enchantments.SHARPNESS, 4));
        assertTrue(built.toString().contains("showInTooltip=false"), built.toString());

        Object2IntMap<Holder<Enchantment>> tooHigh = new Object2IntLinkedOpenHashMap<>();
        tooHigh.put(sharpness, 256);
        IllegalArgumentException high = assertThrows(IllegalArgumentException.class,
                () -> new ItemEnchantments(tooHigh, true));
        assertTrue(high.getMessage().contains("256") && high.getMessage().contains("sharpness"), high.getMessage());
        Object2IntMap<Holder<Enchantment>> negative = new Object2IntLinkedOpenHashMap<>();
        negative.put(mending, -1);
        assertThrows(IllegalArgumentException.class, () -> new ItemEnchantments(negative, true));
        Object2IntMap<Holder<Enchantment>> zero = new Object2IntLinkedOpenHashMap<>();
        zero.put(mending, 0);
        assertEquals(1, new ItemEnchantments(zero, true).size(), "level 0 is a valid stored level");
    }

    // ---- WRITABLE_BOOK_CONTENT ----

    @Test
    void writableBookRoundTrip() {
        ItemStack book = new ItemStack(Items.WRITABLE_BOOK);
        WritableBookContent value = new WritableBookContent(List.of(Filterable.passThrough("first page"),
                Filterable.passThrough("second page")));
        Components.set(book, DataComponents.WRITABLE_BOOK_CONTENT, value);
        assertEquals(strings("first page", "second page"), book.getTag().get("pages"));
        assertFalse(book.getTag().contains("filtered_pages"));
        assertEquals(value, Components.get(book, DataComponents.WRITABLE_BOOK_CONTENT));
    }

    @Test
    void writableBookFilteredPages() {
        ItemStack book = new ItemStack(Items.WRITABLE_BOOK);
        WritableBookContent value = new WritableBookContent(List.of(Filterable.passThrough("clean"),
                new Filterable<>("rude words", Optional.of("#### words"))));
        Components.set(book, DataComponents.WRITABLE_BOOK_CONTENT, value);
        assertEquals(strings("clean", "rude words"), book.getTag().get("pages"));
        CompoundTag filtered = new CompoundTag();
        filtered.putString("1", "#### words");
        assertEquals(filtered, book.getTag().get("filtered_pages"));
        assertEquals(value, Components.get(book, DataComponents.WRITABLE_BOOK_CONTENT));
        assertEquals(List.of("clean", "#### words"), Components.get(book, DataComponents.WRITABLE_BOOK_CONTENT)
                .getPages(true).collect(Collectors.toList()));
    }

    @Test
    void writableBookDefaultOnlyOnWritableBook() {
        ItemStack book = new ItemStack(Items.WRITABLE_BOOK);
        assertEquals(WritableBookContent.EMPTY, Components.get(book, DataComponents.WRITABLE_BOOK_CONTENT));
        assertNull(book.getTag());
        ItemStack stick = new ItemStack(Items.STICK);
        assertNull(Components.get(stick, DataComponents.WRITABLE_BOOK_CONTENT));

        Components.set(book, DataComponents.WRITABLE_BOOK_CONTENT, new WritableBookContent(
                List.of(new Filterable<>("a", Optional.of("b")))));
        Components.set(book, DataComponents.WRITABLE_BOOK_CONTENT, WritableBookContent.EMPTY);
        assertNull(book.getTag(), "an empty value removes pages and filtered_pages");

        book.getOrCreateTag().putInt("pages", 3);
        CompoundTag before = tagOf(book);
        assertEquals(WritableBookContent.EMPTY, Components.get(book, DataComponents.WRITABLE_BOOK_CONTENT));
        assertEquals(before, book.getTag(), "wrong-typed pages read as absent and stay");
    }

    // ---- WRITTEN_BOOK_CONTENT ----

    @Test
    void writtenBookRoundTrip() {
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        WrittenBookContent value = new WrittenBookContent(Filterable.passThrough("My Title"), "Someone", 1,
                List.of(Filterable.passThrough(Component.literal("page one")),
                        Filterable.passThrough(Component.literal("page two").withStyle(ChatFormatting.BOLD))),
                false);
        Components.set(book, DataComponents.WRITTEN_BOOK_CONTENT, value);
        assertEquals(value, Components.get(book, DataComponents.WRITTEN_BOOK_CONTENT));
        assertEquals(2, WrittenBookItem.getPageCount(book));
        assertEquals(1, WrittenBookItem.getGeneration(book));
        assertEquals(Component.literal("My Title"), book.getHoverName());
    }

    @Test
    void writtenBookMatchesVanillaLayout() {
        Component one = Component.literal("one");
        Component two = Component.literal("two");
        CompoundTag vanilla = new CompoundTag();
        vanilla.putString("author", "Steve");
        vanilla.putString("filtered_title", "Diary");
        vanilla.putString("title", "Diary");
        ListTag pages = new ListTag();
        pages.add(json(one));
        pages.add(json(two));
        vanilla.put("pages", pages);

        WrittenBookContent value = new WrittenBookContent(new Filterable<>("Diary", Optional.of("Diary")), "Steve", 0,
                List.of(Filterable.passThrough(one), Filterable.passThrough(two)), false);
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        Components.set(book, DataComponents.WRITTEN_BOOK_CONTENT, value);
        assertEquals(vanilla, book.getTag());

        ItemStack signed = new ItemStack(Items.WRITTEN_BOOK);
        signed.setTag(vanilla.copy());
        assertEquals(value, Components.get(signed, DataComponents.WRITTEN_BOOK_CONTENT));

        Components.set(book, DataComponents.WRITTEN_BOOK_CONTENT,
                new WrittenBookContent(value.title(), "Steve", 2, value.pages(), true));
        assertEquals(2, book.getTag().getInt("generation"));
        assertTrue(book.getTag().getBoolean("resolved"));
        assertEquals(Tag.TAG_BYTE, book.getTag().get("resolved").getId());
        Components.set(book, DataComponents.WRITTEN_BOOK_CONTENT, value);
        assertEquals(vanilla, book.getTag(), "generation 0 and resolved false remove their keys");

        ItemStack bare = new ItemStack(Items.WRITTEN_BOOK);
        bare.getOrCreateTag().putString("title", "Bare");
        WrittenBookContent bareRead = Components.get(bare, DataComponents.WRITTEN_BOOK_CONTENT);
        assertEquals("", bareRead.author(), "a missing author reads as empty");
        assertEquals(0, bareRead.generation(), "a missing generation reads as 0");
        assertTrue(bareRead.pages().isEmpty());
        bare.getTag().putInt("generation", 7);
        assertEquals(7, Components.get(bare, DataComponents.WRITTEN_BOOK_CONTENT).generation(), "not clamped");
    }

    @Test
    void writtenBookFilteredTitleAndPages() {
        Component raw = Component.literal("rude page");
        Component clean = Component.literal("#### page");
        WrittenBookContent value = new WrittenBookContent(new Filterable<>("Rude", Optional.of("####")), "A", 0,
                List.of(Filterable.passThrough(Component.literal("fine")), new Filterable<>(raw, Optional.of(clean))),
                false);
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        Components.set(book, DataComponents.WRITTEN_BOOK_CONTENT, value);
        assertEquals("Rude", book.getTag().getString("title"));
        assertEquals("####", book.getTag().getString("filtered_title"));
        CompoundTag filteredPages = new CompoundTag();
        filteredPages.put("1", json(clean));
        assertEquals(filteredPages, book.getTag().get("filtered_pages"));
        WrittenBookContent read = Components.get(book, DataComponents.WRITTEN_BOOK_CONTENT);
        assertEquals(value, read);
        assertEquals(List.of(Component.literal("fine"), clean), read.getPages(true));
        assertEquals(List.of(Component.literal("fine"), raw), read.getPages(false));
    }

    @Test
    void writtenBookBadPageReadsAsText() {
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        CompoundTag tag = book.getOrCreateTag();
        tag.putString("title", "T");
        tag.putString("author", "A");
        ListTag pages = new ListTag();
        pages.add(StringTag.valueOf("{bad json"));
        pages.add(json(Component.literal("good")));
        pages.add(StringTag.valueOf("hello world"));
        pages.add(StringTag.valueOf("2 cups flour"));
        pages.add(StringTag.valueOf("true story"));
        pages.add(StringTag.valueOf("\"Chapter\" one"));
        tag.put("pages", pages);
        CompoundTag before = tagOf(book);

        List<Component> whole = List.of(Component.literal("{bad json"), Component.literal("good"),
                Component.literal("hello world"), Component.literal("2 cups flour"), Component.literal("true story"),
                Component.literal("\"Chapter\" one"));
        WrittenBookContent read = Components.get(book, DataComponents.WRITTEN_BOOK_CONTENT);
        assertEquals(whole, read.getPages(false), "unparsable pages read whole, never cut");
        assertEquals(before, book.getTag(), "reading must not change the tag");

        Components.update(book, DataComponents.WRITTEN_BOOK_CONTENT, WrittenBookContent.EMPTY,
                content -> content.markResolved());
        ListTag stored = book.getTag().getList("pages", Tag.TAG_STRING);
        for (int i = 0; i < whole.size(); i++) {
            assertEquals(Component.Serializer.toJson(whole.get(i)), stored.getString(i),
                    "a write-back keeps the full text of page " + i);
        }
        assertEquals(whole, Components.get(book, DataComponents.WRITTEN_BOOK_CONTENT).getPages(false));

        // R98: deeply nested JSON reads as its raw text and never crashes the reading thread.
        ItemStack deepBook = new ItemStack(Items.WRITTEN_BOOK);
        deepBook.getOrCreateTag().putString("title", "T");
        String deep = "[".repeat(10000) + "\"x\"" + "]".repeat(10000);
        deepBook.getTag().put("pages", strings(deep));
        assertEquals(List.of(Component.literal(deep)),
                Components.get(deepBook, DataComponents.WRITTEN_BOOK_CONTENT).getPages(false));
    }

    @Test
    void writtenBookMembersMirrorMinecraft() {
        assertEquals(32767, WrittenBookContent.PAGE_LENGTH);
        assertEquals(16, WrittenBookContent.TITLE_LENGTH);
        assertEquals(32, WrittenBookContent.TITLE_MAX_LENGTH);
        assertEquals(3, WrittenBookContent.MAX_GENERATION);
        assertEquals(2, WrittenBookContent.MAX_CRAFTABLE_GENERATION);
        assertEquals(Filterable.passThrough(""), WrittenBookContent.EMPTY.title());
        assertEquals("", WrittenBookContent.EMPTY.author());
        assertEquals(0, WrittenBookContent.EMPTY.generation());
        assertTrue(WrittenBookContent.EMPTY.pages().isEmpty());
        assertTrue(WrittenBookContent.EMPTY.resolved());

        Component page = Component.literal("p");
        assertEquals(1, book(0, false, page).tryCraftCopy().generation());
        assertEquals(2, book(1, false, page).tryCraftCopy().generation());
        assertNull(book(2, false, page).tryCraftCopy());
        assertNull(book(3, false, page).tryCraftCopy());
        assertTrue(book(0, false, page).markResolved().resolved());

        WrittenBookContent filtered = new WrittenBookContent(Filterable.passThrough("T"), "A", 0,
                List.of(new Filterable<>(page, Optional.of(Component.literal("f")))), true);
        assertEquals(List.of(page), filtered.getPages(false));
        assertEquals(List.of(Component.literal("f")), filtered.getPages(true));
        WrittenBookContent replaced =
                filtered.withReplacedPages(List.of(Filterable.passThrough(Component.literal("n"))));
        assertEquals(List.of(Component.literal("n")), replaced.getPages(false));
        assertFalse(replaced.resolved(), "new pages need resolving again");
        BookContent<Component, WrittenBookContent> asContent = filtered;
        assertEquals(1, asContent.pages().size());

        List<Filterable<Component>> source = new ArrayList<>(List.of(Filterable.passThrough(page)));
        WrittenBookContent copied = new WrittenBookContent(Filterable.passThrough("T"), "A", 0, source, false);
        source.clear();
        assertEquals(1, copied.pages().size(), "the record copies its pages");

        CommandSourceStack source2 = commandSource();
        assertNull(book(0, true, page).resolve(source2, null), "an already resolved book gives null");
        WrittenBookContent resolved = book(0, false, page).resolve(source2, null);
        assertTrue(resolved.resolved());
        assertEquals(List.of(page), resolved.getPages(false));
        Component huge = Component.literal("x".repeat(WrittenBookContent.PAGE_LENGTH));
        assertNull(book(0, false, huge).resolve(source2, null), "a page over PAGE_LENGTH fails to resolve");

        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        Components.set(stack, DataComponents.WRITTEN_BOOK_CONTENT, book(0, false, page));
        assertTrue(WrittenBookContent.resolveForItem(stack, source2, null));
        assertTrue(Components.get(stack, DataComponents.WRITTEN_BOOK_CONTENT).resolved());
        assertFalse(WrittenBookContent.resolveForItem(stack, source2, null), "already resolved");
        assertFalse(WrittenBookContent.resolveForItem(new ItemStack(Items.WRITTEN_BOOK), source2, null), "absent");
        ItemStack tooBig = new ItemStack(Items.WRITTEN_BOOK);
        Components.set(tooBig, DataComponents.WRITTEN_BOOK_CONTENT, book(0, false, huge));
        assertFalse(WrittenBookContent.resolveForItem(tooBig, source2, null), "a failed resolve returns false");
        WrittenBookContent marked = Components.get(tooBig, DataComponents.WRITTEN_BOOK_CONTENT);
        assertTrue(marked.resolved(), "a failed resolve still marks the book resolved");
        assertEquals(List.of(huge), marked.getPages(false));
    }

    @Test
    void booksShareThePagesKey() {
        ItemStack written = new ItemStack(Items.WRITTEN_BOOK);
        Components.set(written, DataComponents.WRITTEN_BOOK_CONTENT, book(0, false, Component.literal("p")));
        CompoundTag writtenBefore = tagOf(written);
        IllegalStateException overWritten = assertThrows(IllegalStateException.class,
                () -> Components.set(written, DataComponents.WRITABLE_BOOK_CONTENT,
                        new WritableBookContent(List.of(Filterable.passThrough("w")))));
        assertTrue(overWritten.getMessage().contains("minecraft:writable_book_content")
                && overWritten.getMessage().contains("minecraft:written_book_content"), overWritten.getMessage());
        assertEquals(writtenBefore, written.getTag(), "nothing is written");

        Components.remove(written, DataComponents.WRITABLE_BOOK_CONTENT);
        assertEquals(writtenBefore, written.getTag(), "removing the writable content from a written book does nothing");

        ItemStack writable = new ItemStack(Items.WRITABLE_BOOK);
        Components.set(writable, DataComponents.WRITABLE_BOOK_CONTENT,
                new WritableBookContent(List.of(Filterable.passThrough("w"))));
        CompoundTag writableBefore = tagOf(writable);
        IllegalStateException overWritable = assertThrows(IllegalStateException.class,
                () -> Components.set(writable, DataComponents.WRITTEN_BOOK_CONTENT, book(0, false)));
        assertTrue(overWritable.getMessage().contains("minecraft:writable_book_content")
                && overWritable.getMessage().contains("minecraft:written_book_content"), overWritable.getMessage());
        assertEquals(writableBefore, writable.getTag(), "nothing is written");
        assertNull(Components.get(writable, DataComponents.WRITTEN_BOOK_CONTENT));
        Components.remove(writable, DataComponents.WRITTEN_BOOK_CONTENT);
        assertEquals(writableBefore, writable.getTag(), "removing absent written content does nothing");
    }

    @Test
    void filterableMirrorsMinecraft() {
        Filterable<String> plain = Filterable.passThrough("a");
        assertEquals("a", plain.raw());
        assertEquals(Optional.empty(), plain.filtered());
        assertEquals("a", plain.get(true));
        Filterable<String> filtered = new Filterable<>("bad", Optional.of("###"));
        assertEquals("###", filtered.get(true));
        assertEquals("bad", filtered.get(false));
        assertEquals(new Filterable<>(3, Optional.of(3)), filtered.map(String::length));
        assertEquals(Optional.of(new Filterable<>(1, Optional.of(4))),
                new Filterable<>("1", Optional.of("4")).resolve(s -> Optional.of(Integer.parseInt(s))));
        assertEquals(Optional.empty(), filtered.resolve(s -> s.equals("###") ? Optional.empty() : Optional.of(s)));
        assertEquals(Optional.empty(), filtered.resolve(s -> Optional.<String>empty()));
        assertEquals(Optional.of(Filterable.passThrough("A")), plain.resolve(s -> Optional.of(s.toUpperCase())));

        assertEquals(Filterable.passThrough("x"), Filterable.from(FilteredText.passThrough("x")));
        assertEquals(new Filterable<>("x", Optional.of("")),
                Filterable.from(new FilteredText("x", FilterMask.FULLY_FILTERED)));

        // P1: ops that compress maps write the record form as a list, and it still decodes.
        Codec<Filterable<String>> codec = Filterable.codec(Codec.STRING);
        for (Filterable<String> value : List.of(new Filterable<>("x", Optional.of("y")), Filterable.passThrough("z"))) {
            JsonElement compressed = codec.encodeStart(JsonOps.COMPRESSED, value).result().orElseThrow();
            assertTrue(compressed.isJsonArray(), "compressed ops write a list: " + compressed);
            assertEquals(value, codec.parse(JsonOps.COMPRESSED, compressed).result().orElseThrow());
        }
    }

    // ---- CONTAINER ----

    @Test
    void containerRoundTripKeepsSlots() {
        ItemStack chest = new ItemStack(Items.CHEST);
        ItemContainerContents value = ItemContainerContents.fromItems(List.of(
                new ItemStack(Items.STONE, 2), ItemStack.EMPTY, new ItemStack(Items.APPLE)));
        Components.set(chest, DataComponents.CONTAINER, value);
        ListTag items = itemsOf(chest);
        assertEquals(2, items.size());
        assertEquals(0, items.getCompound(0).getByte("Slot"));
        assertEquals(2, items.getCompound(1).getByte("Slot"));
        assertEquals("minecraft:stone", items.getCompound(0).getString("id"));
        ItemContainerContents read = Components.get(chest, DataComponents.CONTAINER);
        assertEquals(value, read);
        List<ItemStack> slots = read.stream().collect(Collectors.toList());
        assertEquals(3, slots.size());
        assertTrue(ItemStack.matches(new ItemStack(Items.STONE, 2), slots.get(0)));
        assertTrue(slots.get(1).isEmpty());
        assertTrue(ItemStack.matches(new ItemStack(Items.APPLE), slots.get(2)));
    }

    @Test
    void containerMatchesVanillaWriter() {
        NonNullList<ItemStack> list = NonNullList.withSize(27, ItemStack.EMPTY);
        list.set(0, new ItemStack(Items.STONE, 5));
        ItemStack named = new ItemStack(Items.DIAMOND);
        named.setHoverName(Component.literal("shiny"));
        list.set(3, named);
        list.set(26, new ItemStack(Items.DIAMOND_SWORD));
        CompoundTag vanilla = ContainerHelper.saveAllItems(new CompoundTag(), list);

        ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
        Components.set(shulker, DataComponents.CONTAINER, ItemContainerContents.fromItems(list));
        assertEquals(vanilla.get("Items"), itemsOf(shulker));
        NonNullList<ItemStack> loaded = NonNullList.withSize(27, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(shulker.getTag().getCompound("BlockEntityTag"), loaded);
        assertEquals(ItemContainerContents.fromItems(list), ItemContainerContents.fromItems(loaded));
    }

    @Test
    void emptyContainerRemovesBlockEntityTag() {
        ItemStack chest = new ItemStack(Items.CHEST);
        Components.set(chest, DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(
                new ItemStack(Items.STONE))));
        Components.set(chest, DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        assertNull(chest.getTag(), "empty contents remove Items, the emptied BlockEntityTag and the tag");

        ItemStack locked = new ItemStack(Items.CHEST);
        locked.getOrCreateTagElement("BlockEntityTag").putString("Lock", "key");
        Components.set(locked, DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(
                new ItemStack(Items.STONE))));
        Components.set(locked, DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        CompoundTag onlyLock = new CompoundTag();
        onlyLock.putString("Lock", "key");
        assertEquals(onlyLock, locked.getTag().get("BlockEntityTag"));
        assertEquals(1, locked.getTag().size());
    }

    @Test
    void containerDefaultOnlyOnShulkerBox() {
        ItemStack shulker = new ItemStack(Items.RED_SHULKER_BOX);
        assertEquals(ItemContainerContents.EMPTY, Components.get(shulker, DataComponents.CONTAINER));
        assertTrue(Components.has(shulker, DataComponents.CONTAINER));
        assertNull(shulker.getTag());
        ItemStack chest = new ItemStack(Items.CHEST);
        assertNull(Components.get(chest, DataComponents.CONTAINER));
        assertFalse(Components.has(chest, DataComponents.CONTAINER));
        chest.getOrCreateTagElement("BlockEntityTag").putString("Lock", "key");
        assertNull(Components.get(chest, DataComponents.CONTAINER), "BlockEntityTag without Items is absent");
    }

    @Test
    void unknownContainerItemsSurviveWrites() {
        ItemStack chest = new ItemStack(Items.CHEST);
        CompoundTag unknown = containerEntry(1, "gone_mod:widget", 3);
        ListTag items = new ListTag();
        items.add(unknown.copy());
        items.add(containerEntry(0, "minecraft:stone", 1));
        chest.getOrCreateTagElement("BlockEntityTag").put("Items", items);

        ItemContainerContents read = Components.get(chest, DataComponents.CONTAINER);
        assertEquals(ItemContainerContents.fromItems(List.of(new ItemStack(Items.STONE))), read);

        Components.set(chest, DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(
                new ItemStack(Items.APPLE))));
        ListTag afterSet = itemsOf(chest);
        assertEquals(2, afterSet.size());
        assertEquals("minecraft:apple", afterSet.getCompound(0).getString("id"));
        assertEquals(unknown, afterSet.get(1), "the unknown entry is kept in place");

        Components.remove(chest, DataComponents.CONTAINER);
        ListTag afterRemove = itemsOf(chest);
        assertEquals(1, afterRemove.size());
        assertEquals(unknown, afterRemove.get(0));

        Components.set(chest, DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(
                new ItemStack(Items.APPLE), new ItemStack(Items.BREAD))));
        ListTag filled = itemsOf(chest);
        assertEquals(2, filled.size());
        assertEquals("minecraft:bread", filled.getCompound(1).getString("id"), "a value filling the slot replaces it");
        assertFalse(filled.contains(unknown));

        // M3/N4: a write that keeps unreadable entries warns, even with no read before it.
        ItemStack keeper = new ItemStack(Items.CHEST);
        ListTag keep = new ListTag();
        keep.add(unknown.copy());
        keeper.getOrCreateTagElement("BlockEntityTag").put("Items", keep);
        ComponentRegistry.resetDecodeWarnedForTest(DataComponents.CONTAINER.id());
        DataComponents.CONTAINER.vanillaAccessor().set(keeper, ItemContainerContents.fromItems(List.of(
                new ItemStack(Items.APPLE))));
        assertTrue(ComponentRegistry.isDecodeWarned(DataComponents.CONTAINER.id()),
                "a write that keeps unreadable entries logs the id's WARN");
        assertTrue(itemsOf(keeper).contains(unknown));

        // R96: an empty set removes wrong-typed storage of either shape.
        ItemStack junkBlockEntity = new ItemStack(Items.CHEST);
        junkBlockEntity.getOrCreateTag().putString("BlockEntityTag", "junk");
        Components.set(junkBlockEntity, DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        assertNull(junkBlockEntity.getTag(), "an empty set removes a non-compound BlockEntityTag");
        ItemStack junkItems = new ItemStack(Items.CHEST);
        junkItems.getOrCreateTagElement("BlockEntityTag").putString("Items", "junk");
        junkItems.getTag().getCompound("BlockEntityTag").putString("Lock", "key");
        Components.set(junkItems, DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        CompoundTag lockOnly = new CompoundTag();
        lockOnly.putString("Lock", "key");
        assertEquals(lockOnly, junkItems.getTag().get("BlockEntityTag"), "an empty set removes a wrong-typed Items");

        // R92: storage of the wrong type reads as absent, is replaced by set, and is left alone by remove.
        ItemStack badBlockEntity = new ItemStack(Items.CHEST);
        badBlockEntity.getOrCreateTag().putString("BlockEntityTag", "not a compound");
        CompoundTag badBefore = tagOf(badBlockEntity);
        assertNull(Components.get(badBlockEntity, DataComponents.CONTAINER));
        Components.remove(badBlockEntity, DataComponents.CONTAINER);
        assertEquals(badBefore, badBlockEntity.getTag(), "remove leaves a wrong-typed BlockEntityTag alone");
        Components.set(badBlockEntity, DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(
                new ItemStack(Items.APPLE))));
        assertEquals(1, itemsOf(badBlockEntity).size(), "set replaces a wrong-typed BlockEntityTag");
        ItemStack badItems = new ItemStack(Items.SHULKER_BOX);
        badItems.getOrCreateTagElement("BlockEntityTag").putInt("Items", 3);
        badItems.getTag().getCompound("BlockEntityTag").putString("Lock", "key");
        assertEquals(ItemContainerContents.EMPTY, Components.get(badItems, DataComponents.CONTAINER));
        CompoundTag badItemsBefore = tagOf(badItems);
        Components.remove(badItems, DataComponents.CONTAINER);
        assertEquals(badItemsBefore, badItems.getTag(), "remove leaves a wrong-typed Items alone");
        Components.set(badItems, DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(
                new ItemStack(Items.APPLE))));
        assertEquals(1, itemsOf(badItems).size(), "set replaces a wrong-typed Items");
        assertEquals("key", badItems.getTag().getCompound("BlockEntityTag").getString("Lock"));
    }

    @Test
    void containerDuplicateSlotKeepsLast() {
        ItemStack chest = new ItemStack(Items.CHEST);
        ListTag items = new ListTag();
        items.add(containerEntry(0, "minecraft:stone", 1));
        items.add(containerEntry(0, "minecraft:apple", 1));
        chest.getOrCreateTagElement("BlockEntityTag").put("Items", items);
        assertEquals(ItemContainerContents.fromItems(List.of(new ItemStack(Items.APPLE))),
                Components.get(chest, DataComponents.CONTAINER));

        ItemStack last = new ItemStack(Items.CHEST);
        ListTag lastSlot = new ListTag();
        lastSlot.add(containerEntry(-1, "minecraft:stone", 1));
        last.getOrCreateTagElement("BlockEntityTag").put("Items", lastSlot);
        List<ItemStack> slots = Components.get(last, DataComponents.CONTAINER).stream().collect(Collectors.toList());
        assertEquals(256, slots.size(), "Slot -1b is slot 255");
        assertTrue(ItemStack.matches(new ItemStack(Items.STONE), slots.get(255)));
    }

    @Test
    void itemContainerContentsMirrorMinecraft() {
        assertEquals(256, ItemContainerContents.MAX_SIZE);
        ItemStack stone = new ItemStack(Items.STONE, 4);
        List<ItemStack> source = new ArrayList<>(List.of(stone, ItemStack.EMPTY, ItemStack.EMPTY));
        ItemContainerContents contents = ItemContainerContents.fromItems(source);
        assertEquals(1, contents.stream().count(), "trailing empty slots are dropped");
        stone.setCount(9);
        assertEquals(4, contents.copyOne().getCount(), "fromItems copies");
        assertEquals(ItemContainerContents.EMPTY, ItemContainerContents.fromItems(List.of(ItemStack.EMPTY)));
        assertEquals(ItemStack.EMPTY, ItemContainerContents.EMPTY.copyOne());

        List<ItemStack> tooMany = Collections.nCopies(257, new ItemStack(Items.STONE));
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> ItemContainerContents.fromItems(tooMany));
        assertTrue(thrown.getMessage().contains("257"), thrown.getMessage());
        assertEquals(256, ItemContainerContents.fromItems(tooMany.subList(0, 256)).stream().count());

        ItemContainerContents mixed = ItemContainerContents.fromItems(List.of(
                ItemStack.EMPTY, new ItemStack(Items.APPLE), ItemStack.EMPTY, new ItemStack(Items.BREAD, 2)));
        NonNullList<ItemStack> into = NonNullList.withSize(6, new ItemStack(Items.DIRT));
        mixed.copyInto(into);
        assertTrue(into.get(0).isEmpty());
        assertTrue(ItemStack.matches(new ItemStack(Items.APPLE), into.get(1)));
        assertTrue(into.get(4).isEmpty() && into.get(5).isEmpty(), "slots past the contents are emptied");
        into.get(1).setCount(50);
        assertEquals(1, mixed.nonEmptyStream().findFirst().orElseThrow().getCount(), "copyInto copies");
        assertTrue(mixed.copyOne().isEmpty(), "copyOne copies slot 0");

        assertEquals(4, mixed.stream().count(), "stream includes empty slots");
        mixed.stream().forEach(s -> s.setCount(60));
        assertEquals(List.of(1, 2), mixed.nonEmptyStream().map(ItemStack::getCount).collect(Collectors.toList()));
        int nonEmpty = 0;
        for (ItemStack stack : mixed.nonEmptyItems()) {
            assertFalse(stack.isEmpty());
            nonEmpty++;
        }
        assertEquals(2, nonEmpty);
        for (ItemStack stack : mixed.nonEmptyItemsCopy()) {
            stack.setCount(33);
        }
        assertEquals(List.of(1, 2), mixed.nonEmptyStream().map(ItemStack::getCount).collect(Collectors.toList()));

        ItemContainerContents same = ItemContainerContents.fromItems(List.of(
                ItemStack.EMPTY, new ItemStack(Items.APPLE), ItemStack.EMPTY, new ItemStack(Items.BREAD, 2)));
        assertEquals(mixed, same);
        assertEquals(mixed.hashCode(), same.hashCode());
        assertNotEquals(mixed, ItemContainerContents.fromItems(List.of(
                ItemStack.EMPTY, new ItemStack(Items.APPLE), ItemStack.EMPTY, new ItemStack(Items.BREAD, 3))));
        ItemStack tagged = new ItemStack(Items.APPLE);
        tagged.getOrCreateTag().putInt("x", 1);
        assertNotEquals(ItemContainerContents.fromItems(List.of(tagged)),
                ItemContainerContents.fromItems(List.of(new ItemStack(Items.APPLE))), "tags count");
        assertTrue(mixed.toString().contains("bread"), mixed.toString());
    }

    @Test
    void containerStreamCodecKeepsIntLists() {
        ItemStack stack = new ItemStack(Items.STONE);
        ListTag ints = new ListTag();
        ints.add(IntTag.valueOf(1));
        ints.add(IntTag.valueOf(2));
        stack.getOrCreateTag().put("ints", ints);
        ItemContainerContents value = ItemContainerContents.fromItems(List.of(stack));
        CodecAssertions.assertRoundTrip(DataComponents.CONTAINER.streamCodec(), value, access, (expected, actual) -> {
            assertEquals(expected, actual);
            Tag decoded = actual.copyOne().getTag().get("ints");
            assertInstanceOf(ListTag.class, decoded, "an int list must stay a list");
            assertEquals(ints, decoded);
        });
    }

    // ---- shared ----

    @Test
    void contentRemoveCleansUpTag() {
        ItemStack stick = new ItemStack(Items.STICK);
        Components.set(stick, DataComponents.ENCHANTMENTS, enchantments(false, Enchantments.SHARPNESS, 1));
        Components.remove(stick, DataComponents.ENCHANTMENTS);
        assertNull(stick.getTag(), "enchantments: " + stick.getTag());

        ItemStack enchantedBook = new ItemStack(Items.ENCHANTED_BOOK);
        Components.set(enchantedBook, DataComponents.STORED_ENCHANTMENTS, enchantments(false, Enchantments.MENDING, 1));
        Components.remove(enchantedBook, DataComponents.STORED_ENCHANTMENTS);
        assertNull(enchantedBook.getTag(), "stored enchantments: " + enchantedBook.getTag());

        ItemStack writable = new ItemStack(Items.WRITABLE_BOOK);
        Components.set(writable, DataComponents.WRITABLE_BOOK_CONTENT,
                new WritableBookContent(List.of(new Filterable<>("a", Optional.of("b")))));
        Components.remove(writable, DataComponents.WRITABLE_BOOK_CONTENT);
        assertNull(writable.getTag(), "writable book: " + writable.getTag());

        ItemStack written = new ItemStack(Items.WRITTEN_BOOK);
        Components.set(written, DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(
                new Filterable<>("t", Optional.of("f")), "a", 2,
                List.of(new Filterable<>(Component.literal("p"), Optional.of(Component.literal("q")))), true));
        Components.remove(written, DataComponents.WRITTEN_BOOK_CONTENT);
        assertNull(written.getTag(), "written book: " + written.getTag());

        ItemStack chest = new ItemStack(Items.CHEST);
        Components.set(chest, DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(
                new ItemStack(Items.STONE))));
        Components.remove(chest, DataComponents.CONTAINER);
        assertNull(chest.getTag(), "container: " + chest.getTag());

        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        CompoundTag fresh = tagOf(sword);
        Components.set(sword, DataComponents.ENCHANTMENTS, enchantments(false, Enchantments.SHARPNESS, 1));
        Components.remove(sword, DataComponents.ENCHANTMENTS);
        assertEquals(fresh, sword.getTag(), "the sword keeps Damage:0");
        sword.getTag().remove("Damage");
        Components.set(sword, DataComponents.ENCHANTMENTS, enchantments(true, Enchantments.SHARPNESS, 1));
        Components.remove(sword, DataComponents.ENCHANTMENTS);
        assertEquals(fresh, sword.getTag(), "an emptied tag on a sword comes back as Damage:0");
    }

    @Test
    void contentStreamCodecsRoundTrip() {
        // ENCHANTMENTS and STORED_ENCHANTMENTS: normal, empty, maximum.
        Object[] max = new Object[] {Enchantments.SHARPNESS, 255, Enchantments.MENDING, 255, Enchantments.UNBREAKING,
                255, Enchantments.MOB_LOOTING, 255};
        for (DataComponentType<ItemEnchantments> type
                : List.of(DataComponents.ENCHANTMENTS, DataComponents.STORED_ENCHANTMENTS)) {
            CodecAssertions.assertRoundTrip(type.streamCodec(), enchantments(false, Enchantments.SHARPNESS, 3), access);
            CodecAssertions.assertRoundTrip(type.streamCodec(), ItemEnchantments.EMPTY, access);
            CodecAssertions.assertRoundTrip(type.streamCodec(), enchantments(true, max), access,
                    (expected, actual) -> {
                        assertEquals(expected, actual);
                        assertEquals(new ArrayList<>(expected.keySet()), new ArrayList<>(actual.keySet()),
                                "the stream codec keeps the order");
                    });
            assertPersistentRoundTrip(type.codec(), enchantments(false, Enchantments.SHARPNESS, 3));
            assertPersistentRoundTrip(type.codec(), ItemEnchantments.EMPTY);
            assertPersistentRoundTrip(type.codec(), enchantments(true, max));
        }
        ItemEnchantments.Mutable direct = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        direct.set(Holder.direct(unregisteredEnchantment()), 1);
        EncoderException unregistered = assertThrows(EncoderException.class,
                () -> encodeToBuffer(DataComponents.ENCHANTMENTS.streamCodec(), direct.toImmutable()));
        assertTrue(unregistered.getMessage().startsWith("minecraft:enchantments: "), unregistered.getMessage());

        // WRITABLE_BOOK_CONTENT.
        WritableBookContent writable = new WritableBookContent(List.of(Filterable.passThrough("a"),
                new Filterable<>("b", Optional.of("c"))));
        List<Filterable<String>> maxPages = new ArrayList<>();
        for (int i = 0; i < WritableBookContent.MAX_PAGES; i++) {
            maxPages.add(new Filterable<>("p".repeat(WritableBookContent.PAGE_EDIT_LENGTH),
                    Optional.of("f".repeat(WritableBookContent.PAGE_EDIT_LENGTH))));
        }
        WritableBookContent maxWritable = new WritableBookContent(maxPages);
        for (WritableBookContent value : List.of(writable, WritableBookContent.EMPTY, maxWritable)) {
            CodecAssertions.assertRoundTrip(DataComponents.WRITABLE_BOOK_CONTENT.streamCodec(), value, access);
            assertPersistentRoundTrip(DataComponents.WRITABLE_BOOK_CONTENT.codec(), value);
        }
        List<Filterable<String>> tooManyPages = new ArrayList<>(maxPages);
        tooManyPages.add(Filterable.passThrough("one more"));
        EncoderException overPages = assertThrows(EncoderException.class, () -> encodeToBuffer(
                DataComponents.WRITABLE_BOOK_CONTENT.streamCodec(), new WritableBookContent(tooManyPages)));
        assertTrue(overPages.getMessage().startsWith("minecraft:writable_book_content: "), overPages.getMessage());

        // WRITTEN_BOOK_CONTENT.
        WrittenBookContent written = new WrittenBookContent(new Filterable<>("T", Optional.of("F")), "A", 1,
                List.of(Filterable.passThrough(Component.literal("one").withStyle(ChatFormatting.RED))), false);
        List<Filterable<Component>> longPages = new ArrayList<>();
        for (int i = 0; i < WritableBookContent.MAX_PAGES; i++) {
            longPages.add(new Filterable<>(Component.literal("x".repeat(30000)), Optional.of(Component.literal("y"))));
        }
        WrittenBookContent maxWritten = new WrittenBookContent(
                new Filterable<>("t".repeat(WrittenBookContent.TITLE_MAX_LENGTH),
                        Optional.of("f".repeat(WrittenBookContent.TITLE_MAX_LENGTH))),
                "author", WrittenBookContent.MAX_GENERATION, longPages, true);
        for (WrittenBookContent value : List.of(written, WrittenBookContent.EMPTY, maxWritten)) {
            CodecAssertions.assertRoundTrip(DataComponents.WRITTEN_BOOK_CONTENT.streamCodec(), value, access);
            assertPersistentRoundTrip(DataComponents.WRITTEN_BOOK_CONTENT.codec(), value);
        }

        // CONTAINER.
        ItemStack named = new ItemStack(Items.DIAMOND_SWORD);
        named.setHoverName(Component.literal("blade"));
        ItemContainerContents container = ItemContainerContents.fromItems(List.of(named, ItemStack.EMPTY,
                new ItemStack(Items.STONE, 64)));
        List<ItemStack> full = new ArrayList<>();
        for (int i = 0; i < ItemContainerContents.MAX_SIZE; i++) {
            full.add(new ItemStack(Items.STONE, 1 + i % 64));
        }
        ItemContainerContents maxContainer = ItemContainerContents.fromItems(full);
        for (ItemContainerContents value : List.of(container, ItemContainerContents.EMPTY, maxContainer)) {
            CodecAssertions.assertRoundTrip(DataComponents.CONTAINER.streamCodec(), value, access);
            assertPersistentRoundTrip(DataComponents.CONTAINER.codec(), value);
        }
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        try {
            ByteBufCodecs.VAR_INT.encode(buf, ItemContainerContents.MAX_SIZE + 1);
            DecoderException overSlots = assertThrows(DecoderException.class,
                    () -> DataComponents.CONTAINER.streamCodec().decode(buf));
            assertTrue(overSlots.getMessage().startsWith("minecraft:container: "), overSlots.getMessage());
        } finally {
            buf.release();
        }
    }

    @Test
    void contentCodecsRejectBadInput() {
        CompoundTag levels = new CompoundTag();
        levels.putInt("minecraft:sharpness", 256);
        CompoundTag full = new CompoundTag();
        full.put("levels", levels);
        assertTrue(error(ItemEnchantments.CODEC.parse(NbtOps.INSTANCE, full)).contains("256"));
        assertTrue(error(ItemEnchantments.CODEC.parse(NbtOps.INSTANCE, levels)).contains("256"));
        CompoundTag unknownLevels = new CompoundTag();
        unknownLevels.putInt("gone_mod:old_magic", 1);
        CompoundTag unknownFull = new CompoundTag();
        unknownFull.put("levels", unknownLevels);
        assertTrue(error(ItemEnchantments.CODEC.parse(NbtOps.INSTANCE, unknownFull)).contains("gone_mod:old_magic"));

        ListTag tooManyPages = new ListTag();
        for (int i = 0; i <= WritableBookContent.MAX_PAGES; i++) {
            tooManyPages.add(StringTag.valueOf("p"));
        }
        CompoundTag writable = new CompoundTag();
        writable.put("pages", tooManyPages);
        assertTrue(error(WritableBookContent.CODEC.parse(NbtOps.INSTANCE, writable)).contains("101"));
        CompoundTag longPage = new CompoundTag();
        longPage.put("pages", strings("p".repeat(WritableBookContent.PAGE_EDIT_LENGTH + 1)));
        assertTrue(error(WritableBookContent.CODEC.parse(NbtOps.INSTANCE, longPage)).contains("1025"));
        CompoundTag filteredTooLong = new CompoundTag();
        CompoundTag page = new CompoundTag();
        page.putString("raw", "ok");
        page.putString("filtered", "f".repeat(WritableBookContent.PAGE_EDIT_LENGTH + 1));
        ListTag pageList = new ListTag();
        pageList.add(page);
        filteredTooLong.put("pages", pageList);
        error(WritableBookContent.CODEC.parse(NbtOps.INSTANCE, filteredTooLong));
        error(WritableBookContent.PAGES_CODEC.parse(NbtOps.INSTANCE, tooManyPages));
        error(WrittenBookContent.CONTENT_CODEC.parse(NbtOps.INSTANCE,
                json(Component.literal("x".repeat(WrittenBookContent.PAGE_LENGTH)))));
        error(WrittenBookContent.PAGES_CODEC.parse(NbtOps.INSTANCE, strings("{bad json")));
        assertEquals(List.of(Filterable.passThrough(Component.literal("p"))),
                decode(WrittenBookContent.pagesCodec(WrittenBookContent.CONTENT_CODEC), strings("\"p\"")));

        Tag good = encode(WrittenBookContent.CODEC, book(1, false, Component.literal("p")));
        CompoundTag longTitle = ((CompoundTag) good).copy();
        longTitle.putString("title", "t".repeat(WrittenBookContent.TITLE_MAX_LENGTH + 1));
        assertTrue(error(WrittenBookContent.CODEC.parse(NbtOps.INSTANCE, longTitle)).contains("33"));
        CompoundTag badGeneration = ((CompoundTag) good).copy();
        badGeneration.putInt("generation", 4);
        assertTrue(error(WrittenBookContent.CODEC.parse(NbtOps.INSTANCE, badGeneration)).contains("4"));
        CompoundTag noAuthor = ((CompoundTag) good).copy();
        noAuthor.remove("author");
        error(WrittenBookContent.CODEC.parse(NbtOps.INSTANCE, noAuthor));
        CompoundTag badPage = ((CompoundTag) good).copy();
        badPage.put("pages", strings("{bad json"));
        error(WrittenBookContent.CODEC.parse(NbtOps.INSTANCE, badPage));
        CompoundTag trailingPage = ((CompoundTag) good).copy();
        trailingPage.put("pages", strings("2 cups flour"));
        String trailingError = error(WrittenBookContent.CODEC.parse(NbtOps.INSTANCE, trailingPage));
        assertTrue(trailingError.contains("2 cups flour") && trailingError.contains("followed by more input"),
                "a page with trailing input is an error naming it, never cut: " + trailingError);
        CompoundTag deepPage = ((CompoundTag) good).copy();
        String deep = "[".repeat(10000) + "\"x\"" + "]".repeat(10000);
        deepPage.put("pages", strings(deep));
        String deepError = error(WrittenBookContent.CODEC.parse(NbtOps.INSTANCE, deepPage));
        assertTrue(deepError.contains("nested too deeply") && deepError.contains("(20003 characters)"), deepError);
        assertTrue(deepError.length() < 400, "the message quotes at most 200 characters: " + deepError.length());

        // P2: a map page keeps the JSON parser's cause, and a huge raw-less map stays short.
        CompoundTag malformedRaw = ((CompoundTag) good).copy();
        CompoundTag rawPage = new CompoundTag();
        rawPage.putString("raw", "{\"text\":\"abc");
        ListTag rawPages = new ListTag();
        rawPages.add(rawPage);
        malformedRaw.put("pages", rawPages);
        String causeError = error(WrittenBookContent.CODEC.parse(NbtOps.INSTANCE, malformedRaw));
        assertTrue(causeError.contains("Unterminated"), causeError);
        JsonObject jsonBook = WrittenBookContent.CODEC.encodeStart(JsonOps.INSTANCE, book(0, false))
                .result().orElseThrow().getAsJsonObject();
        JsonObject rawless = new JsonObject();
        rawless.addProperty("other", "x".repeat(32000));
        JsonArray jsonPages = new JsonArray();
        jsonPages.add(rawless);
        jsonBook.add("pages", jsonPages);
        String rawlessError = error(WrittenBookContent.CODEC.parse(JsonOps.INSTANCE, jsonBook));
        assertTrue(rawlessError.length() < 1400, "error is " + rawlessError.length() + " characters");
        assertTrue(rawlessError.contains("(message of "), rawlessError.substring(0, 300));
        for (String input : List.of("{\"a\":\"" + "x".repeat(32000) + "\"}", "[".repeat(10000) + "x")) {
            CompoundTag hugePage = ((CompoundTag) good).copy();
            hugePage.put("pages", strings(input));
            String hugeError = error(WrittenBookContent.CODEC.parse(NbtOps.INSTANCE, hugePage));
            assertTrue(hugeError.length() < 600, "page error is " + hugeError.length() + " characters");
        }
        error(WrittenBookContent.CODEC.encodeStart(NbtOps.INSTANCE, new WrittenBookContent(
                Filterable.passThrough("T"), "A", 4, List.of(), false)));

        CompoundTag item = new CompoundTag();
        item.putString("id", "minecraft:stone");
        item.putInt("Count", 1);
        CompoundTag slot256 = new CompoundTag();
        slot256.putInt("slot", 256);
        slot256.put("item", item);
        ListTag slotList = new ListTag();
        slotList.add(slot256);
        assertTrue(error(ItemContainerContents.CODEC.parse(NbtOps.INSTANCE, slotList)).contains("256"));
        ListTag tooManyEntries = new ListTag();
        for (int i = 0; i <= ItemContainerContents.MAX_SIZE; i++) {
            CompoundTag entry = new CompoundTag();
            entry.putInt("slot", i % 256);
            entry.put("item", item.copy());
            tooManyEntries.add(entry);
        }
        assertTrue(error(ItemContainerContents.CODEC.parse(NbtOps.INSTANCE, tooManyEntries)).contains("257"));
    }

    @Test
    void contentCodecShapesMatchVanilla() {
        CompoundTag levels = new CompoundTag();
        levels.putInt("minecraft:sharpness", 3);
        CompoundTag shown = new CompoundTag();
        shown.put("levels", levels.copy());
        assertEquals(shown, encode(ItemEnchantments.CODEC, enchantments(true, Enchantments.SHARPNESS, 3)));
        CompoundTag hidden = shown.copy();
        hidden.putBoolean("show_in_tooltip", false);
        assertEquals(hidden, encode(ItemEnchantments.CODEC, enchantments(false, Enchantments.SHARPNESS, 3)));
        assertEquals(enchantments(true, Enchantments.SHARPNESS, 3), decode(ItemEnchantments.CODEC, levels));
        assertEquals(enchantments(false, Enchantments.SHARPNESS, 3), decode(ItemEnchantments.CODEC, hidden));

        Codec<Filterable<String>> filterable = Filterable.codec(Codec.STRING);
        assertEquals(Filterable.passThrough("x"), decode(filterable, StringTag.valueOf("x")));
        CompoundTag raw = new CompoundTag();
        raw.putString("raw", "x");
        assertEquals(raw, encode(filterable, Filterable.passThrough("x")));
        CompoundTag both = raw.copy();
        both.putString("filtered", "y");
        assertEquals(both, encode(filterable, new Filterable<>("x", Optional.of("y"))));
        assertEquals(new Filterable<>("x", Optional.of("y")), decode(filterable, both));

        Tag container = encode(ItemContainerContents.CODEC, ItemContainerContents.fromItems(List.of(
                ItemStack.EMPTY, new ItemStack(Items.STONE, 3))));
        ListTag entries = (ListTag) container;
        assertEquals(1, entries.size());
        CompoundTag entry = entries.getCompound(0);
        assertEquals(java.util.Set.of("slot", "item"), entry.getAllKeys());
        assertEquals(1, entry.getInt("slot"));
        assertEquals("minecraft:stone", entry.getCompound("item").getString("id"));
        assertEquals(3, entry.getCompound("item").getInt("Count"));

        CompoundTag writable = (CompoundTag) encode(WritableBookContent.CODEC, new WritableBookContent(
                List.of(Filterable.passThrough("a"))));
        assertTrue(writable.contains("pages", Tag.TAG_LIST));
        assertEquals(new CompoundTag(), encode(WritableBookContent.CODEC, WritableBookContent.EMPTY));
        CompoundTag written = (CompoundTag) encode(WrittenBookContent.CODEC, book(0, false, Component.literal("p")));
        assertEquals(java.util.Set.of("title", "author", "pages"), written.getAllKeys(),
                "generation 0 and resolved false are left out");
        assertEquals(json(Component.literal("p")), written.getList("pages", Tag.TAG_COMPOUND).getCompound(0)
                .get("raw"));
    }

    @Test
    void valueStreamCodecFieldsRoundTrip() {
        CodecAssertions.assertRoundTrip(DyedItemColor.STREAM_CODEC, new DyedItemColor(0x123456, false), access);
        CodecAssertions.assertRoundTrip(Unbreakable.STREAM_CODEC, new Unbreakable(false), access);
        CodecAssertions.assertRoundTrip(MapId.STREAM_CODEC, new MapId(42), access);
        CodecAssertions.assertRoundTrip(ItemLore.STREAM_CODEC,
                new ItemLore(List.of(Component.literal("a"), Component.literal("b").withStyle(ChatFormatting.RED))),
                access);
        CompoundTag data = new CompoundTag();
        data.putInt("foo", 1);
        ListTag ints = new ListTag();
        ints.add(IntTag.valueOf(7));
        data.put("ints", ints);
        CodecAssertions.assertRoundTrip(CustomData.STREAM_CODEC, CustomData.of(data), access);
        CodecAssertions.assertRoundTrip(ItemEnchantments.STREAM_CODEC, enchantments(false, Enchantments.MENDING, 1),
                access);
        CodecAssertions.assertRoundTrip(WritableBookContent.STREAM_CODEC,
                new WritableBookContent(List.of(Filterable.passThrough("w"))), access);
        CodecAssertions.assertRoundTrip(WrittenBookContent.STREAM_CODEC, book(2, true, Component.literal("p")),
                access);
        CodecAssertions.assertRoundTrip(ItemContainerContents.STREAM_CODEC,
                ItemContainerContents.fromItems(List.of(new ItemStack(Items.APPLE))), access);
        CodecAssertions.assertRoundTrip(Filterable.streamCodec(ByteBufCodecs.STRING_UTF8),
                new Filterable<>("r", Optional.of("f")), access);

        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        try {
            ByteBufCodecs.VAR_INT.encode(buf, 1);
            ByteBufCodecs.VAR_INT.encode(buf, BuiltInRegistries.ENCHANTMENT.getId(Enchantments.SHARPNESS));
            ByteBufCodecs.VAR_INT.encode(buf, 256);
            ByteBufCodecs.BOOL.encode(buf, true);
            DecoderException badLevel = assertThrows(DecoderException.class,
                    () -> ItemEnchantments.STREAM_CODEC.decode(buf));
            assertTrue(badLevel.getMessage().contains("256"), badLevel.getMessage());
            assertInstanceOf(IllegalArgumentException.class, badLevel.getCause());
        } finally {
            buf.release();
        }
    }

    @Test
    void contentIds() {
        assertEquals("minecraft:enchantments", DataComponents.ENCHANTMENTS.id().toString());
        assertEquals("minecraft:stored_enchantments", DataComponents.STORED_ENCHANTMENTS.id().toString());
        assertEquals("minecraft:writable_book_content", DataComponents.WRITABLE_BOOK_CONTENT.id().toString());
        assertEquals("minecraft:written_book_content", DataComponents.WRITTEN_BOOK_CONTENT.id().toString());
        assertEquals("minecraft:container", DataComponents.CONTAINER.id().toString());
        assertSame(ItemEnchantments.CODEC, DataComponents.ENCHANTMENTS.codec());
        assertSame(ItemEnchantments.CODEC, DataComponents.STORED_ENCHANTMENTS.codec());
        assertSame(WritableBookContent.CODEC, DataComponents.WRITABLE_BOOK_CONTENT.codec());
        assertSame(WrittenBookContent.CODEC, DataComponents.WRITTEN_BOOK_CONTENT.codec());
        assertSame(ItemContainerContents.CODEC, DataComponents.CONTAINER.codec());
    }
}
