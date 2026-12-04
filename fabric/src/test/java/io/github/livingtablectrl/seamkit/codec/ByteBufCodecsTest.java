package io.github.livingtablectrl.seamkit.codec;

import static io.github.livingtablectrl.seamkit.codec.CodecAssertions.assertRoundTrip;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.EndTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

class ByteBufCodecsTest {
    private static String repeat(int n) {
        return "a".repeat(n);
    }

    @Test
    void primitivesRoundTrip() {
        assertRoundTrip(ByteBufCodecs.BOOL, true);
        assertRoundTrip(ByteBufCodecs.BOOL, false);
        for (byte b : new byte[] {0, -1, Byte.MIN_VALUE, Byte.MAX_VALUE}) {
            assertRoundTrip(ByteBufCodecs.BYTE, b);
        }
        for (short s : new short[] {0, -1, Short.MIN_VALUE, Short.MAX_VALUE}) {
            assertRoundTrip(ByteBufCodecs.SHORT, s);
        }
        for (int i : new int[] {0, -1, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            assertRoundTrip(ByteBufCodecs.INT, i);
        }
        for (float f : new float[] {0f, -0.0f, Float.MIN_VALUE, Float.MAX_VALUE, Float.NaN,
                Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            assertRoundTrip(ByteBufCodecs.FLOAT, f);
        }
        for (double d : new double[] {0d, -0.0d, Double.MIN_VALUE, Double.MAX_VALUE, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertRoundTrip(ByteBufCodecs.DOUBLE, d);
        }
    }

    @Test
    void varIntBounds() {
        for (int i : new int[] {0, -1, Integer.MAX_VALUE, Integer.MIN_VALUE, 127, 128}) {
            assertRoundTrip(ByteBufCodecs.VAR_INT, i);
        }
    }

    @Test
    void varLongBounds() {
        for (long l : new long[] {0L, -1L, Long.MAX_VALUE, Long.MIN_VALUE, 127L, 128L}) {
            assertRoundTrip(ByteBufCodecs.VAR_LONG, l);
        }
    }

    @Test
    void stringAtMaxLength() {
        assertRoundTrip(ByteBufCodecs.STRING_UTF8, repeat(32767));
        assertRoundTrip(ByteBufCodecs.STRING_UTF8, "héllo 世界");
        assertRoundTrip(ByteBufCodecs.stringUtf8(5), "12345");
    }

    @Test
    void stringOverMaxThrows() {
        ByteBuf buf = Unpooled.buffer();
        assertThrows(EncoderException.class, () -> ByteBufCodecs.STRING_UTF8.encode(buf, repeat(32768)));
        assertThrows(EncoderException.class, () -> ByteBufCodecs.stringUtf8(5).encode(buf, "123456"));

        // Decoding a string that was written with a larger limit than the reader allows.
        ByteBuf wire = Unpooled.buffer();
        ByteBufCodecs.stringUtf8(40000).encode(wire, repeat(32768));
        assertThrows(DecoderException.class, () -> ByteBufCodecs.STRING_UTF8.decode(wire));
        buf.release();
        wire.release();
    }

    @Test
    void optionalEmptyAndPresent() {
        StreamCodec<ByteBuf, Optional<Integer>> codec = ByteBufCodecs.optional(ByteBufCodecs.VAR_INT);
        assertRoundTrip(codec, Optional.empty());
        assertRoundTrip(codec, Optional.of(42));
    }

    @Test
    void nestedListOfMaps() {
        StreamCodec<ByteBuf, Map<String, Integer>> inner = ByteBufCodecs.map(
                LinkedHashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.VAR_INT);
        StreamCodec<ByteBuf, List<Map<String, Integer>>> outer = inner.apply(ByteBufCodecs.list());
        Map<String, Integer> m1 = new LinkedHashMap<>();
        m1.put("a", 1);
        m1.put("b", 2);
        Map<String, Integer> m2 = new LinkedHashMap<>();
        m2.put("z", -5);
        assertRoundTrip(outer, List.of(m1, m2, new LinkedHashMap<>()));
    }

    @Test
    void emptyCollectionsRoundTrip() {
        assertRoundTrip(ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()), List.of());
        StreamCodec<ByteBuf, TreeMap<String, Integer>> map =
                ByteBufCodecs.map(i -> new TreeMap<>(), ByteBufCodecs.STRING_UTF8, ByteBufCodecs.INT);
        assertRoundTrip(map, new TreeMap<>());
        assertRoundTrip(ByteBufCodecs.STRING_UTF8, "");
        assertRoundTrip(ByteBufCodecs.BYTE_ARRAY, new byte[0], (e, a) -> assertArrayEquals(e, a));
    }

    @Test
    void byteArrayRoundTrip() {
        byte[] big = new byte[70000];
        for (int i = 0; i < big.length; i++) {
            big[i] = (byte) i;
        }
        assertRoundTrip(ByteBufCodecs.BYTE_ARRAY, new byte[] {1, -2, 3}, (e, a) -> assertArrayEquals(e, a));
        assertRoundTrip(ByteBufCodecs.BYTE_ARRAY, big, (e, a) -> assertArrayEquals(e, a));
    }

    enum Color { RED, GREEN, BLUE }

    @Test
    void idMapperRoundTrip() {
        StreamCodec<ByteBuf, Color> codec = ByteBufCodecs.idMapper(i -> Color.values()[i], Color::ordinal);
        for (Color c : Color.values()) {
            assertRoundTrip(codec, c);
        }
    }

    @Test
    void compoundTagRoundTrip() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("n", 5);
        tag.putString("s", "hi");
        CompoundTag nested = new CompoundTag();
        nested.putByte("b", (byte) 1);
        tag.put("nested", nested);
        assertRoundTrip(ByteBufCodecs.COMPOUND_TAG, tag);
        assertRoundTrip(ByteBufCodecs.COMPOUND_TAG, new CompoundTag());
    }

    @Test
    void compoundTagRejectsNull() {
        ByteBuf buf = Unpooled.buffer();
        assertThrows(EncoderException.class, () -> ByteBufCodecs.COMPOUND_TAG.encode(buf, null));
        // An end tag byte on the wire is a null compound for vanilla, which COMPOUND_TAG refuses to decode.
        buf.writeByte(0);
        assertThrows(DecoderException.class, () -> ByteBufCodecs.COMPOUND_TAG.decode(buf));
        buf.release();
    }

    @Test
    void optionalCompoundTagEmpty() {
        assertRoundTrip(ByteBufCodecs.OPTIONAL_COMPOUND_TAG, Optional.empty());
        CompoundTag tag = new CompoundTag();
        tag.putInt("k", 1);
        assertRoundTrip(ByteBufCodecs.OPTIONAL_COMPOUND_TAG, Optional.of(tag));
        // Empty is a single end-tag byte, the same as vanilla's null NBT.
        ByteBuf buf = Unpooled.buffer();
        ByteBufCodecs.OPTIONAL_COMPOUND_TAG.encode(buf, Optional.empty());
        assertEquals(1, buf.readableBytes());
        assertEquals(0, buf.readByte());
        buf.release();
    }

    /** A compound holding a string of 40000 two-byte characters (80000 UTF-8 bytes) inside a nested list. */
    private static CompoundTag overLongNested() {
        CompoundTag inner = new CompoundTag();
        inner.putString("big", "\u00e9".repeat(40000));
        ListTag list = new ListTag();
        list.add(inner);
        CompoundTag middle = new CompoundTag();
        middle.put("list", list);
        CompoundTag outer = new CompoundTag();
        outer.putInt("n", 1);
        outer.put("middle", middle);
        return outer;
    }

    /** A compound holding one string of exactly 65535 UTF-8 bytes, the most NBT can hold. */
    private static CompoundTag atLimit() {
        CompoundTag tag = new CompoundTag();
        tag.putString("max", "a".repeat(65535));
        return tag;
    }

    /** Encoding must throw naming the byte count and the limit, and must not write a single byte. */
    private static <V> void assertRejectsOverLong(StreamCodec<ByteBuf, V> codec, V value) {
        assertRejectsOverLong(codec, value, 80000);
    }

    private static <V> void assertRejectsOverLong(StreamCodec<ByteBuf, V> codec, V value, long bytes) {
        ByteBuf buf = Unpooled.buffer();
        try {
            EncoderException e = assertThrows(EncoderException.class, () -> codec.encode(buf, value));
            assertTrue(e.getMessage().contains(bytes + " UTF-8 bytes"), e.getMessage());
            assertTrue(e.getMessage().contains("65535"), e.getMessage());
            assertEquals(0, buf.writerIndex(), "nothing may be written before the error");
        } finally {
            buf.release();
        }
    }

    /** A compound whose nested compound has a key of 70000 one-byte characters. */
    private static CompoundTag overLongKey() {
        CompoundTag inner = new CompoundTag();
        inner.putInt("k".repeat(70000), 1);
        CompoundTag outer = new CompoundTag();
        outer.put("inner", inner);
        return outer;
    }

    @Test
    void tagRejectsOverLongStrings() {
        assertRejectsOverLong(ByteBufCodecs.TAG, overLongNested());
        assertRejectsOverLong(ByteBufCodecs.TAG, StringTag.valueOf("\u00e9".repeat(40000)));
        assertRejectsOverLong(ByteBufCodecs.TAG, overLongKey(), 70000);
        assertRoundTrip(ByteBufCodecs.TAG, atLimit());
    }

    @Test
    void compoundTagRejectsOverLongStrings() {
        assertRejectsOverLong(ByteBufCodecs.COMPOUND_TAG, overLongNested());
        assertRejectsOverLong(ByteBufCodecs.COMPOUND_TAG, overLongKey(), 70000);
        assertRoundTrip(ByteBufCodecs.COMPOUND_TAG, atLimit());
    }

    /**
     * Pins the byte counting to writeUTF's modified UTF-8: NUL takes 2 bytes, U+0800 and up 3, and a supplementary
     * character is a surrogate pair of 3 bytes each.
     */
    @Test
    void nbtStringLimitCountsModifiedUtf8() {
        String nulsAtLimit = "\u0000".repeat(32767) + "a";
        assertRoundTrip(ByteBufCodecs.TAG, StringTag.valueOf(nulsAtLimit));
        assertRejectsOverLong(ByteBufCodecs.TAG, StringTag.valueOf("\u0000".repeat(32768)), 65536);

        String eurosAtLimit = "\u20ac".repeat(21845);
        assertRoundTrip(ByteBufCodecs.TAG, StringTag.valueOf(eurosAtLimit));
        assertRejectsOverLong(ByteBufCodecs.TAG, StringTag.valueOf(eurosAtLimit + "a"), 65536);

        String pairs = "\ud83d\ude00".repeat(10922);
        assertRoundTrip(ByteBufCodecs.TAG, StringTag.valueOf(pairs + "abc"));
        assertRejectsOverLong(ByteBufCodecs.TAG, StringTag.valueOf(pairs + "abcd"), 65536);
    }

    @Test
    void optionalCompoundTagRejectsOverLongStrings() {
        assertRejectsOverLong(ByteBufCodecs.OPTIONAL_COMPOUND_TAG, Optional.of(overLongNested()));
        assertRejectsOverLong(ByteBufCodecs.OPTIONAL_COMPOUND_TAG, Optional.of(overLongKey()), 70000);
        assertRoundTrip(ByteBufCodecs.OPTIONAL_COMPOUND_TAG, Optional.of(atLimit()));
    }

    /** Writes var-int, var-long, string, byte array and compound through the buffer and reads them back. */
    private static byte[] encodeSample(ByteBuf buf) {
        CompoundTag compound = new CompoundTag();
        compound.putString("k", "v");
        ByteBufCodecs.VAR_INT.encode(buf, 300);
        ByteBufCodecs.VAR_LONG.encode(buf, 1L << 40);
        ByteBufCodecs.STRING_UTF8.encode(buf, "héllo");
        ByteBufCodecs.BYTE_ARRAY.encode(buf, new byte[] {1, 2, 3});
        ByteBufCodecs.COMPOUND_TAG.encode(buf, compound);
        byte[] bytes = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), bytes);
        assertEquals(300, ByteBufCodecs.VAR_INT.decode(buf));
        assertEquals(1L << 40, ByteBufCodecs.VAR_LONG.decode(buf));
        assertEquals("héllo", ByteBufCodecs.STRING_UTF8.decode(buf));
        assertArrayEquals(new byte[] {1, 2, 3}, ByteBufCodecs.BYTE_ARRAY.decode(buf));
        assertEquals(compound, ByteBufCodecs.COMPOUND_TAG.decode(buf));
        assertEquals(0, buf.readableBytes());
        return bytes;
    }

    @Test
    void plainAndFriendlyBuffersEncodeIdentically() {
        byte[] plain = encodeSample(Unpooled.buffer());
        byte[] friendly = encodeSample(new FriendlyByteBuf(Unpooled.buffer()));
        byte[] registry = encodeSample(new RegistryFriendlyByteBuf(
                Unpooled.buffer(), RegistryAccess.EMPTY));
        assertArrayEquals(plain, friendly);
        assertArrayEquals(plain, registry);
    }

    @Test
    void tagRoundTripsEveryKind() {
        ListTag list = new ListTag();
        list.add(IntTag.valueOf(1));
        list.add(IntTag.valueOf(2));
        CompoundTag compound = new CompoundTag();
        compound.putString("k", "v");
        for (Tag tag : new Tag[] {ByteTag.valueOf((byte) 3), StringTag.valueOf("text"),
                IntTag.valueOf(Integer.MIN_VALUE),
                list, new ListTag(), compound, new CompoundTag()}) {
            assertRoundTrip(ByteBufCodecs.TAG, tag);
        }
    }

    @Test
    void tagRejectsEndAndNull() {
        ByteBuf buf = Unpooled.buffer();
        assertThrows(EncoderException.class, () -> ByteBufCodecs.TAG.encode(buf, null));
        assertThrows(EncoderException.class, () -> ByteBufCodecs.TAG.encode(buf, EndTag.INSTANCE));
        buf.writeByte(0);
        assertThrows(DecoderException.class, () -> ByteBufCodecs.TAG.decode(buf));
        buf.clear();
        buf.writeByte(99); // unknown tag type id
        assertThrows(DecoderException.class, () -> ByteBufCodecs.TAG.decode(buf));
        buf.release();
    }

    record Rec(int n, String s) {
        static final Codec<Rec> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("n").forGetter(Rec::n),
                Codec.STRING.fieldOf("s").forGetter(Rec::s)).apply(i, Rec::new));
    }

    @Test
    void fromCodecRoundTrip() {
        assertRoundTrip(ByteBufCodecs.fromCodec(Codec.INT), 17);
        assertRoundTrip(ByteBufCodecs.fromCodec(BlockPos.CODEC), new BlockPos(1, -64, 300));
        assertRoundTrip(ByteBufCodecs.fromCodec(Rec.CODEC), new Rec(3, "three"));
    }

    @Test
    void fromCodecErrorsCarryCodecText() {
        StreamCodec<ByteBuf, Integer> ranged = ByteBufCodecs.fromCodec(Codec.intRange(0, 5));
        ByteBuf buf = Unpooled.buffer();
        EncoderException enc = assertThrows(EncoderException.class, () -> ranged.encode(buf, 9));
        assertTrue(enc.getMessage().contains("range"), enc.getMessage());

        // A string tag on the wire where the codec wants a number.
        ByteBufCodecs.TAG.encode(buf, StringTag.valueOf("nope"));
        DecoderException dec = assertThrows(DecoderException.class, () -> ranged.decode(buf));
        assertTrue(dec.getMessage() != null && !dec.getMessage().isEmpty());
        buf.release();
    }

    @Test
    void collectionOverMaxThrows() {
        StreamCodec<ByteBuf, List<Integer>> limited = ByteBufCodecs.collection(
                ArrayList::new, ByteBufCodecs.VAR_INT, 3);
        assertRoundTrip(limited, List.of(1, 2, 3));
        ByteBuf buf = Unpooled.buffer();
        assertThrows(EncoderException.class, () -> limited.encode(buf, List.of(1, 2, 3, 4)));

        // Decode: a count above max written by a more permissive codec.
        ByteBuf wire = Unpooled.buffer();
        ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()).encode(wire, List.of(1, 2, 3, 4));
        assertThrows(DecoderException.class, () -> limited.decode(wire));
        // A negative count is also rejected.
        ByteBuf neg = Unpooled.buffer();
        ByteBufCodecs.VAR_INT.encode(neg, -1);
        assertThrows(DecoderException.class, () -> limited.decode(neg));
        buf.release();
        wire.release();
        neg.release();
    }

    @Test
    void mapOverMaxThrows() {
        StreamCodec<ByteBuf, Map<Integer, Integer>> limited = ByteBufCodecs.map(
                LinkedHashMap::new, ByteBufCodecs.VAR_INT, ByteBufCodecs.VAR_INT, 1);
        Map<Integer, Integer> two = new LinkedHashMap<>();
        two.put(1, 1);
        two.put(2, 2);
        ByteBuf buf = Unpooled.buffer();
        assertThrows(EncoderException.class, () -> limited.encode(buf, two));
        ByteBuf wire = Unpooled.buffer();
        StreamCodec<ByteBuf, Map<Integer, Integer>> permissive =
                ByteBufCodecs.map(LinkedHashMap::new, ByteBufCodecs.VAR_INT, ByteBufCodecs.VAR_INT);
        permissive.encode(wire, two);
        assertThrows(DecoderException.class, () -> limited.decode(wire));
        buf.release();
        wire.release();
    }

    @Test
    void listWithMaxOperation() {
        StreamCodec<ByteBuf, List<Integer>> limited = ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(2));
        assertRoundTrip(limited, List.of(1, 2));
        assertThrows(EncoderException.class, () -> limited.encode(Unpooled.buffer(), List.of(1, 2, 3)));
    }

    private static <V> void assertTruncatedThrows(StreamCodec<ByteBuf, V> codec, V value) {
        assertTruncatedThrows(codec, value, DecoderException.class);
    }

    private static <V> void assertTruncatedThrows(
            StreamCodec<ByteBuf, V> codec, V value, Class<? extends RuntimeException> expected) {
        ByteBuf full = Unpooled.buffer();
        codec.encode(full, value);
        int len = full.readableBytes();
        assertTrue(len > 1, "need at least 2 bytes to truncate");
        for (int keep = 0; keep < len; keep++) {
            ByteBuf cut = Unpooled.buffer();
            cut.writeBytes(full, 0, keep);
            Consumer<ByteBuf> decode = codec::decode;
            assertThrows(expected, () -> decode.accept(cut), "keep=" + keep + " of " + len);
            cut.release();
        }
        full.release();
    }

    @Test
    void truncatedInputThrows() {
        assertTruncatedThrows(ByteBufCodecs.VAR_INT, 300);
        assertTruncatedThrows(ByteBufCodecs.INT, 123456, IndexOutOfBoundsException.class);
        assertTruncatedThrows(ByteBufCodecs.STRING_UTF8, "hello");
        assertTruncatedThrows(ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()), List.of(1000, 2000, 3000));
        CompoundTag tag = new CompoundTag();
        tag.putString("k", "value");
        assertTruncatedThrows(ByteBufCodecs.COMPOUND_TAG, tag);
        assertTruncatedThrows(ByteBufCodecs.TAG, StringTag.valueOf("value"));
        assertTruncatedThrows(ByteBufCodecs.OPTIONAL_COMPOUND_TAG, Optional.of(tag));
        assertTruncatedThrows(ByteBufCodecs.optional(ByteBufCodecs.VAR_INT), Optional.of(300));
        assertTruncatedThrows(ByteBufCodecs.VAR_LONG, Long.MAX_VALUE);
        assertTruncatedThrows(ByteBufCodecs.BYTE_ARRAY, new byte[] {1, 2, 3});
    }

    @Test
    void nbtOverQuotaThrows() {
        // A list of byte arrays whose declared total size is far above the 2 MiB read quota.
        ListTag big = new ListTag();
        for (int i = 0; i < 3; i++) {
            big.add(new net.minecraft.nbt.ByteArrayTag(new byte[1_000_000]));
        }
        CompoundTag tag = new CompoundTag();
        tag.put("big", big);
        ByteBuf wire = Unpooled.buffer();
        ByteBufCodecs.TAG.encode(wire, big);
        assertThrows(DecoderException.class, () -> ByteBufCodecs.TAG.decode(wire));
        wire.clear();
        ByteBufCodecs.COMPOUND_TAG.encode(wire, tag);
        assertThrows(DecoderException.class, () -> ByteBufCodecs.COMPOUND_TAG.decode(wire));
        wire.clear();
        ByteBufCodecs.OPTIONAL_COMPOUND_TAG.encode(wire, Optional.of(tag));
        assertThrows(DecoderException.class, () -> ByteBufCodecs.OPTIONAL_COMPOUND_TAG.decode(wire));
        wire.release();
    }

    @Test
    void nbtTooDeepThrows() {
        // 600 nested single-element lists, deeper than vanilla's depth limit of 512.
        ByteBuf wire = Unpooled.buffer();
        wire.writeByte(9); // list tag type id
        for (int i = 0; i < 600; i++) {
            wire.writeByte(9).writeInt(1);
        }
        wire.writeByte(0).writeInt(0);
        assertThrows(DecoderException.class, () -> ByteBufCodecs.TAG.decode(wire));
        wire.release();
    }

    @Test
    void varIntTooLongThrows() {
        ByteBuf wire = Unpooled.buffer();
        for (int i = 0; i < 6; i++) {
            wire.writeByte(0x80);
        }
        wire.writeByte(0);
        assertThrows(DecoderException.class, () -> ByteBufCodecs.VAR_INT.decode(wire));
        ByteBuf longWire = Unpooled.buffer();
        for (int i = 0; i < 11; i++) {
            longWire.writeByte(0x80);
        }
        longWire.writeByte(0);
        assertThrows(DecoderException.class, () -> ByteBufCodecs.VAR_LONG.decode(longWire));
        // The same over-long var-int as a collection count and as an id.
        wire.readerIndex(0);
        assertThrows(DecoderException.class, () -> ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()).decode(wire));
        wire.readerIndex(0);
        assertThrows(DecoderException.class, () -> ByteBufCodecs.idMapper(i -> Color.RED, Color::ordinal).decode(wire));
        wire.release();
        longWire.release();
    }

    @Test
    void hostileCountDoesNotAllocate() {
        StreamCodec<ByteBuf, List<Integer>> codec = ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list());
        ByteBuf wire = Unpooled.buffer();
        ByteBufCodecs.VAR_INT.encode(wire, Integer.MAX_VALUE);
        wire.writeByte(1).writeByte(2);
        assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                assertThrows(DecoderException.class, () -> codec.decode(wire)));
        wire.release();
    }

    @Test
    void idMapperUnknownIdThrows() {
        StreamCodec<ByteBuf, Color> codec = ByteBufCodecs.idMapper(i -> Color.values()[i], Color::ordinal);
        ByteBuf wire = Unpooled.buffer();
        ByteBufCodecs.VAR_INT.encode(wire, 99);
        assertThrows(DecoderException.class, () -> codec.decode(wire));
        wire.clear();
        ByteBufCodecs.VAR_INT.encode(wire, -1);
        assertThrows(DecoderException.class, () -> codec.decode(wire));
        wire.clear();
        ByteBufCodecs.VAR_INT.encode(wire, 5);
        StreamCodec<ByteBuf, Color> nullable = ByteBufCodecs.idMapper(i -> null, Color::ordinal);
        assertThrows(DecoderException.class, () -> nullable.decode(wire));
        wire.release();
    }

    @Test
    void eitherRoundTripsBothSides() {
        StreamCodec<ByteBuf, Either<String, Integer>> codec =
                ByteBufCodecs.either(ByteBufCodecs.STRING_UTF8, ByteBufCodecs.VAR_INT);
        assertRoundTrip(codec, Either.left("hello"));
        assertRoundTrip(codec, Either.left(""));
        assertRoundTrip(codec, Either.left("x".repeat(32767)));
        assertRoundTrip(codec, Either.right(0));
        assertRoundTrip(codec, Either.right(Integer.MIN_VALUE));
    }

    @Test
    void eitherMatchesVanillaWire() {
        // Vanilla 1.20.1's FriendlyByteBuf#writeEither is the reference: a boolean (true for left), then the value.
        StreamCodec<ByteBuf, Either<Integer, String>> codec =
                ByteBufCodecs.either(ByteBufCodecs.VAR_INT, ByteBufCodecs.STRING_UTF8);
        for (Either<Integer, String> value : List.<Either<Integer, String>>of(Either.left(300), Either.right("a"))) {
            ByteBuf ours = Unpooled.buffer();
            FriendlyByteBuf vanilla = new FriendlyByteBuf(Unpooled.buffer());
            codec.encode(ours, value);
            vanilla.writeEither(value, FriendlyByteBuf::writeVarInt, FriendlyByteBuf::writeUtf);
            assertArrayEquals(bytes(vanilla), bytes(ours), value.toString());
            assertEquals(value, vanilla.readEither(FriendlyByteBuf::readVarInt, FriendlyByteBuf::readUtf));
            ours.release();
            vanilla.release();
        }
    }

    @Test
    void eitherRejectsBadInput() {
        StreamCodec<ByteBuf, Either<Integer, Integer>> codec =
                ByteBufCodecs.either(ByteBufCodecs.VAR_INT, ByteBufCodecs.VAR_INT);
        assertThrows(DecoderException.class, () -> codec.decode(Unpooled.buffer()), "no flag byte");
        assertThrows(DecoderException.class, () -> codec.decode(Unpooled.wrappedBuffer(new byte[] {1})), "no value");
        assertEquals(Either.right(5), codec.decode(Unpooled.wrappedBuffer(new byte[] {0, 5})), "flag 0 is right");
        assertThrows(NullPointerException.class, () -> ByteBufCodecs.either(null, ByteBufCodecs.VAR_INT));
    }

    @Test
    void eitherRejectsNullValues() {
        StreamCodec<ByteBuf, Either<Integer, Integer>> codec =
                ByteBufCodecs.either(ByteBufCodecs.VAR_INT, ByteBufCodecs.VAR_INT);
        List<Either<Integer, Integer>> bad = new ArrayList<>();
        bad.add(null);
        bad.add(Either.left(null));
        bad.add(Either.right(null));
        for (Either<Integer, Integer> value : bad) {
            ByteBuf buf = Unpooled.buffer();
            assertThrows(EncoderException.class, () -> codec.encode(buf, value), String.valueOf(value));
            assertEquals(0, buf.writerIndex(), "nothing is written for " + value);
            buf.release();
        }
    }

    private static byte[] bytes(ByteBuf buf) {
        byte[] out = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), out);
        return out;
    }
}
