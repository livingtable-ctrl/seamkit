package io.github.livingtablectrl.seamkit.codec;

import static io.github.livingtablectrl.seamkit.codec.CodecAssertions.assertRoundTrip;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.RegistryFixedCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class SeamCodecsTest {
    private static RegistryAccess access;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        access = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    private static void assertStacksMatch(ItemStack expected, ItemStack actual) {
        assertTrue(ItemStack.matches(expected, actual), expected + " != " + actual);
        assertEquals(expected.getCount(), actual.getCount());
    }

    private static RegistryFriendlyByteBuf newBuf() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
    }

    private static FriendlyByteBuf raw(Consumer<FriendlyByteBuf> writer) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        writer.accept(buf);
        return buf;
    }

    /** Wraps raw bytes for decoding. */
    private static RegistryFriendlyByteBuf asRegistryBuf(ByteBuf bytes) {
        return new RegistryFriendlyByteBuf(bytes, access);
    }

    private static void assertDecoderException(Runnable action) {
        DecoderException e = assertThrows(DecoderException.class, action::run);
        assertSame(DecoderException.class, e.getClass());
    }

    @Test
    void countsAbove127Survive() {
        for (int count : new int[] {1, 64, 128, 1000, 1 << 20}) {
            assertRoundTrip(SeamCodecs.ITEM_STACK, new ItemStack(Items.STONE, count), access,
                    SeamCodecsTest::assertStacksMatch);
        }
    }

    @Test
    void maxIntCountRoundTrip() {
        // The wire applies no upper bound on the count, as in 1.21's stream codecs.
        assertRoundTrip(SeamCodecs.ITEM_STACK, new ItemStack(Items.STONE, Integer.MAX_VALUE), access,
                SeamCodecsTest::assertStacksMatch);
        assertRoundTrip(SeamCodecs.OPTIONAL_ITEM_STACK, new ItemStack(Items.STONE, Integer.MAX_VALUE), access,
                SeamCodecsTest::assertStacksMatch);
    }

    @Test
    void optionalTruncatedInputThrows() {
        ItemStack tagged = new ItemStack(Items.DIAMOND_SWORD, 200);
        tagged.getOrCreateTag().putInt("Damage", 5);
        tagged.getOrCreateTag().putString("note", "hello");
        assertEveryPrefixThrows(
                buf -> SeamCodecs.OPTIONAL_ITEM_STACK.encode(buf, tagged), SeamCodecs.OPTIONAL_ITEM_STACK);
        // The empty stack is the single byte 0; with no bytes at all the count cannot be read.
        assertEveryPrefixThrows(
                buf -> SeamCodecs.OPTIONAL_ITEM_STACK.encode(buf, ItemStack.EMPTY), SeamCodecs.OPTIONAL_ITEM_STACK);
    }

    @Test
    void overLongComponentEncodeThrows() {
        RegistryFriendlyByteBuf buf = newBuf();
        // Vanilla 1.20.1 writeComponent allows 262144 characters of JSON, the same as the decode side.
        Component huge = Component.literal("a".repeat(300000));
        assertThrows(EncoderException.class, () -> SeamCodecs.COMPONENT.encode(buf, huge));
        buf.release();
    }

    @Test
    void maxLengthComponentRoundTrip() {
        // Pins the boundary exactly: the JSON of a plain literal is its text plus the surrounding quotes.
        int limit = 262144;
        int overhead = Component.Serializer.toJson(Component.literal("")).length();
        Component atLimit = Component.literal("a".repeat(limit - overhead));
        assertEquals(limit, Component.Serializer.toJson(atLimit).length());
        assertRoundTrip(SeamCodecs.COMPONENT, atLimit, access);
        RegistryFriendlyByteBuf buf = newBuf();
        Component overLimit = Component.literal("a".repeat(limit - overhead + 1));
        assertThrows(EncoderException.class, () -> SeamCodecs.COMPONENT.encode(buf, overLimit));
        buf.release();
    }

    @Test
    void missingRegistryThrowsIllegalState() {
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        StreamCodec<RegistryFriendlyByteBuf, Item> registry = ByteBufCodecs.registry(Registries.ITEM);
        StreamCodec<RegistryFriendlyByteBuf, Holder<Item>> holders = ByteBufCodecs.holderRegistry(Registries.ITEM);
        Holder<Item> apple = BuiltInRegistries.ITEM.wrapAsHolder(Items.APPLE);
        // A setup error on the local side, not malformed input: it is not wrapped in an encoder or decoder exception.
        assertEquals(IllegalStateException.class,
                assertThrows(IllegalStateException.class, () -> registry.encode(buf, Items.APPLE)).getClass());
        assertEquals(IllegalStateException.class,
                assertThrows(IllegalStateException.class, () -> holders.encode(buf, apple)).getClass());
        buf.writeVarInt(0);
        assertEquals(IllegalStateException.class,
                assertThrows(IllegalStateException.class, () -> registry.decode(buf)).getClass());
        assertEquals(IllegalStateException.class,
                assertThrows(IllegalStateException.class, () -> holders.decode(buf)).getClass());
        buf.release();
    }

    @Test
    void fullTagSurvives() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        CompoundTag tag = sword.getOrCreateTag();
        tag.putInt("Damage", 5);
        CompoundTag display = new CompoundTag();
        display.putString("Name", "{\"text\":\"Blade\"}");
        tag.put("display", display);
        CompoundTag custom = new CompoundTag();
        CompoundTag nested = new CompoundTag();
        nested.putLong("big", 1L << 40);
        nested.putString("s", "x");
        custom.put("nested", nested);
        tag.put("custom", custom);
        assertRoundTrip(SeamCodecs.ITEM_STACK, sword, access, SeamCodecsTest::assertStacksMatch);
    }

    @Test
    void optionalEmptyRoundTrips() {
        assertRoundTrip(SeamCodecs.OPTIONAL_ITEM_STACK, ItemStack.EMPTY, access, (a, b) -> assertTrue(b.isEmpty()));
        assertRoundTrip(SeamCodecs.OPTIONAL_ITEM_STACK, new ItemStack(Items.APPLE, 3), access,
                SeamCodecsTest::assertStacksMatch);
        RegistryFriendlyByteBuf buf = newBuf();
        SeamCodecs.OPTIONAL_ITEM_STACK.encode(buf, ItemStack.EMPTY);
        assertEquals(1, buf.readableBytes(), "an empty stack is the single count byte 0");
        buf.release();
    }

    @Test
    void nonOptionalEmptyThrows() {
        RegistryFriendlyByteBuf buf = newBuf();
        assertThrows(EncoderException.class, () -> SeamCodecs.ITEM_STACK.encode(buf, ItemStack.EMPTY));
        buf.release();
    }

    @Test
    void componentRoundTrip() {
        Component styled = Component.literal("Hello ")
                .withStyle(Style.EMPTY.withBold(true).withColor(0xFF8800))
                .append(Component.translatable("item.minecraft.apple").withStyle(Style.EMPTY.withItalic(true)));
        assertRoundTrip(SeamCodecs.COMPONENT, styled, access);
        assertRoundTrip(SeamCodecs.COMPONENT, Component.literal("a".repeat(20000)), access);
    }

    @Test
    void registryCodecRoundTrip() {
        assertRoundTrip(ByteBufCodecs.registry(Registries.ITEM), Items.APPLE, access);
        assertRoundTrip(ByteBufCodecs.registry(Registries.ITEM), Items.AIR, access);
    }

    @Test
    void holderRegistryRoundTrip() {
        Holder<Item> holder = BuiltInRegistries.ITEM.wrapAsHolder(Items.DIAMOND);
        assertRoundTrip(ByteBufCodecs.holderRegistry(Registries.ITEM), holder, access,
                (a, b) -> assertSame(a.value(), b.value()));
    }

    @Test
    void fromCodecWithRegistriesRoundTrip() {
        Holder<Item> holder = BuiltInRegistries.ITEM.wrapAsHolder(Items.EMERALD);
        StreamCodec<RegistryFriendlyByteBuf, Holder<Item>> codec =
                ByteBufCodecs.fromCodecWithRegistries(RegistryFixedCodec.create(Registries.ITEM));
        assertRoundTrip(codec, holder, access, (a, b) -> assertSame(a.value(), b.value()));
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        assertThrows(EncoderException.class, () -> codec.encode(buf, holder));
        buf.release();
    }

    @Test
    void decoratorWrapsWithAccess() {
        ByteBuf source = Unpooled.buffer();
        RegistryFriendlyByteBuf wrapped = RegistryFriendlyByteBuf.decorator(access).apply(source);
        assertSame(access, wrapped.registryAccess());
        wrapped.writeVarInt(300);
        assertEquals(2, source.readableBytes(), "writes go through to the source buffer");
        source.writeByte(7);
        assertEquals(300, wrapped.readVarInt(), "reads see the source buffer");
        assertEquals(7, wrapped.readByte());
        source.release();
    }

    @Test
    void unknownItemIdThrows() {
        FriendlyByteBuf bytes = raw(b -> b.writeVarInt(1).writeVarInt(99999).writeByte(0));
        assertDecoderException(() -> SeamCodecs.ITEM_STACK.decode(asRegistryBuf(bytes)));
        FriendlyByteBuf optional = raw(b -> b.writeVarInt(1).writeVarInt(99999).writeByte(0));
        assertDecoderException(() -> SeamCodecs.OPTIONAL_ITEM_STACK.decode(asRegistryBuf(optional)));
    }

    @Test
    void badCountThrows() {
        int stoneId = BuiltInRegistries.ITEM.getId(Items.STONE);
        FriendlyByteBuf negative = raw(b -> b.writeVarInt(-1).writeVarInt(stoneId).writeByte(0));
        assertDecoderException(() -> SeamCodecs.ITEM_STACK.decode(asRegistryBuf(negative)));
        FriendlyByteBuf negativeOptional = raw(b -> b.writeVarInt(-1).writeVarInt(stoneId).writeByte(0));
        assertDecoderException(() -> SeamCodecs.OPTIONAL_ITEM_STACK.decode(asRegistryBuf(negativeOptional)));
        FriendlyByteBuf zero = raw(b -> b.writeVarInt(0));
        assertDecoderException(() -> SeamCodecs.ITEM_STACK.decode(asRegistryBuf(zero)));
        int airId = BuiltInRegistries.ITEM.getId(Items.AIR);
        FriendlyByteBuf air = raw(b -> b.writeVarInt(1).writeVarInt(airId).writeByte(0));
        assertDecoderException(() -> SeamCodecs.ITEM_STACK.decode(asRegistryBuf(air)));
    }

    @Test
    void unknownRegistryIdThrows() {
        FriendlyByteBuf plain = raw(b -> b.writeVarInt(99999));
        assertDecoderException(() -> ByteBufCodecs.registry(Registries.ITEM).decode(asRegistryBuf(plain)));
        FriendlyByteBuf holder = raw(b -> b.writeVarInt(99999));
        assertDecoderException(() -> ByteBufCodecs.holderRegistry(Registries.ITEM).decode(asRegistryBuf(holder)));
        FriendlyByteBuf negative = raw(b -> b.writeVarInt(-1));
        assertDecoderException(() -> ByteBufCodecs.registry(Registries.ITEM).decode(asRegistryBuf(negative)));
    }

    @Test
    void unregisteredValueEncodeThrows() {
        RegistryFriendlyByteBuf buf = newBuf();
        Item unregistered = new Item(new Item.Properties());
        assertThrows(EncoderException.class, () -> ByteBufCodecs.registry(Registries.ITEM).encode(buf, unregistered));
        assertThrows(EncoderException.class,
                () -> ByteBufCodecs.holderRegistry(Registries.ITEM).encode(buf, Holder.direct(unregistered)));
        assertThrows(EncoderException.class,
                () -> SeamCodecs.ITEM_STACK.encode(buf, new ItemStack(unregistered)));
        buf.release();
    }

    @Test
    void truncatedInputThrows() {
        ItemStack tagged = new ItemStack(Items.DIAMOND_SWORD, 200);
        tagged.getOrCreateTag().putInt("Damage", 5);
        tagged.getOrCreateTag().putString("note", "hello");
        assertEveryPrefixThrows(buf -> SeamCodecs.ITEM_STACK.encode(buf, tagged), SeamCodecs.ITEM_STACK);
        assertEveryPrefixThrows(buf -> SeamCodecs.COMPONENT.encode(buf,
                Component.literal("styled").withStyle(Style.EMPTY.withBold(true))), SeamCodecs.COMPONENT);
        assertEveryPrefixThrows(buf -> ByteBufCodecs.registry(Registries.ITEM).encode(buf, Items.APPLE),
                ByteBufCodecs.registry(Registries.ITEM));
        assertEveryPrefixThrows(
                buf -> ByteBufCodecs.holderRegistry(Registries.ITEM)
                        .encode(buf, BuiltInRegistries.ITEM.wrapAsHolder(Items.APPLE)),
                ByteBufCodecs.holderRegistry(Registries.ITEM));
    }

    private static <V> void assertEveryPrefixThrows(
            Consumer<RegistryFriendlyByteBuf> encoder, StreamCodec<? super RegistryFriendlyByteBuf, V> codec) {
        RegistryFriendlyByteBuf full = newBuf();
        encoder.accept(full);
        byte[] bytes = new byte[full.readableBytes()];
        full.readBytes(bytes);
        full.release();
        for (int length = 0; length < bytes.length; length++) {
            RegistryFriendlyByteBuf prefix = asRegistryBuf(Unpooled.wrappedBuffer(bytes, 0, length));
            DecoderException e = assertThrows(DecoderException.class, () -> codec.decode(prefix),
                    "prefix of length " + length + " of " + bytes.length);
            assertSame(DecoderException.class, e.getClass());
        }
    }

    @Test
    void nbtOverQuotaThrows() {
        ItemStack stack = new ItemStack(Items.STONE);
        CompoundTag tag = stack.getOrCreateTag();
        tag.put("big", new ByteArrayTag(new byte[3 * 1024 * 1024]));
        tag.put("n", IntTag.valueOf(1));
        RegistryFriendlyByteBuf buf = newBuf();
        SeamCodecs.ITEM_STACK.encode(buf, stack);
        assertDecoderException(() -> SeamCodecs.ITEM_STACK.decode(buf));
        buf.release();
    }

    @Test
    void malformedComponentThrows() {
        for (String json : new String[] {"null", "", "{", "[1,", "{\"text\":", "nonsense"}) {
            FriendlyByteBuf bytes = raw(b -> b.writeUtf(json));
            assertDecoderException(() -> SeamCodecs.COMPONENT.decode(asRegistryBuf(bytes)));
        }
    }

    @Test
    void untaggedDamageableRoundTrip() {
        // On 1.20.1 the ItemStack constructor itself writes Damage:0 for damageable items, so a pristine sword
        // carries that tag already; decoding must not change it.
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        assertRoundTrip(SeamCodecs.ITEM_STACK, sword, access, (a, b) -> {
            assertStacksMatch(a, b);
            assertEquals(a.getTag(), b.getTag(), "tag must be unchanged");
        });
        // A non-damageable stack with no tag must decode with no tag.
        assertRoundTrip(SeamCodecs.ITEM_STACK, new ItemStack(Items.STONE, 5), access, (a, b) -> {
            assertStacksMatch(a, b);
            assertEquals(null, b.getTag(), "no tag must stay no tag");
        });
    }

    @Test
    void overLongComponentThrows() {
        FriendlyByteBuf bytes = raw(b -> b.writeUtf("\"" + "a".repeat(262144) + "\"", 300000));
        assertDecoderException(() -> SeamCodecs.COMPONENT.decode(asRegistryBuf(bytes)));
    }

    @Test
    void blockPosRoundTripsAndMatchesVanillaWire() {
        // Packed coordinates: x and z take 26 bits each and y 12, so these are the extremes that survive asLong.
        List<BlockPos> positions = List.of(BlockPos.ZERO, new BlockPos(12, -60, -7),
                new BlockPos(33554431, 2047, 33554431), new BlockPos(-33554432, -2048, -33554432));
        for (BlockPos pos : positions) {
            assertRoundTrip(SeamCodecs.BLOCK_POS, pos);
            ByteBuf ours = Unpooled.buffer();
            FriendlyByteBuf vanilla = new FriendlyByteBuf(Unpooled.buffer());
            SeamCodecs.BLOCK_POS.encode(ours, pos);
            vanilla.writeBlockPos(pos);
            assertArrayEquals(bytes(vanilla), bytes(ours), pos.toString());
            assertEquals(8, ours.readableBytes());
            ours.release();
            vanilla.release();
        }
        assertThrows(DecoderException.class,
                () -> SeamCodecs.BLOCK_POS.decode(Unpooled.wrappedBuffer(new byte[7])), "fewer than 8 bytes");
    }

    @Test
    void globalPosRoundTripsAndMatchesVanillaWire() {
        ResourceKey<Level> modded =
                ResourceKey.create(Registries.DIMENSION, new ResourceLocation("some_mod", "deep/dark"));
        List<GlobalPos> positions = List.of(GlobalPos.of(Level.OVERWORLD, BlockPos.ZERO),
                GlobalPos.of(Level.NETHER, new BlockPos(-33554432, -2048, 33554431)),
                GlobalPos.of(modded, new BlockPos(1, 2, 3)));
        for (GlobalPos pos : positions) {
            assertRoundTrip(SeamCodecs.GLOBAL_POS, pos);
            ByteBuf ours = Unpooled.buffer();
            FriendlyByteBuf vanilla = new FriendlyByteBuf(Unpooled.buffer());
            SeamCodecs.GLOBAL_POS.encode(ours, pos);
            vanilla.writeGlobalPos(pos);
            assertArrayEquals(bytes(vanilla), bytes(ours), pos.toString());
            ours.release();
            vanilla.release();
        }
    }

    @Test
    void globalPosRejectsBadInput() {
        FriendlyByteBuf bad = new FriendlyByteBuf(Unpooled.buffer());
        bad.writeUtf("Not A Valid Id!");
        bad.writeBlockPos(BlockPos.ZERO);
        DecoderException e = assertThrows(DecoderException.class, () -> SeamCodecs.GLOBAL_POS.decode(bad));
        assertTrue(e.getMessage().contains("Not A Valid Id!"), e.getMessage());
        // A long id is client input of up to 32767 characters: the message shows only its first 64.
        String longBad = "Bad Id " + "x".repeat(32000);
        FriendlyByteBuf longId = new FriendlyByteBuf(Unpooled.buffer());
        longId.writeUtf(longBad);
        longId.writeBlockPos(BlockPos.ZERO);
        DecoderException capped = assertThrows(DecoderException.class, () -> SeamCodecs.GLOBAL_POS.decode(longId));
        assertEquals("Invalid dimension id: " + longBad.substring(0, 64) + "...", capped.getMessage());
        FriendlyByteBuf truncated = new FriendlyByteBuf(Unpooled.buffer());
        truncated.writeUtf("minecraft:overworld");
        truncated.writeInt(0);
        assertThrows(DecoderException.class, () -> SeamCodecs.GLOBAL_POS.decode(truncated), "half a position");
        assertThrows(DecoderException.class, () -> SeamCodecs.GLOBAL_POS.decode(Unpooled.buffer()), "nothing at all");
    }

    @Test
    void globalPosMaximumAndOverLongDimensionId() {
        // The dimension id travels as a string of at most 32767 characters, as vanilla's writeResourceLocation.
        String longest = "a:" + "b".repeat(32765);
        assertEquals(32767, longest.length());
        GlobalPos max =
                GlobalPos.of(ResourceKey.create(Registries.DIMENSION, new ResourceLocation(longest)), BlockPos.ZERO);
        assertRoundTrip(SeamCodecs.GLOBAL_POS, max);
        GlobalPos over = GlobalPos.of(
                ResourceKey.create(Registries.DIMENSION, new ResourceLocation(longest + "b")), BlockPos.ZERO);
        assertThrows(EncoderException.class, () -> SeamCodecs.GLOBAL_POS.encode(Unpooled.buffer(), over));
    }

    @Test
    void globalPosWithANullPartFailsBeforeWriting() {
        ResourceKey<Level> overworld = Level.OVERWORLD;
        for (GlobalPos pos : List.of(GlobalPos.of(overworld, null), GlobalPos.of(null, BlockPos.ZERO))) {
            ByteBuf buf = Unpooled.buffer();
            assertThrows(EncoderException.class, () -> SeamCodecs.GLOBAL_POS.encode(buf, pos));
            assertEquals(0, buf.writerIndex(), "nothing is written");
        }
    }

    private static byte[] bytes(ByteBuf buf) {
        byte[] out = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), out);
        return out;
    }
}
