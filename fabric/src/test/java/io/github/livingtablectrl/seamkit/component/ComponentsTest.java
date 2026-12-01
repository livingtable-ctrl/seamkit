package io.github.livingtablectrl.seamkit.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.compat.Ids;
import io.netty.buffer.Unpooled;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ComponentsTest {
    record Note(String text, int pages) {
        static final Codec<Note> CODEC = RecordCodecBuilder.create(i -> i.group(
                        Codec.STRING.fieldOf("text").forGetter(Note::text),
                        Codec.INT.fieldOf("pages").forGetter(Note::pages))
                .apply(i, Note::new));
    }

    private static final String ROOT = "seamkit:components";
    private static final Note DEFAULT_NOTE = new Note("", 0);
    private static final java.util.function.Function<String, DataResult<String>> NON_EMPTY =
            s -> s.isEmpty() ? DataResult.error(() -> "empty is not allowed") : DataResult.success(s);

    static final DataComponentType<Note> NOTE =
            Components.register(Ids.of("seamkit_test", "note"), b -> b.persistent(Note.CODEC));
    static final DataComponentType<String> TEXT =
            Components.register(Ids.of("seamkit_test", "text"), b -> b.persistent(Codec.STRING));
    static final DataComponentType<Integer> COUNT =
            Components.register(Ids.of("seamkit_test", "count"), b -> b.persistent(Codec.INT));
    static final DataComponentType<String> NO_STREAM =
            Components.register(Ids.of("seamkit_test", "no_stream"), b -> b.persistent(Codec.STRING).cacheEncoding());
    static final StreamCodec<RegistryFriendlyByteBuf, String> CUSTOM_STREAM = ByteBufCodecs.STRING_UTF8.cast();
    static final DataComponentType<String> WITH_STREAM = Components.register(
            Ids.of("seamkit_test", "with_stream"),
            b -> b.persistent(Codec.STRING).networkSynchronized(CUSTOM_STREAM));
    static final DataComponentType<String> FAILS_ENCODE = Components.register(
            Ids.of("seamkit_test", "fails_encode"),
            b -> b.persistent(Codec.STRING.flatXmap(NON_EMPTY, NON_EMPTY)));

    private static RegistryAccess access;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        access = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        Components.registerDefault(Items.PAPER, NOTE, DEFAULT_NOTE);
    }

    private static CompoundTag components(ItemStack stack) {
        return stack.getTag().getCompound(ROOT);
    }

    @Test
    void setGetRoundTrip() {
        ItemStack paper = new ItemStack(Items.PAPER);
        Components.set(paper, NOTE, new Note("hi", 2));
        assertTrue(paper.getTag().getCompound("seamkit:components").contains("seamkit_test:note"));
        assertFalse(paper.getTag().contains("seamkit_test:note"), "never at the top level");
        assertEquals(new Note("hi", 2), Components.get(paper, NOTE));
    }

    @Test
    void defaultIsReturnedButNeverWritten() {
        ItemStack paper = new ItemStack(Items.PAPER);
        assertEquals(DEFAULT_NOTE, Components.get(paper, NOTE));
        assertNull(paper.getTag());
    }

    @Test
    void settingDefaultRemovesOnlyThatKey() {
        ItemStack paper = new ItemStack(Items.PAPER);
        CompoundTag tag = new CompoundTag();
        tag.put("other_mod:x", IntTag.valueOf(1));
        CompoundTag comps = new CompoundTag();
        comps.put("gone_mod:y", StringTag.valueOf("kept"));
        tag.put(ROOT, comps);
        paper.setTag(tag);
        Components.set(paper, NOTE, new Note("a", 1));
        assertTrue(components(paper).contains("seamkit_test:note"));

        Components.set(paper, NOTE, DEFAULT_NOTE);
        CompoundTag expected = new CompoundTag();
        expected.put("other_mod:x", IntTag.valueOf(1));
        CompoundTag expectedComps = new CompoundTag();
        expectedComps.put("gone_mod:y", StringTag.valueOf("kept"));
        expected.put(ROOT, expectedComps);
        assertEquals(expected, paper.getTag());

        // Only the note, nothing else: the whole tag disappears.
        ItemStack solo = new ItemStack(Items.PAPER);
        Components.set(solo, NOTE, new Note("a", 1));
        Components.set(solo, NOTE, DEFAULT_NOTE);
        assertNull(solo.getTag());

        // Note plus another mod's key, no unknown ids: the emptied compound goes, the other key stays.
        ItemStack other = new ItemStack(Items.PAPER);
        CompoundTag t = new CompoundTag();
        t.put("other_mod:x", IntTag.valueOf(1));
        other.setTag(t);
        Components.set(other, NOTE, new Note("a", 1));
        Components.set(other, NOTE, DEFAULT_NOTE);
        CompoundTag only = new CompoundTag();
        only.put("other_mod:x", IntTag.valueOf(1));
        assertEquals(only, other.getTag());
    }

    @Test
    void stacksStillStackAfterRoundTrip() {
        ItemStack paper = new ItemStack(Items.PAPER);
        Components.set(paper, NOTE, new Note("x", 1));
        Components.set(paper, NOTE, DEFAULT_NOTE);
        assertTrue(ItemStack.isSameItemSameTags(paper, new ItemStack(Items.PAPER)));
    }

    @Test
    void corruptValueReturnsDefaultAndKeepsTag() {
        ItemStack paper = new ItemStack(Items.PAPER);
        CompoundTag comps = new CompoundTag();
        comps.put("seamkit_test:note", StringTag.valueOf("garbage"));
        paper.getOrCreateTag().put(ROOT, comps);
        assertEquals(DEFAULT_NOTE, Components.get(paper, NOTE));
        assertEquals(StringTag.valueOf("garbage"), components(paper).get("seamkit_test:note"));
        // No default registered for sticks: the corrupt value reads as absent.
        ItemStack stick = new ItemStack(Items.STICK);
        CompoundTag comps2 = new CompoundTag();
        comps2.put("seamkit_test:note", StringTag.valueOf("garbage"));
        stick.getOrCreateTag().put(ROOT, comps2);
        assertNull(Components.get(stick, NOTE));
        assertFalse(Components.has(stick, NOTE));
        assertEquals(StringTag.valueOf("garbage"), components(stick).get("seamkit_test:note"));
    }

    @Test
    void duplicateIdThrows() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> Components.<Note>register(Ids.of("seamkit_test", "note"), b -> b.persistent(Note.CODEC)));
        assertTrue(e.getMessage().contains("seamkit_test:note"), e.getMessage());
        assertEquals("Duplicate data component id: seamkit_test:note", e.getMessage());
    }

    @Test
    void buildWithoutPersistentThrows() {
        IllegalStateException e =
                assertThrows(IllegalStateException.class, () -> DataComponentType.<String>builder().build());
        assertEquals("component type needs a persistent codec", e.getMessage());
    }

    @Test
    void unregisteredTypeHasNoId() {
        DataComponentType<String> loose =
                DataComponentType.<String>builder().persistent(Codec.STRING).build();
        assertThrows(IllegalStateException.class, loose::id);
        assertSame(Codec.STRING, loose.codec());
    }

    @Test
    void idAndCodecAccessors() {
        assertEquals(Ids.of("seamkit_test", "note"), NOTE.id());
        assertSame(Note.CODEC, NOTE.codec());
        assertSame(Note.CODEC, NOTE.codecOrThrow());
        assertFalse(NOTE.isTransient());
    }

    @Test
    void updateAppliesFunction() {
        ItemStack stick = new ItemStack(Items.STICK);
        Components.update(stick, COUNT, 0, n -> n + 1);
        Components.update(stick, COUNT, 0, n -> n + 1);
        assertEquals(2, Components.get(stick, COUNT));
        Components.update(stick, TEXT, "a", 3, (s, n) -> s.repeat(n));
        assertEquals("aaa", Components.get(stick, TEXT));
    }

    @Test
    void copyCopiesOnlyThatKey() {
        ItemStack from = new ItemStack(Items.STICK);
        Components.set(from, COUNT, 5);
        Components.set(from, TEXT, "t");
        from.getTag().putInt("other_mod:x", 9);
        ItemStack to = new ItemStack(Items.STICK);
        Components.copy(from, to, COUNT);
        assertEquals(5, Components.get(to, COUNT));
        assertNull(Components.get(to, TEXT));
        assertFalse(to.getTag().contains("other_mod:x"));
        assertEquals("t", Components.get(from, TEXT));
    }

    @Test
    void copyAppliesDefaultElision() {
        // A stored value equal to the target default, on a source without that default: not a raw copy.
        ItemStack from = new ItemStack(Items.STICK);
        Components.set(from, NOTE, DEFAULT_NOTE);
        assertTrue(components(from).contains("seamkit_test:note"));
        ItemStack to = new ItemStack(Items.PAPER);
        Components.set(to, NOTE, new Note("old", 1));
        Components.copy(from, to, NOTE);
        assertNull(to.getTag(), "the copied value equals to's default, so the key is removed");
        assertTrue(components(from).contains("seamkit_test:note"), "from is unchanged");

        // A corrupt source sub-tag is never copied raw: the decoded default is written (or elided) instead.
        ItemStack corrupt = new ItemStack(Items.PAPER);
        CompoundTag comps = new CompoundTag();
        comps.put("seamkit_test:note", StringTag.valueOf("garbage"));
        corrupt.getOrCreateTag().put(ROOT, comps);
        ItemStack target = new ItemStack(Items.STICK);
        Components.copy(corrupt, target, NOTE);
        assertEquals(DEFAULT_NOTE, Components.get(target, NOTE));
        assertFalse(target.getTag() != null && target.getTag().toString().contains("garbage"));
        assertEquals(StringTag.valueOf("garbage"), components(corrupt).get("seamkit_test:note"));
    }

    @Test
    void sameComponentsTreatsNullAndEmptyEqual() {
        ItemStack a = new ItemStack(Items.STICK);
        ItemStack b = new ItemStack(Items.STICK);
        b.setTag(new CompoundTag());
        assertTrue(Components.sameComponents(a, b));
        b.getTag().put(ROOT, new CompoundTag());
        assertTrue(Components.sameComponents(a, b));
        Components.set(a, COUNT, 1);
        assertFalse(Components.sameComponents(a, b));
        Components.set(b, COUNT, 1);
        assertTrue(Components.sameComponents(a, b));
    }

    @Test
    void snapshotIsDeepCopyOrEmpty() {
        ItemStack stick = new ItemStack(Items.STICK);
        assertEquals(new CompoundTag(), Components.snapshot(stick));
        Components.set(stick, COUNT, 1);
        CompoundTag snap = Components.snapshot(stick);
        assertNotSame(stick.getTag(), snap);
        assertEquals(stick.getTag(), snap);
        Components.set(stick, COUNT, 2);
        assertEquals(1, snap.getCompound(ROOT).getInt("seamkit_test:count"));
    }

    @Test
    void hasAndRemove() {
        ItemStack stick = new ItemStack(Items.STICK);
        assertFalse(Components.has(stick, COUNT));
        Components.set(stick, COUNT, 4);
        assertTrue(Components.has(stick, COUNT));
        assertEquals(4, Components.remove(stick, COUNT));
        assertFalse(Components.has(stick, COUNT));
        assertNull(stick.getTag());
        assertEquals(7, Components.getOrDefault(stick, COUNT, 7));
        assertTrue(Components.has(new ItemStack(Items.PAPER), NOTE), "defaults count");
    }

    @Test
    void unknownIdsSurviveWrites() {
        ItemStack stick = new ItemStack(Items.STICK);
        CompoundTag comps = new CompoundTag();
        comps.put("gone_mod:y", StringTag.valueOf("keep me"));
        CompoundTag tag = new CompoundTag();
        tag.put(ROOT, comps);
        tag.put("other_mod:x", IntTag.valueOf(1));
        stick.setTag(tag);
        Components.set(stick, COUNT, 3);
        Components.set(stick, TEXT, "hello");
        Components.remove(stick, COUNT);
        Components.set(stick, TEXT, "again");
        Components.remove(stick, TEXT);
        assertEquals(StringTag.valueOf("keep me"), components(stick).get("gone_mod:y"));
        assertEquals(1, stick.getTag().getInt("other_mod:x"));
        assertEquals(1, components(stick).size());
    }

    @Test
    void nonCompoundStorageIsNeverOverwritten() {
        ItemStack stick = new ItemStack(Items.STICK);
        stick.getOrCreateTag().put(ROOT, StringTag.valueOf("not a compound"));
        assertNull(Components.get(stick, COUNT));
        assertEquals(3, Components.getOrDefault(stick, COUNT, 3));
        assertFalse(Components.has(stick, COUNT));
        IllegalStateException e =
                assertThrows(IllegalStateException.class, () -> Components.set(stick, COUNT, 1));
        assertTrue(e.getMessage().contains(ROOT), e.getMessage());
        assertThrows(IllegalStateException.class, () -> Components.remove(stick, COUNT));
        assertEquals(StringTag.valueOf("not a compound"), stick.getTag().get(ROOT));
        assertEquals(1, stick.getTag().size());
    }

    @Test
    void emptyStackIsNeverTouched() {
        ItemStack empty = ItemStack.EMPTY;
        assertNull(Components.get(empty, NOTE));
        assertEquals(9, Components.getOrDefault(empty, COUNT, 9));
        assertFalse(Components.has(empty, NOTE));
        assertNull(Components.set(empty, COUNT, 1));
        assertNull(Components.remove(empty, COUNT));
        assertNull(Components.update(empty, COUNT, 0, n -> n + 1));
        Components.copy(new ItemStack(Items.STICK), empty, COUNT);
        assertNull(ItemStack.EMPTY.getTag());
        assertEquals(new CompoundTag(), Components.snapshot(empty));
        ItemStack zero = new ItemStack(Items.STICK, 0);
        assertNull(Components.set(zero, COUNT, 1));
        assertNull(zero.getTag());
    }

    @Test
    void setReturnsPreviousValue() {
        ItemStack paper = new ItemStack(Items.PAPER);
        assertEquals(DEFAULT_NOTE, Components.set(paper, NOTE, new Note("a", 1)), "default counts as previous");
        assertEquals(new Note("a", 1), Components.set(paper, NOTE, new Note("b", 2)));
        assertEquals(new Note("b", 2), Components.set(paper, NOTE, null));
        ItemStack stick = new ItemStack(Items.STICK);
        assertNull(Components.set(stick, COUNT, 1));
        assertEquals(1, Components.update(stick, COUNT, 0, n -> n + 1));
    }

    @Test
    void encodeFailureThrowsNamingId() {
        ItemStack stick = new ItemStack(Items.STICK);
        IllegalArgumentException e =
                assertThrows(IllegalArgumentException.class, () -> Components.set(stick, FAILS_ENCODE, ""));
        assertTrue(e.getMessage().contains("seamkit_test:fails_encode"), e.getMessage());
        assertNull(stick.getTag(), "a failed write leaves the tag untouched");
    }

    @Test
    void maxSizeValueRoundTrip() throws IOException {
        String big = "a".repeat(65535);
        ItemStack stick = new ItemStack(Items.STICK);
        Components.set(stick, TEXT, big);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtIo.write(stick.getTag(), new DataOutputStream(bytes));
        CompoundTag read = NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        ItemStack reloaded = new ItemStack(Items.STICK);
        reloaded.setTag(read);
        assertEquals(big, Components.get(reloaded, TEXT));
    }

    @Test
    void streamCodecDefaultsToCodec() {
        StreamCodec<RegistryFriendlyByteBuf, String> codec = NO_STREAM.streamCodec();
        assertNotNull(codec);
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        codec.encode(buf, "round trip");
        assertEquals("round trip", codec.decode(buf));
        assertSame(CUSTOM_STREAM, WITH_STREAM.streamCodec());
    }

    @Test
    void emptyValueRoundTrip() throws IOException {
        ItemStack stick = new ItemStack(Items.STICK);
        Components.set(stick, TEXT, "");
        Components.set(stick, COUNT, 0);
        Components.set(stick, NOTE, DEFAULT_NOTE);
        for (String id : new String[] {"seamkit_test:text", "seamkit_test:count", "seamkit_test:note"}) {
            assertTrue(components(stick).contains(id), id);
        }
        assertEquals("", Components.get(stick, TEXT));
        assertEquals(0, Components.get(stick, COUNT));
        assertEquals(DEFAULT_NOTE, Components.get(stick, NOTE));

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtIo.write(stick.getTag(), new DataOutputStream(bytes));
        CompoundTag read = NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        ItemStack reloaded = new ItemStack(Items.STICK);
        reloaded.setTag(read);
        assertEquals("", Components.get(reloaded, TEXT));
        assertEquals(0, Components.get(reloaded, COUNT));
        assertEquals(DEFAULT_NOTE, Components.get(reloaded, NOTE));
        assertTrue(components(reloaded).contains("seamkit_test:text"));
    }

    @Test
    void damageableItemStillStacks() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        Components.set(sword, COUNT, 5);
        assertTrue(sword.getTag().contains(ROOT));
        Components.set(sword, COUNT, null);
        assertFalse(sword.getTag() != null && sword.getTag().contains(ROOT));
        assertTrue(sword.getTag().contains("Damage"));
        assertTrue(ItemStack.isSameItemSameTags(sword, new ItemStack(Items.DIAMOND_SWORD)));

        ItemStack axe = new ItemStack(Items.DIAMOND_AXE);
        Components.registerDefault(Items.DIAMOND_AXE, COUNT, 1);
        Components.set(axe, COUNT, 9);
        Components.set(axe, COUNT, 1);
        assertFalse(axe.getTag().contains(ROOT));
        assertTrue(axe.getTag().contains("Damage"));
        assertTrue(ItemStack.isSameItemSameTags(axe, new ItemStack(Items.DIAMOND_AXE)));
    }

    @Test
    void registerDefaultRejectsBadInput() {
        assertThrows(NullPointerException.class, () -> Components.registerDefault(Items.STICK, COUNT, null));
        DataComponentType<Integer> loose =
                DataComponentType.<Integer>builder().persistent(Codec.INT).build();
        assertThrows(IllegalStateException.class, () -> Components.registerDefault(Items.STICK, loose, 1));
    }

    @Test
    void unregisteredTypeFailsConsistently() {
        DataComponentType<Integer> loose =
                DataComponentType.<Integer>builder().persistent(Codec.INT).build();
        ItemStack fresh = new ItemStack(Items.STICK);
        ItemStack withCompound = new ItemStack(Items.STICK);
        Components.set(withCompound, COUNT, 1);
        for (ItemStack stack : new ItemStack[] {fresh, withCompound, ItemStack.EMPTY}) {
            assertThrows(IllegalStateException.class, () -> Components.get(stack, loose));
            assertThrows(IllegalStateException.class, () -> Components.getOrDefault(stack, loose, 1));
            assertThrows(IllegalStateException.class, () -> Components.has(stack, loose));
            assertThrows(IllegalStateException.class, () -> Components.set(stack, loose, 1));
            assertThrows(IllegalStateException.class, () -> Components.remove(stack, loose));
            assertThrows(IllegalStateException.class, () -> Components.update(stack, loose, 0, n -> n + 1));
            assertThrows(IllegalStateException.class, () -> Components.copy(stack, new ItemStack(Items.STICK), loose));
        }
        assertNull(fresh.getTag());
    }
}
