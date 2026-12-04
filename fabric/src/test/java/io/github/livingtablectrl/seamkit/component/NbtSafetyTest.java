package io.github.livingtablectrl.seamkit.component;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.livingtablectrl.seamkit.compat.Ids;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The NBT safety rules: unknown component ids survive every write and a save, a stack saved without the kit loads
 * and is not rewritten by reads, and the kit's data survives a save and load made while the kit is not installed.
 */
class NbtSafetyTest {
    record Ledger(String title, int pages) {
        static final Codec<Ledger> CODEC = RecordCodecBuilder.create(i -> i.group(
                        Codec.STRING.fieldOf("title").forGetter(Ledger::title),
                        Codec.INT.fieldOf("pages").forGetter(Ledger::pages))
                .apply(i, Ledger::new));
    }

    private static final String ROOT = "seamkit:components";
    private static final String UNKNOWN_ID = "gone_mod:x";
    private static final String OTHER_MOD_KEY = "other_mod";
    private static final String LABEL_DEFAULT = "untitled";

    static final DataComponentType<Ledger> LEDGER =
            Components.register(Ids.of("seamkit_nbtsafety", "ledger"), b -> b.persistent(Ledger.CODEC));
    static final DataComponentType<String> TEXT =
            Components.register(Ids.of("seamkit_nbtsafety", "text"), b -> b.persistent(Codec.STRING));
    static final DataComponentType<String> LABEL =
            Components.register(Ids.of("seamkit_nbtsafety", "label"), b -> b.persistent(Codec.STRING));

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Components.registerDefault(Items.PAPER, LABEL, LABEL_DEFAULT);
    }

    @Test
    void unknownComponentIdSurvivesSave() {
        ItemStack stack = new ItemStack(Items.PAPER);
        CompoundTag tag = new CompoundTag();
        tag.put(OTHER_MOD_KEY, otherModData());
        CompoundTag comps = new CompoundTag();
        comps.put(UNKNOWN_ID, IntTag.valueOf(5));
        tag.put(ROOT, comps);
        stack.setTag(tag);
        Ledger ledger = new Ledger("accounts", 12);

        Components.set(stack, TEXT, "hello");
        assertUnknownAndOtherKept(stack, "after setting the text");
        Components.set(stack, LEDGER, ledger);
        assertUnknownAndOtherKept(stack, "after setting the ledger");
        Components.remove(stack, TEXT);
        assertUnknownAndOtherKept(stack, "after removing the text");
        assertNull(Components.get(stack, TEXT), "the removed text came back");

        // Round trip while the ledger is still set.
        ItemStack loaded = ItemStack.of(stack.save(new CompoundTag()));
        assertUnknownAndOtherKept(loaded, "after a save and load with the ledger set");
        assertEquals(ledger, Components.get(loaded, LEDGER), "the ledger was lost by the save and load");
        assertNull(Components.get(loaded, TEXT), "the removed text came back after the save and load");

        Components.remove(stack, LEDGER);
        assertUnknownAndOtherKept(stack, "after removing the ledger too");
        CompoundTag onlyUnknown = new CompoundTag();
        onlyUnknown.put(UNKNOWN_ID, IntTag.valueOf(5));
        assertEquals(onlyUnknown, stack.getTag().getCompound(ROOT),
                "with every kit value removed, only the unknown id should be left in " + ROOT);

        // Round trip at the end, with no kit value left.
        ItemStack end = ItemStack.of(stack.save(new CompoundTag()));
        assertUnknownAndOtherKept(end, "after a save and load with no kit value left");
        assertEquals(onlyUnknown, end.getTag().getCompound(ROOT), "the save and load changed " + ROOT);
        assertNull(Components.get(end, LEDGER), "the removed ledger came back after the save and load");
        assertNull(Components.get(end, TEXT), "the removed text came back after the save and load");
    }

    @Test
    void itemSavedWithoutKitLoads() {
        CompoundTag display = new CompoundTag();
        display.putString("Name", "{\"text\":\"Old ledger\"}");
        CompoundTag oldTag = new CompoundTag();
        oldTag.put("display", display);
        oldTag.put(OTHER_MOD_KEY, otherModData());
        CompoundTag tagged = stackCompound("minecraft:paper", 2, oldTag);
        CompoundTag tagless = stackCompound("minecraft:paper", 5, null);

        ItemStack withTag = ItemStack.of(tagged.copy());
        assertTrue(withTag.is(Items.PAPER), "the tagged stack loaded as " + withTag);
        assertEquals(2, withTag.getCount(), "the tagged stack lost its count");
        assertReadsGiveDefaults(withTag);
        assertEquals(oldTag, withTag.getTag(), "reading components rewrote the old stack's tag");
        assertEquals(tagged, withTag.save(new CompoundTag()), "the old stack did not save back as it was loaded");

        ItemStack withoutTag = ItemStack.of(tagless.copy());
        assertTrue(withoutTag.is(Items.PAPER), "the tagless stack loaded as " + withoutTag);
        assertEquals(5, withoutTag.getCount(), "the tagless stack lost its count");
        assertReadsGiveDefaults(withoutTag);
        assertNull(withoutTag.getTag(), "reading components gave the tagless stack a tag");
        assertEquals(tagless, withoutTag.save(new CompoundTag()), "the tagless stack did not save back as loaded");
    }

    @Test
    void dataSurvivesKitRemoval() throws IOException {
        ItemStack stack = new ItemStack(Items.PAPER, 3);
        CompoundTag tag = new CompoundTag();
        tag.put(OTHER_MOD_KEY, otherModData());
        CompoundTag comps = new CompoundTag();
        comps.put(UNKNOWN_ID, IntTag.valueOf(5));
        tag.put(ROOT, comps);
        stack.setTag(tag);
        Ledger ledger = new Ledger("stock", 40);
        Components.set(stack, LEDGER, ledger);
        Components.set(stack, TEXT, "kept");
        Components.set(stack, LABEL, "named");
        CompoundTag saved = stack.save(new CompoundTag());
        CompoundTag savedComps = saved.getCompound("tag").getCompound(ROOT);
        List<String> ids = List.of(LEDGER.id().toString(), TEXT.id().toString(), LABEL.id().toString(), UNKNOWN_ID);
        for (String id : ids) {
            assertTrue(savedComps.contains(id), "the saved stack lacks " + id + " before the kit is removed: " + saved);
        }
        byte[] componentsBefore = bytes(savedComps);

        // A world saved and loaded with the kit removed: bytes on disk, a plain load and save, bytes again. Both
        // byte sides are taken from what ItemStack.save hands to the disk: CompoundTag is a HashMap, so a compound
        // parsed from bytes can iterate its keys in another order than a saved copy with the same content.
        CompoundTag fromDisk = fromBytes(bytes(saved));
        CompoundTag resaved = ItemStack.of(fromDisk).save(new CompoundTag());
        CompoundTag reloaded = fromBytes(bytes(resaved));
        byte[] componentsAfter = bytes(resaved.getCompound("tag").getCompound(ROOT));
        assertArrayEquals(componentsBefore, componentsAfter,
                ROOT + " changed through a save and load without the kit: " + resaved);
        assertArrayEquals(bytes(saved), bytes(resaved),
                "the saved stack's bytes changed through a save and load without the kit: " + resaved);
        assertEquals(saved, reloaded, "the stack changed through a save and load without the kit: " + reloaded);

        // The kit comes back: every value reads again.
        ItemStack reinstalled = ItemStack.of(reloaded);
        assertEquals(ledger, Components.get(reinstalled, LEDGER), "the ledger was lost while the kit was removed");
        assertEquals("kept", Components.get(reinstalled, TEXT), "the text was lost while the kit was removed");
        assertEquals("named", Components.get(reinstalled, LABEL), "the label was lost while the kit was removed");
        CompoundTag reinstalledComps = reinstalled.getTag().getCompound(ROOT);
        assertEquals(IntTag.valueOf(5), reinstalledComps.get(UNKNOWN_ID),
                "the unknown id was lost while the kit was removed: " + reinstalledComps);
        assertEquals(otherModData(), reinstalled.getTag().get(OTHER_MOD_KEY),
                "the other mod's key was lost while the kit was removed: " + reinstalled.getTag());
    }

    /** Another mod's own top-level data, which the kit must never touch. */
    private static CompoundTag otherModData() {
        CompoundTag data = new CompoundTag();
        data.putInt("k", 1);
        return data;
    }

    /** A stack compound the way vanilla 1.20.1 saves it; a null tag leaves the {@code tag} key out. */
    private static CompoundTag stackCompound(String id, int count, CompoundTag tag) {
        CompoundTag stack = new CompoundTag();
        stack.put("id", StringTag.valueOf(id));
        stack.put("Count", ByteTag.valueOf((byte) count));
        if (tag != null) {
            stack.put("tag", tag.copy());
        }
        return stack;
    }

    private static void assertUnknownAndOtherKept(ItemStack stack, String when) {
        CompoundTag tag = stack.getTag();
        assertTrue(tag != null && tag.contains(ROOT, Tag.TAG_COMPOUND), ROOT + " was dropped " + when + ": " + tag);
        assertEquals(IntTag.valueOf(5), tag.getCompound(ROOT).get(UNKNOWN_ID),
                "the unknown id " + UNKNOWN_ID + " was lost or changed " + when + ": " + tag);
        assertEquals(otherModData(), tag.get(OTHER_MOD_KEY),
                "the other mod's key was lost or changed " + when + ": " + tag);
    }

    /** Reads every test type: the defaulted label gives its default, the others give nothing. */
    private static void assertReadsGiveDefaults(ItemStack stack) {
        assertEquals(LABEL_DEFAULT, Components.get(stack, LABEL), "the label should read as the item default");
        assertTrue(Components.has(stack, LABEL), "has should agree with the label default");
        assertEquals(LABEL_DEFAULT, Components.getOrDefault(stack, LABEL, "fallback"),
                "getOrDefault should give the item default, not the fallback");
        assertNull(Components.get(stack, TEXT), "a type with no default should read as null");
        assertFalse(Components.has(stack, TEXT), "has should be false for a type with no value and no default");
        assertEquals("fallback", Components.getOrDefault(stack, TEXT, "fallback"),
                "getOrDefault should give the fallback for a type with no value and no default");
        assertNull(Components.get(stack, LEDGER), "the ledger has no default and should read as null");
    }

    private static byte[] bytes(CompoundTag tag) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DataOutputStream data = new DataOutputStream(out)) {
            NbtIo.write(tag, data);
        }
        return out.toByteArray();
    }

    private static CompoundTag fromBytes(byte[] bytes) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            return NbtIo.read(in);
        }
    }
}
