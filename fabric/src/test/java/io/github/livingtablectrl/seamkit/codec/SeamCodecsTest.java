package io.github.livingtablectrl.seamkit.codec;

import static io.github.livingtablectrl.seamkit.codec.CodecAssertions.assertRoundTrip;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftSessionService;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.io.File;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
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
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.BlockDataSource;
import net.minecraft.network.chat.contents.StorageDataSource;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.RegistryFixedCodec;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.Services;
import net.minecraft.server.players.GameProfileCache;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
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
        EncoderException e = assertThrows(EncoderException.class,
                () -> SeamCodecs.ITEM_STACK.encode(buf, new ItemStack(unregistered)));
        // An unregistered item's own text comes from the registry's default key ("air"); the message names its class.
        assertEquals("Item is not in the item registry: an unregistered " + Item.class.getName(), e.getMessage());
        assertTrue(!e.getMessage().contains("air"), e.getMessage());
        buf.release();
    }

    @Test
    void styleRefusesUnregisteredItemsWhenWriting() {
        // The item registry is defaulted: vanilla 1.20.1 writes an item that is not registered as minecraft:air,
        // which reads back as an empty item, so writing refuses it, at the top and in a hover text.
        Item unregistered = new Item(new Item.Properties());
        Style top = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ITEM,
                new HoverEvent.ItemStackInfo(new ItemStack(unregistered))));
        Style nested = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                Component.literal("tip").withStyle(top)));
        for (Style style : List.of(top, nested)) {
            RegistryFriendlyByteBuf buf = newBuf();
            EncoderException e = assertThrows(EncoderException.class, () -> SeamCodecs.STYLE.encode(buf, style));
            assertTrue(e.getMessage().startsWith("Hover event show_item with an empty or unknown item"),
                    e.getMessage());
            assertEquals(0, buf.writerIndex(), "nothing is written");
            for (DynamicOps<?> ops : List.of(JsonOps.INSTANCE, NbtOps.INSTANCE)) {
                String message = SeamCodecs.STYLE_CODEC.encodeStart(ops, style).error()
                        .orElseThrow(() -> new AssertionError("written: " + style)).message();
                assertTrue(message.startsWith("Hover event show_item with an empty or unknown item"), message);
            }
        }
    }

    /** A style whose hover text is a translation of the key with this argument, at the top, nested and in a name. */
    private static List<Style> translationArgumentStyles(Object argument) {
        Component text = Component.translatable("commands.kill.success.single", argument);
        Style top = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, text));
        return List.of(top,
                Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        Component.literal("tip").append(Component.literal("x").withStyle(top)))),
                Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ENTITY,
                        new HoverEvent.EntityTooltipInfo(EntityType.PIG, ENTITY_ID, text))));
    }

    @Test
    void styleRefusesTranslationArgumentsVanillaWritesAsOtherText() {
        // Vanilla 1.20.1 writes an argument that is neither a component nor a string as String.valueOf of it: a null
        // as the text "null", and any other object as its toString. 1.21 refuses both; so does the kit.
        List<String> places = List.of(" in a hover text", " in a hover text in a sibling in a hover text",
                " in an entity name");
        Map<Object, String> refused = new LinkedHashMap<>();
        refused.put(new Object(), "Translation argument of type java.lang.Object");
        refused.put(new ResourceLocation("seamkit", "arg"), "Translation argument of type "
                + ResourceLocation.class.getName());
        refused.forEach((argument, start) -> checkArgumentRefused(argument, start, places));
        checkArgumentRefused(null, "Translation argument that is null", places);
    }

    private static void checkArgumentRefused(Object argument, String start, List<String> places) {
        List<Style> styles = translationArgumentStyles(argument);
        for (int i = 0; i < styles.size(); i++) {
            Style style = styles.get(i);
            String place = places.get(i);
            RegistryFriendlyByteBuf buf = newBuf();
            EncoderException e = assertThrows(EncoderException.class, () -> SeamCodecs.STYLE.encode(buf, style),
                    start + place);
            assertTrue(e.getMessage().startsWith(start + place + " in a style"), e.getMessage());
            assertEquals(0, buf.writerIndex(), "nothing is written");
            for (DynamicOps<?> ops : List.of(JsonOps.INSTANCE, NbtOps.INSTANCE)) {
                String message = SeamCodecs.STYLE_CODEC.encodeStart(ops, style).error()
                        .orElseThrow(() -> new AssertionError("written: " + style)).message();
                assertTrue(message.startsWith(start + place + " in a style"), message);
            }
        }
    }

    /**
     * R288, checked in decompiled 1.21.1 and DFU 8: each translation argument, then the value 1.21.1 reads it back as
     * from JSON (DFU narrows a JSON number to the narrowest of Byte, Short, Integer and Long when whole, else Float
     * when exact, else Double) and from NBT (each tag keeps its own type; a boolean is a byte tag, and any other
     * number is written as a double tag).
     */
    private static final Object[][] ARGUMENT_TYPES = {
        {(byte) 5, (byte) 5, (byte) 5},
        {(short) 300, (short) 300, (short) 300},
        {(short) 5, (byte) 5, (short) 5},
        {100000, 100000, 100000},
        {5, (byte) 5, 5},
        {5_000_000_000L, 5_000_000_000L, 5_000_000_000L},
        {5L, (byte) 5, 5L},
        {2.5f, 2.5f, 2.5f},
        {2.0f, (byte) 2, 2.0f},
        {0.1, 0.1, 0.1},
        {2.5, 2.5f, 2.5},
        {true, true, (byte) 1},
        {false, false, (byte) 0},
        {BigInteger.valueOf(7), (byte) 7, 7.0},
        {new BigDecimal("0.5"), 0.5f, 0.5},
        {"5", "5", "5"},
    };

    @Test
    void styleKeepsTranslationArgumentTypesPerPath() {
        for (Object[] row : ARGUMENT_TYPES) {
            Object argument = row[0];
            for (Style style : translationArgumentStyles(argument)) {
                JsonElement json = SeamCodecs.STYLE_CODEC.encodeStart(JsonOps.INSTANCE, style).result().orElseThrow();
                assertArgumentRead(row[1], style, SeamCodecs.STYLE_CODEC.parse(JsonOps.INSTANCE, json), "JSON");
                assertArgumentRead(row[1], style, SeamCodecs.STYLE_CODEC.parse(JsonOps.INSTANCE,
                        JsonParser.parseString(json.toString())), "JSON text");
                RegistryOps<JsonElement> jsonRegistry = RegistryOps.create(JsonOps.INSTANCE, access);
                JsonElement viaRegistry = SeamCodecs.STYLE_CODEC.encodeStart(jsonRegistry, style).result()
                        .orElseThrow();
                assertArgumentRead(row[1], style, SeamCodecs.STYLE_CODEC.parse(jsonRegistry, viaRegistry),
                        "JSON registry");
                Tag nbt = SeamCodecs.STYLE_CODEC.encodeStart(NbtOps.INSTANCE, style).result().orElseThrow();
                assertArgumentRead(row[2], style, SeamCodecs.STYLE_CODEC.parse(NbtOps.INSTANCE, nbt), "NBT");
                RegistryOps<Tag> nbtRegistry = RegistryOps.create(NbtOps.INSTANCE, access);
                assertArgumentRead(row[2], style, SeamCodecs.STYLE_CODEC.parse(nbtRegistry,
                        SeamCodecs.STYLE_CODEC.encodeStart(nbtRegistry, style).result().orElseThrow()), "NBT registry");
                RegistryFriendlyByteBuf buf = newBuf();
                SeamCodecs.STYLE.encode(buf, style);
                assertArgumentRead(row[2], style, DataResult.success(SeamCodecs.STYLE.decode(buf)), "STYLE");
            }
        }
        // A number in JSON text a client wrote reads as DFU reads it, through either codec: here a whole 300, a Short.
        String hover = "{\"action\":\"show_text\",\"contents\":{\"translate\":\"commands.kill.success.single\","
                + "\"with\":[300]}}";
        Style shortArgument = translationArgumentStyles((short) 300).get(0);
        String json = "{\"text\":\"\",\"hoverEvent\":" + hover + "}";
        assertArgumentRead((short) 300, shortArgument, parseStyle(json), "JSON text");
        assertArgumentRead((short) 300, shortArgument, DataResult.success(SeamCodecs.STYLE.decode(styleJson(json))),
                "STYLE");
        // A legacy entity name is JSON text inside the SNBT, so its numbers are narrowed whatever carries the style.
        String translation = "{\"translate\":\"commands.kill.success.single\",\"with\":[300]}";
        String name = legacyEntityStyles(",name:'" + translation + "'").get(0);
        assertEquals((short) 300, translationIn(SeamCodecs.STYLE.decode(styleJson(name))).getArgs()[0]);
        assertEquals((short) 300, translationIn(parseStyle(name).result().orElseThrow()).getArgs()[0]);
    }

    /**
     * Asserts the read style's one translation argument is {@code expected}, its Java type included, and, where that
     * is the argument as written (1.21 kept its type), that the whole style reads back equal.
     */
    private static void assertArgumentRead(Object expected, Style written, DataResult<Style> read, String path) {
        Style style = read.result().orElseThrow(() -> new AssertionError(path + ": " + read));
        Object[] arguments = translationIn(style).getArgs();
        assertEquals(1, arguments.length, path);
        Object actual = arguments[0];
        assertEquals(expected, actual, path);
        assertEquals(expected.getClass(), actual.getClass(), path + ": " + actual);
        Object argument = translationIn(written).getArgs()[0];
        if (expected.equals(argument) && expected.getClass() == argument.getClass()) {
            assertSameStyle(written, style);
        }
    }

    @Test
    void styleWritesTranslationArgumentsWithTheirOwnTypes() {
        // As 1.21 writes them through DFU's JavaOps: the six number types and booleans with their own type, any other
        // number as createNumeric writes it (JSON: the number; NBT: a double tag). DFU's JsonOps.convertTo would
        // narrow them instead.
        Map<Object, Byte> nbtTypes = new LinkedHashMap<>();
        nbtTypes.put((byte) 5, Tag.TAG_BYTE);
        nbtTypes.put((short) 5, Tag.TAG_SHORT);
        nbtTypes.put(5, Tag.TAG_INT);
        nbtTypes.put(5L, Tag.TAG_LONG);
        nbtTypes.put(5.0f, Tag.TAG_FLOAT);
        nbtTypes.put(5.0, Tag.TAG_DOUBLE);
        nbtTypes.put(true, Tag.TAG_BYTE);
        nbtTypes.put(BigInteger.valueOf(5), Tag.TAG_DOUBLE);
        nbtTypes.forEach((argument, type) -> {
            Style style = translationArgumentStyles(argument).get(0);
            JsonElement json = SeamCodecs.STYLE_CODEC.encodeStart(JsonOps.INSTANCE, style).result().orElseThrow();
            JsonPrimitive written = json.getAsJsonObject().getAsJsonObject("hoverEvent").getAsJsonObject("contents")
                    .getAsJsonArray("with").get(0).getAsJsonPrimitive();
            if (argument instanceof Boolean bool) {
                assertEquals(new JsonPrimitive(bool), written);
            } else {
                assertSame(argument.getClass(), written.getAsNumber().getClass(), "JSON keeps the Number itself");
            }
            CompoundTag nbt = (CompoundTag) SeamCodecs.STYLE_CODEC.encodeStart(NbtOps.INSTANCE, style).result()
                    .orElseThrow();
            // NbtOps writes a list of bytes, ints or longs as an array tag, as 1.21's does; read its first element.
            Tag with = nbt.getCompound("hoverEvent").getCompound("contents").get("with");
            Tag element = NbtOps.INSTANCE.getStream(with).result().orElseThrow().findFirst().orElseThrow();
            assertEquals((byte) type, element.getId(), argument + " as " + element);
        });
    }

    private static <T> Style decodeWith(DynamicOps<T> ops, Style style) {
        T written = SeamCodecs.STYLE_CODEC.encodeStart(ops, style).result().orElseThrow();
        return SeamCodecs.STYLE_CODEC.parse(ops, written).result().orElseThrow();
    }

    /** The translation a style from {@link #translationArgumentStyles} holds, wherever it is. */
    private static TranslatableContents translationIn(Style style) {
        HoverEvent hover = style.getHoverEvent();
        HoverEvent.EntityTooltipInfo entity = hover.getValue(HoverEvent.Action.SHOW_ENTITY);
        Component text = entity != null ? entity.name : hover.getValue(HoverEvent.Action.SHOW_TEXT);
        if (text.getContents() instanceof TranslatableContents translatable) {
            return translatable;
        }
        return translationIn(text.getSiblings().get(0).getStyle());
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
    void styleRoundTripsEveryPart() {
        for (Style style : testStyles()) {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
            SeamCodecs.STYLE.encode(buf, style);
            assertSameStyle(style, SeamCodecs.STYLE.decode(buf));
            assertEquals(0, buf.readableBytes(), "the whole style is read");
        }
    }

    private static final UUID ENTITY_ID = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");

    /**
     * Every flag set, every flag explicitly false, nested hover formatting, every hover action (an entity with and
     * without a name), every click action a server may send, an NBT component that interprets its value (a boolean
     * that NBT stores as a byte), and the plain cases.
     */
    private static List<Style> testStyles() {
        Component interpreted = Component.nbt("Items", true, Optional.empty(),
                new StorageDataSource(new ResourceLocation("seamkit", "test")));
        List<Style> styles = new ArrayList<>(List.of(Style.EMPTY, Style.EMPTY.withColor(ChatFormatting.GOLD),
                fullStyle(),
                Style.EMPTY.withBold(false).withItalic(false).withUnderlined(false).withStrikethrough(false)
                        .withObfuscated(false),
                Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, interpreted)),
                Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ITEM,
                        new HoverEvent.ItemStackInfo(new ItemStack(Items.DIAMOND_SWORD, 3)))),
                Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ENTITY,
                        new HoverEvent.EntityTooltipInfo(EntityType.PIG, ENTITY_ID, Component.literal("Bob")))),
                Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ENTITY,
                        new HoverEvent.EntityTooltipInfo(EntityType.CREEPER, ENTITY_ID, null)))));
        for (ClickEvent.Action action : List.of(ClickEvent.Action.OPEN_URL, ClickEvent.Action.SUGGEST_COMMAND,
                ClickEvent.Action.CHANGE_PAGE, ClickEvent.Action.COPY_TO_CLIPBOARD)) {
            styles.add(Style.EMPTY.withClickEvent(new ClickEvent(action, "https://example.com/7")));
        }
        return styles;
    }

    /**
     * Style.equals treats an explicit false like an unset flag (it compares isBold() and so on), but the two differ:
     * unset inherits the parent's formatting. Comparing the JSON as well tells them apart.
     */
    private static void assertSameStyle(Style expected, Style actual) {
        assertEquals(expected, actual);
        assertEquals(Component.Serializer.toJson(Component.empty().setStyle(expected)),
                Component.Serializer.toJson(Component.empty().setStyle(actual)));
    }

    /** A style whose open_file click sits inside its hover text: in a sibling, a translation argument or a name. */
    private static List<Style> nestedOpenFileStyles() {
        Style openFile = Style.EMPTY.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_FILE, "secret.txt"));
        Component inSibling = Component.literal("tip").append(Component.literal("x").withStyle(openFile));
        Component inArgument = Component.translatable("seamkit.test.tip", Component.literal("x").withStyle(openFile));
        HoverEvent.EntityTooltipInfo entity = new HoverEvent.EntityTooltipInfo(EntityType.PIG, UUID.randomUUID(),
                Component.literal("name").withStyle(openFile));
        // Vanilla writes the separator of a selector or NBT component, so a refusal must look there too.
        Optional<Component> separator = Optional.of(Component.literal(",").withStyle(openFile));
        Component inSelectorSeparator = Component.selector("@p", separator);
        Component inNbtSeparator = Component.nbt("Items", false, separator,
                new StorageDataSource(new ResourceLocation("seamkit", "test")));
        return List.of(Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, inSibling)),
                Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, inArgument)),
                Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ENTITY, entity)),
                Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, inSelectorSeparator)),
                Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, inNbtSeparator)));
    }

    /** The JSON vanilla 1.20.1 writes for the style: an empty text component carrying it. */
    private static String vanillaStyleJson(Style style) {
        return Component.Serializer.toJson(Component.empty().setStyle(style));
    }

    private static final String OPEN_FILE_REFUSED = "Click action open_file cannot be used in a style";

    private static final String NESTED_OPEN_FILE_JSON = "{\"hoverEvent\":{\"action\":\"show_text\",\"contents\":"
            + "{\"text\":\"tip\",\"extra\":[{\"text\":\"x\",\"clickEvent\":{\"action\":\"open_file\","
            + "\"value\":\"secret.txt\"}}]}}}";

    /**
     * The style JSON as {@code SeamCodecs.STYLE} sends it: the NBT DFU converts the JSON to, written as a compound
     * tag. NBT holds no null, so JSON holding one cannot be sent; such JSON is checked through STYLE_CODEC alone.
     */
    private static RegistryFriendlyByteBuf styleJson(String json) {
        JsonElement parsed = JsonParser.parseString(json);
        if (hasNull(parsed)) {
            throw new IllegalArgumentException("NBT cannot hold the null in " + json);
        }
        RegistryFriendlyByteBuf buf = newBuf();
        buf.writeNbt((CompoundTag) JsonOps.INSTANCE.convertTo(NbtOps.INSTANCE, parsed));
        return buf;
    }

    /** Whether the JSON holds a JSON null anywhere. */
    private static boolean hasNull(JsonElement json) {
        if (json.isJsonNull()) {
            return true;
        }
        Iterable<JsonElement> children = json.isJsonObject() ? json.getAsJsonObject().asMap().values()
                : json.isJsonArray() ? json.getAsJsonArray() : List.of();
        for (JsonElement child : children) {
            if (hasNull(child)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void styleRefusesNestedActionsAServerMayNotSend() {
        for (Style style : nestedOpenFileStyles()) {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
            EncoderException e = assertThrows(EncoderException.class, () -> SeamCodecs.STYLE.encode(buf, style));
            assertTrue(e.getMessage().contains(OPEN_FILE_REFUSED), e.getMessage());
            assertEquals(0, buf.writerIndex(), "nothing is written");
            // Decoding refuses the same style in the same place.
            String written = vanillaStyleJson(style);
            DecoderException d =
                    assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(written)), written);
            assertTrue(d.getMessage().contains(OPEN_FILE_REFUSED), d.getMessage());
        }
        String json = "{\"text\":\"\"," + NESTED_OPEN_FILE_JSON.substring(1);
        DecoderException e = assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(json)));
        assertTrue(e.getMessage().contains(OPEN_FILE_REFUSED), e.getMessage());
    }

    @Test
    void styleDecodeFailsWhereVanillaWouldDropPartOfTheStyle() {
        for (String json : List.of("{\"text\":\"\",\"color\":\"not_a_colour\"}",
                "{\"text\":\"\",\"clickEvent\":{\"action\":\"no_such\",\"value\":\"x\"}}",
                "{\"text\":\"\",\"clickEvent\":{\"action\":\"open_file\",\"value\":\"x\"}}",
                "{\"text\":\"\",\"bold\":\"yes\"}", "{\"text\":\"\",\"font\":\"Bad Font!\"}")) {
            assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(json)), json);
        }
        // A message quotes only the start of the input, however long the input is.
        String longText = "x".repeat(60000);
        for (String json : List.of("{\"text\":\"\",\"font\":\"Bad Font!\",\"insertion\":\"" + longText + "\"}",
                "{\"text\":\"\",\"bold\":\"" + longText + "\"}",
                "{\"text\":\"\",\"clickEvent\":{\"action\":\"" + longText + "\",\"value\":\"x\"}}",
                "{\"text\":\"\",\"hoverEvent\":{\"action\":\"" + longText + "\",\"contents\":\"x\"}}")) {
            DecoderException e = assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(json)));
            assertTrue(e.getMessage().length() < 300, e.getMessage().length() + " characters");
            String message = parseStyle(json).error().orElseThrow().message();
            assertTrue(message.length() < 300, message.length() + " characters");
        }
        // Gson's message for malformed JSON holds a path that grows with the depth: about 90000 characters here. STYLE
        // carries NBT, so the only JSON text left to parse is a legacy entity name.
        for (String json : legacyEntityStyles(",name:'" + "[".repeat(30000) + "x'")) {
            DecoderException e = assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(json)));
            assertTrue(e.getMessage().startsWith("Hover event show_entity whose name is not one JSON value"),
                    e.getMessage());
            assertTrue(e.getMessage().length() < 300, e.getMessage().length() + " characters");
            String message = parseStyle(json).error().orElseThrow().message();
            assertTrue(message.length() < 300, message.length() + " characters");
        }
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

    @Test
    void styleMaximumAndOverLongJson() {
        // STYLE carries NBT, whose strings hold at most 65535 UTF-8 bytes: an insertion of that size round trips, and
        // one byte more fails to encode, before anything is written.
        Style max = Style.EMPTY.withInsertion("x".repeat(65535));
        assertRoundTrip(SeamCodecs.STYLE, max, access);
        Style over = Style.EMPTY.withInsertion("x".repeat(65536));
        RegistryFriendlyByteBuf buf = newBuf();
        assertThrows(EncoderException.class, () -> SeamCodecs.STYLE.encode(buf, over));
        assertEquals(0, buf.writerIndex(), "nothing is written");
        // The whole style is read with vanilla's 2 MiB NBT quota: a hover text of 20 siblings of 30000 characters
        // (about 1.2 MB as NBT counts it) is read, and one of 40 (about 2.4 MB), which a writer may send, is not.
        Style within = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, siblings(20, 30000)));
        assertRoundTrip(SeamCodecs.STYLE, within, access, SeamCodecsTest::assertSameStyle);
        Style overQuota = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, siblings(40, 30000)));
        // R292: STYLE refuses to write it, before anything is written; another writer may still send it.
        RegistryFriendlyByteBuf refused = newBuf();
        EncoderException e = assertThrows(EncoderException.class, () -> SeamCodecs.STYLE.encode(refused, overQuota));
        assertTrue(e.getMessage().startsWith(UNREADABLE_NBT), e.getMessage());
        assertEquals(0, refused.writerIndex(), "nothing is written");
        RegistryFriendlyByteBuf large = newBuf();
        large.writeNbt((CompoundTag) SeamCodecs.STYLE_CODEC.encodeStart(NbtOps.INSTANCE, overQuota).result()
                .orElseThrow());
        assertDecoderException(() -> SeamCodecs.STYLE.decode(large));
    }

    private static final String UNREADABLE_NBT = "Style NBT that the reader would refuse";

    /** A style whose hover text is "tip" with {@code count} siblings of one character each. */
    private static Style shortSiblings(int count) {
        return Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, siblings(count, 1)));
    }

    /** Whether STYLE encodes the style. */
    private static boolean styleEncodes(Style style) {
        try {
            SeamCodecs.STYLE.encode(newBuf(), style);
            return true;
        } catch (EncoderException e) {
            assertTrue(e.getMessage().startsWith(UNREADABLE_NBT), e.getMessage());
            return false;
        }
    }

    @Test
    void styleRefusesStylesItsReaderWouldRefuse() {
        // R292: NBT's reader charges far more than a short sibling's bytes on the wire (about 160 bytes for 11), so a
        // hover text of thousands of one-character siblings, well under the 2 MiB quota as bytes, would be refused
        // when read. STYLE measures the reader's charge exactly: find the most siblings it writes.
        int writes = 1;
        int refuses = 40000;
        assertTrue(styleEncodes(shortSiblings(writes)));
        assertTrue(!styleEncodes(shortSiblings(refuses)), "a hover text of 40000 siblings is too much to read");
        while (refuses - writes > 1) {
            int middle = (writes + refuses) / 2;
            if (styleEncodes(shortSiblings(middle))) {
                writes = middle;
            } else {
                refuses = middle;
            }
        }
        assertTrue(writes > 1000, writes + " siblings");
        // The largest style STYLE writes is read; one more sibling is refused when written, before anything is
        // written, and refused when read from another writer: the two limits are the same.
        Style largest = shortSiblings(writes);
        RegistryFriendlyByteBuf buf = newBuf();
        SeamCodecs.STYLE.encode(buf, largest);
        int wire = buf.readableBytes();
        assertTrue(wire < 2097152 / 4, wire + " bytes on the wire");
        assertSameStyle(largest, SeamCodecs.STYLE.decode(buf));
        Style oneMore = shortSiblings(writes + 1);
        RegistryFriendlyByteBuf refused = newBuf();
        assertThrows(EncoderException.class, () -> SeamCodecs.STYLE.encode(refused, oneMore));
        assertEquals(0, refused.writerIndex(), "nothing is written");
        RegistryFriendlyByteBuf sent = newBuf();
        sent.writeNbt((CompoundTag) SeamCodecs.STYLE_CODEC.encodeStart(NbtOps.INSTANCE, oneMore).result()
                .orElseThrow());
        assertDecoderException(() -> SeamCodecs.STYLE.decode(sent));
    }

    /** A text of {@code count} siblings, each of {@code length} characters. */
    private static Component siblings(int count, int length) {
        MutableComponent text = Component.literal("tip");
        for (int i = 0; i < count; i++) {
            text.append(Component.literal(String.valueOf((char) ('a' + i % 26)).repeat(length)));
        }
        return text;
    }

    @Test
    void styleRefusesNullEventParts() {
        // Vanilla 1.20.1's writer leaves these parts out, so the receiver would lose the event.
        Style nullValue = Style.EMPTY.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, null));
        Style nullContents = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, null));
        Style nested = Style.EMPTY.withHoverEvent(
                new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("tip").withStyle(nullValue)));
        Style nullAction = Style.EMPTY.withClickEvent(new ClickEvent(null, "x"));
        for (Style style : List.of(nullValue, nullContents, nested, nullAction)) {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
            assertThrows(EncoderException.class, () -> SeamCodecs.STYLE.encode(buf, style), style.toString());
            assertEquals(0, buf.writerIndex(), "nothing is written");
            for (DynamicOps<?> ops : List.of(JsonOps.INSTANCE, NbtOps.INSTANCE)) {
                assertTrue(SeamCodecs.STYLE_CODEC.encodeStart(ops, style).error().isPresent(), style + " " + ops);
            }
        }
        // Reading refuses the same events, at the top and nested, where vanilla would drop them silently.
        for (String json : List.of("{\"text\":\"\",\"clickEvent\":{\"action\":\"open_url\"}}",
                "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\"}}",
                "{\"text\":\"\",\"clickEvent\":{\"value\":\"x\"}}",
                "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":{\"text\":\"tip\","
                        + "\"clickEvent\":{\"action\":\"open_url\"}}}}",
                "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":{\"text\":\"tip\","
                        + "\"hoverEvent\":{\"action\":\"show_text\"}}}}",
                "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":{\"text\":\"tip\","
                        + "\"clickEvent\":{\"value\":\"x\"}}}}")) {
            assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(json)), json);
            assertTrue(parseStyle(json).error().isPresent(), json);
        }
        // A hover event in the legacy form, with value instead of contents, is still read.
        assertTrue(parseStyle("{\"hoverEvent\":{\"action\":\"show_text\",\"value\":\"tip\"}}").result().isPresent());
    }

    /** The style depth limit: 256 levels, the outer object being level 1. */
    private static final int MAX_STYLE_DEPTH = 256;

    private static final String DEPTH_REFUSED = "Style JSON nests deeper than 256 levels";

    /** A style whose show_text contents are {@code arrays} nested single-element arrays around "x". */
    private static String styleNestingArrays(int arrays) {
        return "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":"
                + "[".repeat(arrays) + "\"x\"" + "]".repeat(arrays) + "}}";
    }

    @Test
    void styleRejectsOverDeepNesting() {
        // Far deeper JSON fails with the depth message, never with a StackOverflowError.
        for (int arrays : List.of(300, 600, 10000)) {
            String json = styleNestingArrays(arrays);
            DataResult<Style> read = parseStyle(json);
            assertTrue(read.error().orElseThrow().message().contains(DEPTH_REFUSED), read.toString());
        }
        // Over STYLE's NBT: deeper than 256 levels but within NBT's own limit of 512, the style's depth message;
        // deeper than 512, NBT's reader refuses the bytes first.
        String deeper = styleNestingArrays(300);
        DecoderException e = assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(deeper)));
        assertTrue(e.getMessage().contains(DEPTH_REFUSED), e.getMessage());
        String deepest = styleNestingArrays(600);
        DecoderException nbt =
                assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(deepest)));
        assertTrue(nbt.getMessage().contains("512"), nbt.getMessage());
    }

    /** How deeply the JSON nests objects and arrays, the outer one being level 1. */
    private static int jsonDepth(JsonElement json) {
        int deepest = 0;
        if (json.isJsonObject()) {
            for (JsonElement child : json.getAsJsonObject().asMap().values()) {
                deepest = Math.max(deepest, jsonDepth(child));
            }
        } else if (json.isJsonArray()) {
            for (JsonElement child : json.getAsJsonArray()) {
                deepest = Math.max(deepest, jsonDepth(child));
            }
        } else {
            return 0;
        }
        return deepest + 1;
    }

    @Test
    void styleDecodeDepthLimitBoundary() {
        // The outer object and the hover event are two levels, so the arrays make up the rest.
        String max = styleNestingArrays(MAX_STYLE_DEPTH - 2);
        assertEquals(MAX_STYLE_DEPTH, jsonDepth(JsonParser.parseString(max)));
        Style expected = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                Component.literal("x")));
        assertSameStyle(expected, SeamCodecs.STYLE.decode(styleJson(max)));
        assertSameStyle(expected, parseStyle(max).result().orElseThrow(() -> new AssertionError(parseStyle(max))));
        String over = styleNestingArrays(MAX_STYLE_DEPTH - 1);
        assertEquals(MAX_STYLE_DEPTH + 1, jsonDepth(JsonParser.parseString(over)));
        DecoderException e = assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(over)));
        assertTrue(e.getMessage().contains(DEPTH_REFUSED), e.getMessage());
        DataResult<Style> read = parseStyle(over);
        assertTrue(read.error().orElseThrow().message().contains(DEPTH_REFUSED), read.toString());
    }

    @Test
    void styleEncodeDepthLimitBoundary() {
        // Hover texts inside hover texts add two levels each (the hover event and its text). Around a plain text the
        // depths are odd; around an entity with a name (contents, then the name) they are even. Together they reach
        // every depth near the limit.
        Style plain = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("x")));
        Style named = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ENTITY,
                new HoverEvent.EntityTooltipInfo(EntityType.PIG, ENTITY_ID, Component.literal("n"))));
        Set<Integer> encoded = new HashSet<>();
        Set<Integer> refused = new HashSet<>();
        for (Style innermost : List.of(plain, named)) {
            Style style = innermost;
            int depth = jsonDepth(JsonParser.parseString(vanillaStyleJson(style)));
            while (depth <= MAX_STYLE_DEPTH + 1) {
                if (depth >= MAX_STYLE_DEPTH - 1) {
                    (depth <= MAX_STYLE_DEPTH ? encoded : refused).add(depth);
                    assertEncodeAtDepth(style, depth);
                }
                style = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        Component.literal("x").withStyle(style)));
                depth = jsonDepth(JsonParser.parseString(vanillaStyleJson(style)));
            }
        }
        assertEquals(Set.of(MAX_STYLE_DEPTH - 1, MAX_STYLE_DEPTH), encoded, "depths encoded");
        assertEquals(Set.of(MAX_STYLE_DEPTH + 1), refused, "depths refused");
    }

    /** Encodes the style, of the given JSON depth, with both codecs: it must work up to the limit and fail above. */
    private static void assertEncodeAtDepth(Style style, int depth) {
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        DataResult<JsonElement> written = SeamCodecs.STYLE_CODEC.encodeStart(JsonOps.INSTANCE, style);
        if (depth <= MAX_STYLE_DEPTH) {
            SeamCodecs.STYLE.encode(buf, style);
            assertSameStyle(style, SeamCodecs.STYLE.decode(buf));
            assertTrue(written.result().isPresent(), () -> depth + ": " + written);
        } else {
            EncoderException e = assertThrows(EncoderException.class, () -> SeamCodecs.STYLE.encode(buf, style));
            assertTrue(e.getMessage().contains(DEPTH_REFUSED), e.getMessage());
            assertEquals(0, buf.writerIndex(), "nothing is written");
            assertTrue(written.error().orElseThrow().message().contains(DEPTH_REFUSED), written.toString());
        }
    }

    @Test
    void styleRefusesNestingTooDeepForVanilla() {
        // SNBT has no depth limit of its own, and vanilla's writer recurses once per hover text: both must fail
        // cleanly, never with a StackOverflowError (which on a client's main thread would crash the game).
        // STYLE's NBT holds strings of at most 65535 UTF-8 bytes, so its tag nests 32000 levels; STYLE_CODEC's, 100000.
        for (int levels : List.of(32000, 100000)) {
            String deepTag = "{a:" + "[".repeat(levels) + "]".repeat(levels) + "}";
            for (String hover : List.of(
                    "{\"action\":\"show_item\",\"contents\":{\"id\":\"minecraft:stone\",\"tag\":\"" + deepTag
                            + "\"}}",
                    "{\"action\":\"show_item\",\"value\":\"{id:\\\"minecraft:stone\\\",Count:1b,tag:" + deepTag
                            + "}\"}")) {
                String json = "{\"text\":\"\",\"hoverEvent\":" + hover + "}";
                if (levels == 32000) {
                    DecoderException e =
                            assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(json)));
                    assertTrue(e.getMessage().endsWith("it nests too deeply"), e.getMessage());
                }
                DataResult<Style> read = parseStyle(json);
                assertTrue(read.error().orElseThrow().message().endsWith("it nests too deeply"), read.toString());
            }
        }
        Style deep = Style.EMPTY;
        for (int i = 0; i < 50000; i++) {
            deep = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                    Component.literal("x").withStyle(deep)));
        }
        Style tooDeep = deep;
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        EncoderException e = assertThrows(EncoderException.class, () -> SeamCodecs.STYLE.encode(buf, tooDeep));
        assertEquals("Style nests too deeply to write", e.getMessage());
        assertEquals(0, buf.writerIndex(), "nothing is written");
        DataResult<JsonElement> written = SeamCodecs.STYLE_CODEC.encodeStart(JsonOps.INSTANCE, tooDeep);
        assertEquals("Style nests too deeply to write", written.error().orElseThrow().message());
    }

    @Test
    void styleRefusesHoverEventsVanillaWouldDropOrChange() {
        String id = "\"id\":\"" + ENTITY_ID + "\"";
        // Each hover event is read by vanilla 1.20.1 as nothing, as air, without its tag, or as a pig.
        List<String> refused = List.of(
                "{\"action\":\"show_text\",\"contents\":null,\"value\":\"tip\"}",
                "{\"action\":\"show_text\",\"contents\":[]}",
                "{\"action\":\"show_item\",\"contents\":{\"id\":\"seamkit:no_such_item\"}}",
                "{\"action\":\"show_item\",\"contents\":\"minecraft:air\"}",
                "{\"action\":\"show_item\",\"contents\":{\"id\":\"minecraft:stone\",\"count\":0}}",
                "{\"action\":\"show_item\",\"contents\":{\"id\":\"minecraft:stone\",\"tag\":\"{not snbt\"}}",
                "{\"action\":\"show_item\",\"value\":\"{id:\\\"seamkit:no_such_item\\\",Count:1b}\"}",
                "{\"action\":\"show_item\",\"value\":\"{id:\\\"minecraft:stone\\\",Count:1b,tag:1}\"}",
                "{\"action\":\"show_entity\",\"contents\":{\"type\":\"seamkit:no_such_entity\"," + id + "}}",
                "{\"action\":\"show_entity\",\"value\":\"{type:\\\"seamkit:no_such_entity\\\","
                        + id.replace("\"", "\\\"") + "}\"}",
                // The contents form of show_entity is checked directly: read as nothing, or the reader throws.
                "{\"action\":\"show_entity\",\"contents\":\"pig\"}",
                "{\"action\":\"show_entity\",\"contents\":{\"type\":\"Bad Type!\"," + id + "}}",
                "{\"action\":\"show_entity\",\"contents\":{\"type\":\"pig\",\"id\":\"not-a-uuid\"}}",
                "{\"action\":\"show_entity\",\"contents\":{\"type\":\"pig\"}}",
                // The legacy form is read by vanilla's reader, which answers nothing for an id that is not a UUID.
                "{\"action\":\"show_entity\",\"value\":\"{type:\\\"minecraft:pig\\\",id:\\\"not-a-uuid\\\"}\"}");
        for (String hover : refused) {
            String top = "{\"text\":\"\",\"hoverEvent\":" + hover + "}";
            String nested = "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":{\"text\":\"tip\","
                    + "\"hoverEvent\":" + hover + "}}}";
            for (String json : List.of(top, nested)) {
                // NBT holds no null, so a JSON null reaches STYLE_CODEC alone.
                if (!hasNull(JsonParser.parseString(json))) {
                    DecoderException e =
                            assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(json)), json);
                    assertTrue(e.getMessage().startsWith("Hover event "), e.getMessage());
                }
                DataResult<Style> read = parseStyle(json);
                assertTrue(read.error().orElseThrow().message().startsWith("Hover event "), read.toString());
            }
        }
        // Each check names its own problem.
        Map<String, String> messages = Map.of(
                "{\"action\":\"show_entity\",\"contents\":\"pig\"}",
                "Hover event show_entity whose contents are not an object",
                "{\"action\":\"show_entity\",\"contents\":{\"type\":\"pig\",\"id\":\"not-a-uuid\"}}",
                "Hover event show_entity whose id is not a UUID",
                "{\"action\":\"show_entity\",\"value\":\"{type:\\\"minecraft:pig\\\",id:\\\"not-a-uuid\\\"}\"}",
                "Hover event show_entity that 1.20.1 cannot read",
                // A legacy tag that is not a compound is dropped by vanilla's reader, before any other check of it.
                "{\"action\":\"show_item\",\"value\":\"{id:\\\"minecraft:stone\\\",Count:1b,tag:1}\"}",
                "Hover event show_item whose item tag");
        messages.forEach((hover, expected) -> {
            String message = parseStyle("{\"text\":\"\",\"hoverEvent\":" + hover + "}").error().orElseThrow().message();
            assertTrue(message.startsWith(expected), message);
        });
        // Events vanilla reads as written are accepted: an id without a namespace, a tag that parses, the legacy
        // form (without a tag: see styleRefusesLegacyItemsVanillaWouldBuild).
        for (String hover : List.of(
                "{\"action\":\"show_item\",\"contents\":{\"id\":\"stone\",\"count\":2,"
                        + "\"tag\":\"{CustomModelData:3}\"}}",
                "{\"action\":\"show_item\",\"value\":\"{id:\\\"minecraft:stone\\\",Count:2b}\"}",
                "{\"action\":\"show_entity\",\"contents\":{\"type\":\"pig\"," + id + "}}",
                "{\"action\":\"show_entity\",\"value\":\"{type:\\\"minecraft:pig\\\"," + id.replace("\"", "\\\"")
                        + "}\"}")) {
            String json = "{\"text\":\"\",\"hoverEvent\":" + hover + "}";
            HoverEvent read = SeamCodecs.STYLE.decode(styleJson(json)).getHoverEvent();
            assertTrue(read != null, json);
            assertEquals(read, parseStyle(json).result().orElseThrow().getHoverEvent(), json);
        }
        // Writing refuses an empty item, which vanilla would write and then read back as nothing.
        Style empty = Style.EMPTY.withHoverEvent(
                new HoverEvent(HoverEvent.Action.SHOW_ITEM, new HoverEvent.ItemStackInfo(ItemStack.EMPTY)));
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        EncoderException e = assertThrows(EncoderException.class, () -> SeamCodecs.STYLE.encode(buf, empty));
        assertTrue(e.getMessage().startsWith("Hover event show_item with an empty"), e.getMessage());
        assertEquals(0, buf.writerIndex(), "nothing is written");
        for (DynamicOps<?> ops : List.of(JsonOps.INSTANCE, NbtOps.INSTANCE)) {
            assertTrue(SeamCodecs.STYLE_CODEC.encodeStart(ops, empty).error().isPresent(), ops.toString());
        }
    }

    /** A style whose hover is a legacy show_entity (a pig, then {@code moreSnbt}), at the top and inside a hover. */
    private static List<String> legacyEntityStyles(String moreSnbt) {
        JsonObject hover = new JsonObject();
        hover.addProperty("action", "show_entity");
        hover.addProperty("value", "{type:\"minecraft:pig\",id:\"" + ENTITY_ID + "\"" + moreSnbt + "}");
        return List.of("{\"text\":\"\",\"hoverEvent\":" + hover + "}",
                "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":{\"text\":\"tip\","
                        + "\"hoverEvent\":" + hover + "}}}");
    }

    @Test
    void styleRefusesBadLegacyEntityNames() {
        // The legacy name is JSON text inside the SNBT, so it is checked as a hover text is: vanilla would drop each
        // of these events, read only part of the name, or read no name at all.
        String deepName = "[".repeat(300) + "\"n\"" + "]".repeat(300);
        Map<String, String> refused = Map.of(
                ",name:'{\"text\":\"n\",\"clickEvent\":{\"action\":\"open_file\",\"value\":\"x\"}}'", OPEN_FILE_REFUSED,
                ",name:'{\"text\":\"n\",\"clickEvent\":{\"action\":\"no_such\",\"value\":\"x\"}}'",
                "Unknown click action no_such",
                ",name:'{\"text\":\"n\",\"clickEvent\":{\"action\":\"open_url\"}}'", "Click event open_url without",
                ",name:'{\"text\":\"n\",\"hoverEvent\":{\"action\":\"show_item\","
                        + "\"contents\":{\"id\":\"minecraft:stone\",\"tag\":\"{not snbt\"}}}'",
                "Hover event show_item whose item tag",
                ",name:'{\"text\":\"n\",\"hoverEvent\":{\"action\":\"show_item\",\"contents\":\"minecraft:air\"}}'",
                "Hover event show_item with an empty",
                ",name:5", "Hover event show_entity whose name is not a string",
                ",name:'{\"text\":\"n\"} x'", "Hover event show_entity whose name is not one JSON value",
                ",name:'{text:\"n\"}'", "Hover event show_entity whose name is not one JSON value",
                ",name:'{\"text\":'", "Hover event show_entity whose name is not one JSON value",
                ",name:'" + deepName + "'", "Hover event show_entity whose name nests deeper than 256 levels");
        refused.forEach((name, expected) -> {
            for (String json : legacyEntityStyles(name)) {
                DecoderException e =
                        assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(json)), json);
                assertTrue(e.getMessage().startsWith(expected), e.getMessage());
                String message = parseStyle(json).error().orElseThrow().message();
                assertTrue(message.startsWith(expected), message);
            }
        });
        // A name vanilla reads as written is accepted, and so is an empty one, which vanilla reads as no name.
        Map<String, Style> accepted = Map.of(
                ",name:'{\"text\":\"Bob\"}'", entityStyle(Component.literal("Bob")),
                ",name:'\"Bob\"'", entityStyle(Component.literal("Bob")),
                ",name:''", entityStyle(null),
                "", entityStyle(null));
        accepted.forEach((name, expected) -> {
            String json = legacyEntityStyles(name).get(0);
            assertSameStyle(expected, SeamCodecs.STYLE.decode(styleJson(json)));
            assertSameStyle(expected, parseStyle(json).result().orElseThrow(() -> new AssertionError(json)));
        });
    }

    private static Style entityStyle(Component name) {
        return Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ENTITY,
                new HoverEvent.EntityTooltipInfo(EntityType.PIG, ENTITY_ID, name)));
    }

    /** A text component of {@code levels} empty texts, each holding the next as its sibling, around "n". */
    private static String nestedName(int levels) {
        String name = "{\"text\":\"n\"}";
        for (int i = 0; i < levels; i++) {
            name = "{\"text\":\"\",\"extra\":[" + name + "]}";
        }
        return name;
    }

    @Test
    void styleDecodeAcceptsOnlyWhatEncodeAccepts() {
        // A legacy entity name is a string when read, but nests as JSON once written: three levels (the style, the
        // hover event and its contents) above the name's own. 126 levels make a name 253 deep, written 256 deep.
        for (int levels : List.of(126, 127)) {
            String name = nestedName(levels);
            assertEquals(2 * levels + 1, jsonDepth(JsonParser.parseString(name)));
            String json = legacyEntityStyles(",name:'" + name + "'").get(0);
            if (levels == 126) {
                Style read = SeamCodecs.STYLE.decode(styleJson(json));
                assertEquals(MAX_STYLE_DEPTH, jsonDepth(JsonParser.parseString(vanillaStyleJson(read))));
                assertSameStyle(read, parseStyle(json).result().orElseThrow(() -> new AssertionError(json)));
                assertRoundTrip(SeamCodecs.STYLE, read, access, SeamCodecsTest::assertSameStyle);
            } else {
                DecoderException e =
                        assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(json)));
                assertTrue(e.getMessage().contains(DEPTH_REFUSED), e.getMessage());
                String message = parseStyle(json).error().orElseThrow().message();
                assertTrue(message.contains(DEPTH_REFUSED), message);
            }
        }
        // SNBT reads 1e999d as an infinite double, which vanilla would write as Infinityd and read back as a string.
        // The legacy form is refused sooner, for carrying a tag at all.
        Map<String, String> infinite = Map.of(
                "{\"action\":\"show_item\",\"contents\":{\"id\":\"minecraft:stone\",\"tag\":\"{x:1e999d}\"}}",
                "Hover event show_item whose item tag",
                "{\"action\":\"show_item\",\"value\":\"{id:\\\"minecraft:stone\\\",Count:1b,tag:{x:1e999d}}\"}",
                LEGACY_ITEM_REFUSED);
        infinite.forEach((hover, expected) -> {
            String json = "{\"text\":\"\",\"hoverEvent\":" + hover + "}";
            DecoderException e =
                    assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(json)), json);
            assertTrue(e.getMessage().startsWith(expected), e.getMessage());
            String message = parseStyle(json).error().orElseThrow().message();
            assertTrue(message.startsWith(expected), message);
        });
    }

    @Test
    void styleRefusesItemCountsAndTagsVanillaWouldChange() {
        // Vanilla reads a legacy Count as a byte (300 as 44) and a contents count as an int (1.5 as 1).
        for (String hover : List.of(
                "{\"action\":\"show_item\",\"value\":\"{id:\\\"minecraft:stone\\\",Count:300}\"}",
                "{\"action\":\"show_item\",\"value\":\"{id:\\\"minecraft:stone\\\",Count:1.5f}\"}",
                "{\"action\":\"show_item\",\"contents\":{\"id\":\"minecraft:stone\",\"count\":1.5}}",
                "{\"action\":\"show_item\",\"contents\":{\"id\":\"minecraft:stone\",\"count\":1e10}}")) {
            String top = "{\"text\":\"\",\"hoverEvent\":" + hover + "}";
            String nested = "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":{\"text\":\"tip\","
                    + "\"hoverEvent\":" + hover + "}}}";
            for (String json : List.of(top, nested)) {
                DecoderException e =
                        assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(json)), json);
                assertTrue(e.getMessage().startsWith("Hover event show_item whose count"), e.getMessage());
                String message = parseStyle(json).error().orElseThrow().message();
                assertTrue(message.startsWith("Hover event show_item whose count"), message);
            }
        }
        // Whole numbers of any type are read as written.
        Style two = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ITEM,
                new HoverEvent.ItemStackInfo(new ItemStack(Items.STONE, 2))));
        for (String hover : List.of(
                "{\"action\":\"show_item\",\"value\":\"{id:\\\"minecraft:stone\\\",Count:2}\"}",
                "{\"action\":\"show_item\",\"contents\":{\"id\":\"minecraft:stone\",\"count\":2.0}}")) {
            String json = "{\"text\":\"\",\"hoverEvent\":" + hover + "}";
            assertSameStyle(two, SeamCodecs.STYLE.decode(styleJson(json)));
            assertSameStyle(two, parseStyle(json).result().orElseThrow(() -> new AssertionError(json)));
        }
        // A NaN or infinite number in an item tag is written as SNBT (NaNd, Infinityf) that reads back as a string.
        for (Consumer<CompoundTag> number : List.<Consumer<CompoundTag>>of(tag -> tag.putDouble("x", Double.NaN),
                tag -> tag.putFloat("x", Float.POSITIVE_INFINITY))) {
            ItemStack stack = new ItemStack(Items.STONE);
            number.accept(stack.getOrCreateTag());
            Style style = Style.EMPTY.withHoverEvent(
                    new HoverEvent(HoverEvent.Action.SHOW_ITEM, new HoverEvent.ItemStackInfo(stack)));
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
            EncoderException e = assertThrows(EncoderException.class, () -> SeamCodecs.STYLE.encode(buf, style));
            assertTrue(e.getMessage().startsWith("Hover event show_item whose item tag"), e.getMessage());
            assertEquals(0, buf.writerIndex(), "nothing is written");
            for (DynamicOps<?> ops : List.of(JsonOps.INSTANCE, NbtOps.INSTANCE)) {
                String message = SeamCodecs.STYLE_CODEC.encodeStart(ops, style).error().orElseThrow().message();
                assertTrue(message.startsWith("Hover event show_item whose item tag"), message);
            }
        }
    }

    @Test
    void styleDecodeParsesJsonStrictly() {
        // STYLE carries NBT, so the JSON text left to parse is a legacy entity name. Vanilla 1.20.1 reads it strictly;
        // input after the value, which vanilla ignores, is refused too.
        for (String name : List.of("{text:\"n\"}", "{'text':'n'}", "{\"text\":\"n\"} x", "{\"text\":\"n\"}{}",
                "{\"text\":\"n\"} // note")) {
            for (String json : legacyEntityStyles(",name:" + StringTag.quoteAndEscape(name))) {
                assertDecoderException(() -> SeamCodecs.STYLE.decode(styleJson(json)));
                assertTrue(parseStyle(json).error().isPresent(), json);
            }
        }
        // Whitespace around the value is part of strict JSON.
        String spaced = legacyEntityStyles(",name:" + StringTag.quoteAndEscape(" {\"text\":\"n\"}\n")).get(0);
        assertSameStyle(entityStyle(Component.literal("n")), SeamCodecs.STYLE.decode(styleJson(spaced)));
        // STYLE reads exactly one compound tag and leaves the bytes after it, which belong to whatever comes next.
        RegistryFriendlyByteBuf buf = newBuf();
        SeamCodecs.STYLE.encode(buf, Style.EMPTY.withBold(true));
        buf.writeByte(42);
        assertSameStyle(Style.EMPTY.withBold(true), SeamCodecs.STYLE.decode(buf));
        assertEquals(1, buf.readableBytes());
        assertEquals(42, buf.readByte());
    }

    /** Runs the action and returns every event the HoverEvent logger wrote meanwhile, seen from the root logger. */
    private static List<String> hoverEventLog(Runnable action) {
        List<String> messages = new ArrayList<>();
        AbstractAppender appender = new AbstractAppender("seamkit-hover-capture", null, null, true,
                Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (HoverEvent.class.getName().equals(event.getLoggerName())) {
                    messages.add(event.getMessage().getFormattedMessage());
                }
            }
        };
        appender.start();
        // Vanilla's loggers come from LogUtils, which the app class loader loads, while Fabric's loader loads this
        // test; log4j keeps one context per class loader, so take the root logger of LogUtils' context.
        Logger root = ((LoggerContext) LogManager.getContext(LogUtils.class.getClassLoader(), false)).getRootLogger();
        root.addAppender(appender);
        try {
            action.run();
        } finally {
            root.removeAppender(appender);
            appender.stop();
        }
        return messages;
    }

    @Test
    void styleRefusedItemTagLogsNothing() {
        String contents = "{\"action\":\"show_item\",\"contents\":{\"id\":\"minecraft:stone\",\"tag\":\"{not snbt\"}}";
        String legacy = "{\"action\":\"show_item\",\"value\":\"{id:\\\"minecraft:stone\\\",Count:1b,tag:{not snbt\"}";
        // Control: vanilla's own reader logs a warning for each of these, and the capture sees it.
        for (String hover : List.of(contents, legacy)) {
            List<String> logged =
                    hoverEventLog(() -> HoverEvent.deserialize(JsonParser.parseString(hover).getAsJsonObject()));
            assertTrue(!logged.isEmpty(), "the capture sees vanilla's warning for " + hover);
        }
        // The kit refuses the tag before vanilla's reader runs, so nothing is logged, at the top or nested.
        for (String hover : List.of(contents, legacy)) {
            String top = "{\"text\":\"\",\"hoverEvent\":" + hover + "}";
            String nested = "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":{\"text\":\"tip\","
                    + "\"hoverEvent\":" + hover + "}}}";
            for (String json : List.of(top, nested)) {
                List<String> logged = hoverEventLog(() -> {
                    assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(json)), json);
                    assertTrue(parseStyle(json).error().isPresent(), json);
                });
                assertEquals(List.of(), logged, json);
            }
        }
    }

    @Test
    void styleRefusesActionsAServerMayNotSend() {
        // 1.21 refuses these on encode; vanilla 1.20.1 would drop them silently when reading.
        Style openFile = Style.EMPTY.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_FILE, "secret.txt"));
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        EncoderException e = assertThrows(EncoderException.class, () -> SeamCodecs.STYLE.encode(buf, openFile));
        assertTrue(e.getMessage().contains("open_file"), e.getMessage());
        assertEquals(0, buf.writerIndex(), "nothing is written");
    }

    @Test
    void styleRejectsBadInput() {
        // STYLE reads one compound tag: no bytes, the end tag (a null compound), another tag type, or the JSON text
        // the kit sent before Task 19's round 4 all fail.
        assertDecoderException(() -> SeamCodecs.STYLE.decode(newBuf()));
        assertDecoderException(() -> SeamCodecs.STYLE.decode(asRegistryBuf(raw(b -> b.writeByte(0)))));
        assertDecoderException(() -> SeamCodecs.STYLE.decode(asRegistryBuf(raw(b -> {
            b.writeByte(8);
            b.writeUtf("x");
        }))));
        assertDecoderException(() -> SeamCodecs.STYLE.decode(asRegistryBuf(raw(b -> b.writeUtf("{\"bold\":true}")))));
        // Every cut-off prefix of a full style fails too.
        assertEveryPrefixThrows(buf -> SeamCodecs.STYLE.encode(buf, fullStyle()), SeamCodecs.STYLE);
        // As in 1.21, whose stream codec reads the style codec's NBT, keys that are not style keys are ignored.
        for (String json : List.of("{\"text\":\"hello\",\"bold\":true}",
                "{\"text\":\"\",\"extra\":[{\"text\":\"x\"}],\"bold\":true}",
                "{\"translate\":\"item.minecraft.apple\",\"bold\":true}")) {
            assertSameStyle(Style.EMPTY.withBold(true), SeamCodecs.STYLE.decode(styleJson(json)));
        }
    }

    private static Style fullStyle() {
        // The hover text has formatting of its own and a translation whose arguments mix a string and a component,
        // which makes a list of mixed element types.
        Component tip = Component.translatable("seamkit.test.tip", "plain", Component.literal("styled").withStyle(
                s -> s.withItalic(true))).withStyle(s -> s.withBold(true).withUnderlined(false));
        return Style.EMPTY.withColor(0x12AB34).withBold(true).withItalic(true).withUnderlined(true)
                .withStrikethrough(true).withObfuscated(true).withInsertion("insert me")
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/say hi"))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, tip))
                .withFont(new ResourceLocation("some_mod", "runes"));
    }

    private static <T> void assertStyleCodecRoundTrip(DynamicOps<T> ops, Style style) {
        T encoded = SeamCodecs.STYLE_CODEC.encodeStart(ops, style).result().orElseThrow(() -> new AssertionError(
                "encode failed: " + SeamCodecs.STYLE_CODEC.encodeStart(ops, style)));
        DataResult<Style> decoded = SeamCodecs.STYLE_CODEC.parse(ops, encoded);
        assertSameStyle(style, decoded.result().orElseThrow(() -> new AssertionError("decode failed: " + decoded)));
    }

    private static DataResult<Style> parseStyle(String json) {
        return SeamCodecs.STYLE_CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json));
    }

    @Test
    void styleCodecRoundTripsEveryPartInJsonAndNbt() {
        for (Style style : testStyles()) {
            assertStyleCodecRoundTrip(JsonOps.INSTANCE, style);
            assertStyleCodecRoundTrip(NbtOps.INSTANCE, style);
            assertStyleCodecRoundTrip(RegistryOps.create(NbtOps.INSTANCE, access), style);
        }
    }

    @Test
    void styleCodecWritesThe121Shape() {
        Style style = Style.EMPTY.withColor(ChatFormatting.GOLD).withBold(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/say hi"))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("tip")))
                .withInsertion("ins").withFont(new ResourceLocation("some_mod", "runes"));
        assertEquals(JsonParser.parseString("{\"color\":\"gold\",\"bold\":true,"
                        + "\"clickEvent\":{\"action\":\"run_command\",\"value\":\"/say hi\"},"
                        + "\"hoverEvent\":{\"action\":\"show_text\",\"contents\":{\"text\":\"tip\"}},"
                        + "\"insertion\":\"ins\",\"font\":\"some_mod:runes\"}"),
                SeamCodecs.STYLE_CODEC.encodeStart(JsonOps.INSTANCE, style).result().orElseThrow());
        assertEquals(new JsonObject(), SeamCodecs.STYLE_CODEC.encodeStart(JsonOps.INSTANCE, Style.EMPTY)
                .result().orElseThrow());
        assertEquals(new CompoundTag(), SeamCodecs.STYLE_CODEC.encodeStart(NbtOps.INSTANCE, Style.EMPTY)
                .result().orElseThrow());
    }

    @Test
    void styleCodecReadsNbtBytesAsBooleans() {
        // NBT stores a boolean as a byte; 1.20.1's JSON reader would take the number 1 as false.
        CompoundTag stored = new CompoundTag();
        stored.putBoolean("bold", true);
        stored.putBoolean("italic", false);
        assertEquals(Style.EMPTY.withBold(true).withItalic(false),
                SeamCodecs.STYLE_CODEC.parse(NbtOps.INSTANCE, stored).result().orElseThrow());
        Tag written = SeamCodecs.STYLE_CODEC.encodeStart(NbtOps.INSTANCE, Style.EMPTY.withStrikethrough(true))
                .result().orElseThrow();
        assertEquals(1, ((CompoundTag) written).getByte("strikethrough"));
        // As DFU's JsonOps reads a number as a boolean, only its low byte counts.
        assertSameStyle(Style.EMPTY.withBold(false), parseStyle("{\"bold\":256}").result().orElseThrow());
        assertSameStyle(Style.EMPTY.withBold(true), parseStyle("{\"bold\":257}").result().orElseThrow());
    }

    @Test
    void styleCodecMaximumInsertion() {
        // The codec has no size cap of its own; an insertion as long as an NBT string can be saved round trips.
        Style max = Style.EMPTY.withInsertion("x".repeat(65535)).withBold(true);
        assertStyleCodecRoundTrip(JsonOps.INSTANCE, max);
        assertStyleCodecRoundTrip(NbtOps.INSTANCE, max);
    }

    @Test
    void styleCodecIgnoresKeysThatAreNotStyleKeys() {
        // As 1.21's map codec: text, siblings and unknown keys are not part of a style.
        assertEquals(Style.EMPTY.withBold(true), parseStyle(
                "{\"bold\":true,\"text\":\"hello\",\"extra\":[{\"text\":\"x\"}],\"unknown\":1}")
                .result().orElseThrow());
        // An ignored key does not count towards the depth limit, however deep it nests.
        String deepJunk = "{\"bold\":true,\"junk\":" + "[".repeat(300) + "]".repeat(300) + "}";
        assertEquals(Style.EMPTY.withBold(true), parseStyle(deepJunk).result().orElseThrow());
    }

    @Test
    void styleCodecRejectsBadInput() {
        for (String json : List.of("\"bold\"", "[]", "null", "{\"color\":\"not_a_colour\"}", "{\"bold\":\"yes\"}",
                "{\"clickEvent\":{\"action\":\"no_such\",\"value\":\"x\"}}",
                "{\"clickEvent\":{\"action\":\"run_command\"}}", "{\"clickEvent\":\"run_command\"}",
                "{\"hoverEvent\":{\"action\":\"no_such\",\"contents\":\"x\"}}",
                "{\"font\":\"Bad Font!\"}", "{\"insertion\":{}}")) {
            DataResult<Style> result = parseStyle(json);
            assertTrue(result.error().isPresent(), () -> json + " must fail, got " + result);
        }
        assertTrue(SeamCodecs.STYLE_CODEC.parse(NbtOps.INSTANCE, IntTag.valueOf(1)).error().isPresent());
        // The message names only the kind of a deeply nested array, rather than printing all of it.
        DataResult<Style> deepArray = parseStyle("[".repeat(10000) + "]".repeat(10000));
        assertTrue(deepArray.error().orElseThrow().message().endsWith("got: an array"), deepArray.toString());
    }

    @Test
    void styleCodecRefusesActionsAServerMayNotSend() {
        // 1.21's codec refuses these both ways; vanilla 1.20.1 would drop them silently when reading.
        Style openFile = Style.EMPTY.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_FILE, "secret.txt"));
        DataResult<JsonElement> written = SeamCodecs.STYLE_CODEC.encodeStart(JsonOps.INSTANCE, openFile);
        assertTrue(written.error().orElseThrow().message().contains(OPEN_FILE_REFUSED),
                written.toString());
        DataResult<Style> read = parseStyle("{\"clickEvent\":{\"action\":\"open_file\",\"value\":\"secret.txt\"}}");
        assertTrue(read.error().orElseThrow().message().contains(OPEN_FILE_REFUSED),
                read.toString());
        for (Style style : nestedOpenFileStyles()) {
            DataResult<JsonElement> nested = SeamCodecs.STYLE_CODEC.encodeStart(JsonOps.INSTANCE, style);
            assertTrue(nested.error().orElseThrow().message().contains(OPEN_FILE_REFUSED),
                    nested.toString());
            // Reading refuses the same style in the same place.
            DataResult<Style> nestedStyleRead = parseStyle(vanillaStyleJson(style));
            assertTrue(nestedStyleRead.error().orElseThrow().message().contains(OPEN_FILE_REFUSED),
                    nestedStyleRead.toString());
        }
        DataResult<Style> nestedRead = parseStyle(NESTED_OPEN_FILE_JSON);
        assertTrue(nestedRead.error().orElseThrow().message().contains(OPEN_FILE_REFUSED),
                nestedRead.toString());
    }

    private static final String LEGACY_ITEM_REFUSED = "Hover event show_item in the legacy form with an item tag or a"
            + " damageable item";

    /** A profile cache that records every name looked up, and never looks anything up itself. */
    private static final class RecordingProfileCache extends GameProfileCache {
        private final List<String> names = new ArrayList<>();

        RecordingProfileCache(File file) {
            super(null, file);
        }

        @Override
        public Optional<GameProfile> get(String name) {
            names.add(name);
            return Optional.empty();
        }

        @Override
        public void getAsync(String name, Consumer<Optional<GameProfile>> output) {
            names.add(name);
        }
    }

    /**
     * Runs the action with a recording profile cache installed where a player head's tag check looks profiles up,
     * and returns every name looked up meanwhile. A server installs its cache there; the test removes it afterwards.
     */
    private static List<String> profileLookups(Runnable action) {
        // The cache reads its file when built; a file that does not exist reads as an empty cache.
        File none = new File(System.getProperty("java.io.tmpdir"), "seamkit-test-no-such-usercache-" + UUID.randomUUID()
                + ".json");
        RecordingProfileCache cache = new RecordingProfileCache(none);
        MinecraftSessionService session = (MinecraftSessionService) Proxy.newProxyInstance(
                MinecraftSessionService.class.getClassLoader(), new Class<?>[] {MinecraftSessionService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "test session service";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        SkullBlockEntity.setup(new Services(session, null, null, cache), Runnable::run);
        try {
            action.run();
        } finally {
            SkullBlockEntity.clear();
        }
        assertTrue(!none.exists(), "the test cache wrote no file");
        return cache.names;
    }

    /** A show_item hover event for a player head whose tag names its owner, in the contents form. */
    private static JsonObject headContents(String owner) {
        JsonObject contents = new JsonObject();
        contents.addProperty("id", "minecraft:player_head");
        contents.addProperty("tag", "{SkullOwner:" + StringTag.quoteAndEscape(owner) + "}");
        JsonObject hover = new JsonObject();
        hover.addProperty("action", "show_item");
        hover.add("contents", contents);
        return hover;
    }

    /** A show_item hover event for a player head whose tag names its owner, in the legacy form. */
    private static JsonObject headLegacy(String owner) {
        JsonObject hover = new JsonObject();
        hover.addProperty("action", "show_item");
        hover.addProperty("value", "{id:\"minecraft:player_head\",Count:1b,tag:{SkullOwner:"
                + StringTag.quoteAndEscape(owner) + "}}");
        return hover;
    }

    /** An object with the given properties, each a JSON string or element. */
    private static JsonObject json(Object... keysAndValues) {
        JsonObject object = new JsonObject();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            Object value = keysAndValues[i + 1];
            object.add((String) keysAndValues[i],
                    value instanceof JsonElement element ? element : new JsonPrimitive(value.toString()));
        }
        return object;
    }

    /**
     * Style JSON holding the hover event at the top and in every place vanilla reads a component inside a style: a
     * hover text, its sibling, a translation argument, an entity name in both forms, a legacy show_text value, and
     * the component a legacy show_item value is read from.
     */
    private static List<String> everyNesting(JsonObject hover) {
        JsonObject holder = json("text", "h", "hoverEvent", hover);
        JsonArray extra = new JsonArray();
        extra.add(holder);
        JsonArray with = new JsonArray();
        with.add(holder);
        String id = ENTITY_ID.toString();
        String legacyEntity = "{type:\"minecraft:pig\",id:\"" + id + "\",name:" + StringTag.quoteAndEscape(
                holder.toString()) + "}";
        List<JsonObject> hovers = List.of(hover,
                json("action", "show_text", "contents", holder),
                json("action", "show_text", "contents", json("text", "a", "extra", extra)),
                json("action", "show_text", "contents", json("translate", "x", "with", with)),
                json("action", "show_entity", "contents", json("type", "minecraft:pig", "id", id, "name", holder)),
                json("action", "show_entity", "value", legacyEntity),
                json("action", "show_text", "value", holder),
                json("action", "show_item", "value",
                        json("text", "{id:\"minecraft:stone\",Count:1b}", "hoverEvent", hover)));
        List<String> styles = new ArrayList<>();
        for (JsonObject nested : hovers) {
            styles.add(json("text", "", "hoverEvent", nested).toString());
        }
        return styles;
    }

    @Test
    void profileRecorderSeesItemStacksBeingBuilt() {
        // Control for styleNeverBuildsAnItemStack: building a player head's stack with its tag looks its owner up,
        // whether the stack is read from SNBT, by vanilla's legacy hover reader, or from a contents-form hover.
        assertEquals(List.of("Dave"), profileLookups(() -> ItemStack.of(headTag("Dave"))));
        assertEquals(List.of("Erin"), profileLookups(() -> HoverEvent.deserialize(headLegacy("Erin"))));
        assertEquals(List.of("Frank"), profileLookups(() -> HoverEvent.deserialize(headContents("Frank"))
                .getValue(HoverEvent.Action.SHOW_ITEM).getItemStack()));
        // Reading the contents form alone builds nothing.
        assertEquals(List.of(), profileLookups(() -> HoverEvent.deserialize(headContents("Gina"))));
        // With no cache installed the tag check rewrites the tag at once instead, so the recorder must be installed.
        ItemStack built = ItemStack.of(headTag("Hank"));
        assertTrue(built.getTag().contains("SkullOwner", Tag.TAG_COMPOUND), built.getTag().toString());
    }

    private static CompoundTag headTag(String owner) {
        try {
            return TagParser.parseTag(headLegacy(owner).get("value").getAsString());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void styleNeverBuildsAnItemStack() {
        // Building a player head from a client's tag would look its owner up at Mojang, once per name sent.
        List<Style> decoded = new ArrayList<>();
        List<String> lookups = profileLookups(() -> {
            for (String json : everyNesting(headContents("Alice"))) {
                Style read = SeamCodecs.STYLE.decode(styleJson(json));
                assertSameStyle(read, parseStyle(json).result().orElseThrow(() -> new AssertionError(json)));
                decoded.add(read);
            }
            for (String json : everyNesting(headLegacy("Bob"))) {
                DecoderException e =
                        assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(json)), json);
                assertTrue(e.getMessage().startsWith(LEGACY_ITEM_REFUSED), e.getMessage());
                String message = parseStyle(json).error().orElseThrow().message();
                assertTrue(message.startsWith(LEGACY_ITEM_REFUSED), message);
            }
        });
        assertEquals(List.of(), lookups, "decoding looked profiles up");
        // A stack whose tag holds an owner's name, built without the tag check (as a mod may build one).
        ItemStack head = new ItemStack(Items.PLAYER_HEAD);
        head.getOrCreateTag().putString("SkullOwner", "Carol");
        decoded.add(Style.EMPTY.withHoverEvent(
                new HoverEvent(HoverEvent.Action.SHOW_ITEM, new HoverEvent.ItemStackInfo(head))));
        lookups = profileLookups(() -> {
            for (Style style : decoded) {
                assertRoundTrip(SeamCodecs.STYLE, style, access, SeamCodecsTest::assertSameStyle);
                for (DynamicOps<?> ops : List.of(JsonOps.INSTANCE, NbtOps.INSTANCE)) {
                    assertStyleCodecRoundTrip(ops, style);
                }
            }
        });
        assertEquals(List.of(), lookups, "encoding looked profiles up");
        assertEquals(9, decoded.size());
    }

    @Test
    void styleRefusesLegacyItemsVanillaWouldBuild() {
        // Vanilla reads a legacy show_item by building the stack, which may rewrite its tag (a player head's owner)
        // and gives a damageable item Damage:0, so a legacy item with a tag, or a damageable one, is refused.
        for (String value : List.of("{id:\"minecraft:stone\",Count:1b,tag:{CustomModelData:3}}",
                "{id:\"minecraft:player_head\",Count:1b,tag:{SkullOwner:\"Bob\"}}",
                "{id:\"minecraft:diamond_sword\",Count:1b}",
                "{id:\"minecraft:diamond_sword\",Count:1b,tag:{Damage:0}}")) {
            for (String json : everyNesting(json("action", "show_item", "value", value))) {
                DecoderException e =
                        assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(json)), json);
                assertTrue(e.getMessage().startsWith(LEGACY_ITEM_REFUSED), e.getMessage());
                String message = parseStyle(json).error().orElseThrow().message();
                assertTrue(message.startsWith(LEGACY_ITEM_REFUSED), message);
            }
        }
        // Any other legacy item is read in the contents form, as vanilla's own legacy reader reads it: the item and
        // its count (keys vanilla's hover value does not keep, such as Forge's ForgeCaps, are dropped as there).
        Map<String, ItemStack> accepted = Map.of(
                "{id:\"minecraft:stone\",Count:2b}", new ItemStack(Items.STONE, 2),
                "{id:\"stone\",Count:64b,ForgeCaps:{x:1},Other:1}", new ItemStack(Items.STONE, 64),
                "{Count:127b,id:\"minecraft:player_head\"}", new ItemStack(Items.PLAYER_HEAD, 127));
        accepted.forEach((value, stack) -> {
            JsonObject hover = json("action", "show_item", "value", value);
            HoverEvent expected = new HoverEvent(HoverEvent.Action.SHOW_ITEM, new HoverEvent.ItemStackInfo(stack));
            assertEquals(expected, HoverEvent.deserialize(hover), "vanilla's own legacy reader agrees");
            String json = json("text", "", "hoverEvent", hover).toString();
            assertEquals(expected, SeamCodecs.STYLE.decode(styleJson(json)).getHoverEvent(), json);
            assertEquals(expected, parseStyle(json).result().orElseThrow().getHoverEvent(), json);
        });
        // A legacy entity, whose name is JSON text, is read in the contents form as vanilla's legacy reader reads it.
        for (String json : legacyEntityStyles(",name:'{\"text\":\"Bob\",\"bold\":true}'")) {
            JsonObject hover = JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("hoverEvent");
            Style read = SeamCodecs.STYLE.decode(styleJson(json));
            if (hover.get("action").getAsString().equals("show_entity")) {
                assertEquals(HoverEvent.deserialize(hover), read.getHoverEvent(), json);
            }
            assertSameStyle(read, parseStyle(json).result().orElseThrow());
        }
    }

    /** Style JSON holding the hover event at the top, and inside a hover text. */
    private static List<String> topAndNested(String hover) {
        return List.of("{\"text\":\"\",\"hoverEvent\":" + hover + "}",
                "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":{\"text\":\"tip\","
                        + "\"hoverEvent\":" + hover + "}}}");
    }

    /** Asserts both codecs refuse the style JSON with the same message, and returns it. */
    private static String assertStyleRefused(String json) {
        DataResult<Style> read = parseStyle(json);
        String message = read.error().orElseThrow(() -> new AssertionError("accepted: " + json + " as " + read))
                .message();
        // NBT holds no null, so a JSON null reaches STYLE_CODEC alone. Over NBT, keys may come in another order, so
        // only the part of the message before any quoted input must match.
        if (!hasNull(JsonParser.parseString(json))) {
            DecoderException e =
                    assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(json)), json);
            assertEquals(problem(message), problem(e.getMessage()), json);
        }
        return message;
    }

    /** A refusal message up to the input it quotes, if any (after ": ", or JSON starting with "{" or "["). */
    private static String problem(String message) {
        int end = message.length();
        for (String start : List.of(": ", "{", "[")) {
            int at = message.indexOf(start);
            if (at >= 0) {
                end = Math.min(end, at);
            }
        }
        return message.substring(0, end);
    }

    /** Asserts both codecs read the style JSON as the expected style, and that it round trips through both. */
    private static void assertStyleRead(Style expected, String json) {
        assertSameStyle(expected, SeamCodecs.STYLE.decode(styleJson(json)));
        assertSameStyle(expected, parseStyle(json).result().orElseThrow(() -> new AssertionError(json)));
        assertRoundTrip(SeamCodecs.STYLE, expected, access, SeamCodecsTest::assertSameStyle);
        for (DynamicOps<?> ops : List.of(JsonOps.INSTANCE, NbtOps.INSTANCE)) {
            assertStyleCodecRoundTrip(ops, expected);
        }
    }

    @Test
    void styleRefusesEmptyOrNullComponentsAtAnyDepth() {
        String pig = "\"type\":\"minecraft:pig\",\"id\":\"" + ENTITY_ID + "\"";
        // Vanilla 1.20.1 reads an empty array, an array of components that all read as nothing, or a JSON null as no
        // component: it drops the hover event or the name, or keeps a null argument that it writes back as "null".
        // Each case names the check that refuses it, so a case left to a safety net in readStyle fails here.
        String empty = "Empty array";
        String nul = "Null";
        Map<String, String> hovers = new LinkedHashMap<>();
        hovers.put("{\"action\":\"show_text\",\"contents\":[]}", "Hover event show_text with null or empty contents");
        hovers.put("{\"action\":\"show_text\",\"contents\":[[]]}", empty);
        hovers.put("{\"action\":\"show_text\",\"contents\":[[],\"a\"]}", empty);
        hovers.put("{\"action\":\"show_text\",\"contents\":[\"a\",[]]}", empty);
        hovers.put("{\"action\":\"show_text\",\"contents\":null}", "Hover event show_text without its contents");
        hovers.put("{\"action\":\"show_text\",\"contents\":{\"text\":\"tip\",\"hoverEvent\":{\"action\":\"show_text\","
                + "\"contents\":[[]]}}}", empty);
        hovers.put("{\"action\":\"show_text\",\"value\":[]}", empty);
        hovers.put("{\"action\":\"show_text\",\"value\":[[]]}", empty);
        // Vanilla's legacy item and entity readers throw for these.
        hovers.put("{\"action\":\"show_item\",\"value\":[]}", "Hover event show_item that 1.20.1 cannot read");
        hovers.put("{\"action\":\"show_entity\",\"value\":[]}", "Hover event show_entity that 1.20.1 cannot read");
        hovers.put("{\"action\":\"show_entity\",\"contents\":{" + pig + ",\"name\":[]}}", empty);
        hovers.put("{\"action\":\"show_entity\",\"contents\":{" + pig + ",\"name\":null}}", nul);
        hovers.put("{\"action\":\"show_text\",\"contents\":{\"translate\":\"x\",\"with\":[[]]}}", empty);
        hovers.put("{\"action\":\"show_text\",\"contents\":{\"text\":\"a\",\"extra\":[[]]}}", empty);
        hovers.put("{\"action\":\"show_text\",\"contents\":{\"translate\":\"x\",\"with\":[null]}}", nul);
        hovers.put("{\"action\":\"show_text\",\"contents\":{\"text\":\"a\",\"extra\":[null]}}", nul);
        hovers.put("{\"action\":\"show_text\",\"contents\":{\"text\":\"a\",\"ignored\":null}}", nul);
        hovers.put("{\"action\":\"show_text\",\"contents\":{\"text\":\"a\",\"ignored\":[]}}", empty);
        hovers.forEach((hover, prefix) -> {
            for (String json : topAndNested(hover)) {
                String message = assertStyleRefused(json);
                assertTrue(message.startsWith(prefix), json + " gave: " + message);
            }
        });
        // A legacy show_entity name is JSON text inside the SNBT; vanilla reads one of [] or null as no name.
        Map<String, String> names = Map.of(",name:'[]'", empty, ",name:'null'", nul, ",name:'[[]]'", empty,
                ",name:'{\"text\":\"n\",\"extra\":[[]]}'", empty, ",name:'{\"translate\":\"x\",\"with\":[[]]}'", empty);
        names.forEach((name, prefix) -> {
            for (String json : legacyEntityStyles(name)) {
                String message = assertStyleRefused(json);
                assertTrue(message.startsWith(prefix), json + " gave: " + message);
            }
        });
        // The same through NBT, which has empty lists but no nulls.
        for (String hover : List.of("{\"action\":\"show_text\",\"contents\":[[]]}",
                "{\"action\":\"show_entity\",\"contents\":{" + pig + ",\"name\":[]}}",
                "{\"action\":\"show_text\",\"contents\":{\"translate\":\"x\",\"with\":[[]]}}")) {
            for (String json : topAndNested(hover)) {
                Tag nbt = JsonOps.INSTANCE.convertTo(NbtOps.INSTANCE, JsonParser.parseString(json));
                String message = SeamCodecs.STYLE_CODEC.parse(NbtOps.INSTANCE, nbt).error()
                        .orElseThrow(() -> new AssertionError("accepted: " + nbt)).message();
                assertTrue(message.startsWith(empty), nbt + " gave: " + message);
            }
        }
    }

    @Test
    void styleRefusesLegacyEntityNamesThatAreNotJsonWhitespace() {
        // Vanilla 1.20.1 reads a legacy name with strict JSON, whose whitespace is only space, tab, CR and LF: a name
        // of any other blank character fails to parse, and vanilla drops the whole hover event.
        for (String blank : List.of("\u000b", "\u001f", "　", " \u000b ", " ")) {
            for (String json : legacyEntityStyles(",name:" + StringTag.quoteAndEscape(blank))) {
                String message = assertStyleRefused(json);
                assertTrue(message.startsWith("Hover event show_entity whose name is not one JSON value"), message);
            }
        }
        // A name that is empty or only JSON whitespace is read as no name.
        for (String blank : List.of("", " ", " \t\r\n ")) {
            String json = legacyEntityStyles(",name:" + StringTag.quoteAndEscape(blank)).get(0);
            assertStyleRead(entityStyle(null), json);
        }
    }

    /** Every place a show_entity hover can nest inside a style, each holding the given entity type. */
    private static List<Style> entityTypeInEveryNesting(EntityType<?> type) {
        Style entity = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ENTITY,
                new HoverEvent.EntityTooltipInfo(type, ENTITY_ID, null)));
        Component holder = Component.literal("x").withStyle(entity);
        Optional<Component> separator = Optional.of(holder);
        List<Component> texts = List.of(holder, Component.literal("tip").append(holder),
                Component.translatable("seamkit.test.tip", holder), Component.selector("@p", separator),
                Component.nbt("Items", false, separator,
                        new StorageDataSource(new ResourceLocation("seamkit", "test"))));
        List<Style> styles = new ArrayList<>(List.of(entity));
        for (Component text : texts) {
            styles.add(Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, text)));
        }
        styles.add(Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ENTITY,
                new HoverEvent.EntityTooltipInfo(EntityType.PIG, ENTITY_ID, holder))));
        return styles;
    }

    @Test
    void styleRefusesUnregisteredEntityTypesWhenWriting() {
        // The entity type registry is defaulted: vanilla 1.20.1 writes a type that is not registered as the pig, so
        // the receiver would read another entity type. Writing refuses it, wherever it nests.
        EntityType<?> unregistered = EntityType.Builder.of((type, level) -> null, MobCategory.MISC).noSave()
                .build("seamkit_test_unregistered");
        assertEquals(EntityType.PIG, BuiltInRegistries.ENTITY_TYPE.get(BuiltInRegistries.ENTITY_TYPE.getKey(
                unregistered)), "the registry answers its default for a type it does not hold");
        List<Style> styles = entityTypeInEveryNesting(unregistered);
        // The message names the place, and never describes the type through its own text: an unregistered type's
        // description id is built from the registry's default key, so it would read "entity.minecraft.pig".
        List<String> places = List.of("", " in a hover text", " in a sibling in a hover text",
                " in a translation argument in a hover text", " in a selector separator in a hover text",
                " in an NBT separator in a hover text", " in an entity name");
        assertEquals(places.size(), styles.size());
        for (int i = 0; i < styles.size(); i++) {
            Style style = styles.get(i);
            String expected = "Hover event show_entity with an unregistered entity type" + places.get(i)
                    + " in a style (1.20.1 would write the entity type registry's default instead)";
            RegistryFriendlyByteBuf buf = newBuf();
            EncoderException e = assertThrows(EncoderException.class, () -> SeamCodecs.STYLE.encode(buf, style));
            assertEquals(expected, e.getMessage());
            assertEquals(0, buf.writerIndex(), "nothing is written");
            for (DynamicOps<?> ops : List.of(JsonOps.INSTANCE, NbtOps.INSTANCE)) {
                String message = SeamCodecs.STYLE_CODEC.encodeStart(ops, style).error()
                        .orElseThrow(() -> new AssertionError("written: " + style)).message();
                assertEquals(expected, message);
            }
            assertTrue(!e.getMessage().contains("pig"), e.getMessage());
        }
        // A registered type in the same places is written.
        for (Style style : entityTypeInEveryNesting(EntityType.CREEPER)) {
            assertRoundTrip(SeamCodecs.STYLE, style, access, SeamCodecsTest::assertSameStyle);
            assertStyleCodecRoundTrip(JsonOps.INSTANCE, style);
        }
    }

    @Test
    void styleKeepsAnEmptyTranslationArgumentList() {
        // An empty argument list is valid: vanilla 1.20.1 reads it as a translation with no arguments.
        Component tip = Component.translatable("seamkit.test.tip");
        String hover = "{\"action\":\"show_text\",\"contents\":{\"translate\":\"seamkit.test.tip\",\"with\":[]}}";
        Style top = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, tip));
        Style nested = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                Component.literal("tip").withStyle(top)));
        List<String> json = topAndNested(hover);
        assertStyleRead(top, json.get(0));
        assertStyleRead(nested, json.get(1));
        Component read = SeamCodecs.STYLE.decode(styleJson(json.get(0))).getHoverEvent()
                .getValue(HoverEvent.Action.SHOW_TEXT);
        assertEquals(0, ((TranslatableContents) read.getContents()).getArgs().length, read.toString());
        // In a legacy entity name too.
        assertStyleRead(entityStyle(tip), legacyEntityStyles(",name:'{\"translate\":\"seamkit.test.tip\",\"with\":[]}'")
                .get(0));
    }

    private static final List<String> FORMATTING_KEYS =
            List.of("bold", "italic", "underlined", "strikethrough", "obfuscated");

    @Test
    void styleRefusesNonBooleanFormattingAtAnyDepth() {
        // Vanilla 1.20.1 reads "true" and ["true"] as true inside a hover text, and anything else that is not a
        // boolean as false or not at all; 1.21 refuses them all.
        for (String key : FORMATTING_KEYS) {
            for (String value : List.of("\"true\"", "[\"true\"]", "[true]", "\"false\"", "\"yes\"", "{}")) {
                for (String contents : List.of("{\"text\":\"tip\",\"" + key + "\":" + value + "}",
                        "{\"text\":\"tip\",\"extra\":[{\"text\":\"x\",\"" + key + "\":" + value + "}]}",
                        "{\"translate\":\"x\",\"with\":[{\"text\":\"x\",\"" + key + "\":" + value + "}]}")) {
                    for (String json : topAndNested("{\"action\":\"show_text\",\"contents\":" + contents + "}")) {
                        String message = assertStyleRefused(json);
                        assertTrue(message.startsWith("Style " + key + " must be a boolean"), message);
                    }
                }
            }
        }
        // An NBT component's interpret flag, and a legacy show_text value.
        for (String hover : List.of(
                "{\"action\":\"show_text\",\"contents\":{\"nbt\":\"Items\",\"storage\":\"seamkit:test\","
                        + "\"interpret\":\"true\"}}",
                "{\"action\":\"show_text\",\"value\":{\"text\":\"tip\",\"italic\":\"true\"}}")) {
            for (String json : topAndNested(hover)) {
                String message = assertStyleRefused(json);
                assertTrue(message.startsWith("Style ") && message.contains(" must be a boolean"), message);
            }
        }
        // A boolean is read as written, and so is a number, as DFU's JsonOps reads one (only its low byte counts).
        for (String value : List.of("true", "1", "257")) {
            Style expected = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                    Component.literal("tip").withStyle(s -> s.withBold(true))));
            assertStyleRead(expected, topAndNested(
                    "{\"action\":\"show_text\",\"contents\":{\"text\":\"tip\",\"bold\":" + value + "}}").get(0));
        }
    }

    @Test
    void styleRefusesBadColoursAtAnyDepth() {
        // Inside a hover text vanilla 1.20.1 drops a colour it cannot read; 1.21 refuses it.
        for (String value : List.of("\"not_a_colour\"", "\"GOLD\"", "\"#12345G\"", "\"\"", "5", "true", "[\"gold\"]",
                "{}")) {
            for (String contents : List.of("{\"text\":\"tip\",\"color\":" + value + "}",
                    "{\"text\":\"tip\",\"extra\":[{\"text\":\"x\",\"color\":" + value + "}]}")) {
                for (String json : topAndNested("{\"action\":\"show_text\",\"contents\":" + contents + "}")) {
                    String message = assertStyleRefused(json);
                    assertTrue(message.startsWith("Invalid style color"), message);
                }
            }
            assertStyleRefused("{\"text\":\"\",\"color\":" + value + "}");
        }
        // R289: 1.20.1 reads a colour outside 0..#FFFFFF, which 1.21 refuses ("Color value out of range"); reading
        // refuses it at any depth, naming it as sent.
        for (String value : List.of("#-1", "#1000000", "#7FFFFFFF", "#-FFFFFF")) {
            List<String> styles = new ArrayList<>(topAndNested(
                    "{\"action\":\"show_text\",\"contents\":{\"text\":\"tip\",\"color\":\"" + value + "\"}}"));
            styles.add("{\"text\":\"\",\"color\":\"" + value + "\"}");
            styles.addAll(legacyEntityStyles(",name:'{\"text\":\"n\",\"color\":\"" + value + "\"}'"));
            for (String json : styles) {
                String message = assertStyleRefused(json);
                assertEquals("Color value out of range in a style: " + value, message, json);
            }
        }
        // Writing a colour outside that range, which a 1.20.1 TextColor can hold, writes its low 24 bits, as 1.21's
        // TextColor keeps them, so it reads back as the masked colour, at the top and nested.
        Map<Integer, Integer> masked = Map.of(-1, 0xFFFFFF, 0x1000000, 0, 0x7F12AB34, 0x12AB34);
        masked.forEach((value, low) -> {
            Style written = Style.EMPTY.withColor(value);
            Style expected = Style.EMPTY.withColor(low);
            List<Style> pairs = List.of(written, expected,
                    Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                            Component.literal("tip").withStyle(written))),
                    Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                            Component.literal("tip").withStyle(expected))));
            for (int i = 0; i < pairs.size(); i += 2) {
                Style style = pairs.get(i);
                Style back = pairs.get(i + 1);
                RegistryFriendlyByteBuf buf = newBuf();
                SeamCodecs.STYLE.encode(buf, style);
                assertSameStyle(back, SeamCodecs.STYLE.decode(buf));
                for (DynamicOps<?> ops : List.of(JsonOps.INSTANCE, NbtOps.INSTANCE)) {
                    assertSameStyle(back, decodeWith(ops, style));
                }
            }
            JsonElement json = SeamCodecs.STYLE_CODEC.encodeStart(JsonOps.INSTANCE, written).result().orElseThrow();
            assertEquals(String.format(Locale.ROOT, "#%06X", low), json.getAsJsonObject().get("color").getAsString());
        });
        // A colour vanilla reads is accepted at any depth.
        for (String value : List.of("gold", "#12AB34")) {
            TextColor colour = TextColor.parseColor(value);
            assertStyleRead(Style.EMPTY.withColor(colour), "{\"text\":\"\",\"color\":\"" + value + "\"}");
            assertStyleRead(Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                    Component.literal("tip").withStyle(s -> s.withColor(colour)))), topAndNested(
                    "{\"action\":\"show_text\",\"contents\":{\"text\":\"tip\",\"color\":\"" + value + "\"}}").get(0));
        }
    }

    @Test
    void styleRefusesNumbersAsFormattingInLegacyEntityNames() {
        // A legacy entity name is JSON text inside the SNBT, never stored through NBT ops, so a number under a
        // formatting key there is not a stored boolean: vanilla 1.20.1 would take it for false.
        Map<String, String> refused = Map.of(
                ",name:'{\"text\":\"n\",\"bold\":1}'", "bold",
                ",name:'{\"text\":\"n\",\"italic\":0}'", "italic",
                ",name:'{\"text\":\"n\",\"extra\":[{\"text\":\"m\",\"obfuscated\":1}]}'", "obfuscated",
                ",name:'{\"nbt\":\"Items\",\"storage\":\"seamkit:test\",\"interpret\":1}'", "interpret",
                ",name:'{\"text\":\"n\",\"underlined\":\"true\"}'", "underlined",
                ",name:'{\"text\":\"n\",\"color\":\"not_a_colour\"}'", "color");
        refused.forEach((name, key) -> {
            for (String json : legacyEntityStyles(name)) {
                String message = assertStyleRefused(json);
                String expected = key.equals("color") ? "Invalid style color" : "Style " + key + " must be a boolean";
                assertTrue(message.startsWith(expected), message);
            }
        });
        // A boolean there is read as written.
        assertStyleRead(entityStyle(Component.literal("n").withStyle(s -> s.withBold(true))),
                legacyEntityStyles(",name:'{\"text\":\"n\",\"bold\":true}'").get(0));
    }

    @Test
    void styleReadsShortUuidFormsAsTheCanonicalUuid() {
        // Java 17's UUID.fromString, which vanilla 1.20.1's reader uses, accepts short forms; the id is written back
        // in the canonical form, the same UUID.
        UUID canonical = UUID.fromString("00000001-0001-0001-0001-000000000001");
        assertEquals(canonical, UUID.fromString("1-1-1-1-1"));
        // 1.21 also reads, and writes, an id as an int array; 1.20.1's reader takes only a string (R294).
        for (String json : topAndNested(
                "{\"action\":\"show_entity\",\"contents\":{\"type\":\"minecraft:pig\",\"id\":[1,1,1,1]}}")) {
            String message = assertStyleRefused(json);
            assertTrue(message.startsWith("Hover event show_entity whose id is not a UUID"), message);
        }
        Style expected = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ENTITY,
                new HoverEvent.EntityTooltipInfo(EntityType.PIG, canonical, null)));
        for (String hover : List.of(
                "{\"action\":\"show_entity\",\"contents\":{\"type\":\"minecraft:pig\",\"id\":\"1-1-1-1-1\"}}",
                "{\"action\":\"show_entity\",\"value\":\"{type:\\\"minecraft:pig\\\",id:\\\"1-1-1-1-1\\\"}\"}")) {
            for (String json : topAndNested(hover)) {
                Style read = SeamCodecs.STYLE.decode(styleJson(json));
                assertSameStyle(read, parseStyle(json).result().orElseThrow(() -> new AssertionError(json)));
                assertRoundTrip(SeamCodecs.STYLE, read, access, SeamCodecsTest::assertSameStyle);
                assertStyleCodecRoundTrip(JsonOps.INSTANCE, read);
            }
            String json = topAndNested(hover).get(0);
            assertStyleRead(expected, json);
            JsonElement written = SeamCodecs.STYLE_CODEC.encodeStart(JsonOps.INSTANCE, parseStyle(json).result()
                    .orElseThrow()).result().orElseThrow();
            assertEquals(canonical.toString(), written.getAsJsonObject().getAsJsonObject("hoverEvent")
                    .getAsJsonObject("contents").get("id").getAsString());
        }
    }

    @Test
    void styleMessagesNeverShowArgumentStandIns() {
        // L1: vanilla's message for a component it cannot read quotes the JSON it read, in which the codec has put a
        // stand-in for each number argument; the message shows the argument as sent instead.
        String json = "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":{\"with\":[5]}}}";
        String message = parseStyle(json).error().orElseThrow().message();
        DecoderException e = assertThrows(DecoderException.class, () -> SeamCodecs.STYLE.decode(styleJson(json)));
        for (String text : List.of(message, e.getMessage())) {
            assertTrue(text.contains("{\"with\":[5]}"), text);
            assertTrue(!text.contains("seamkit:argument") && !text.contains("u0000"), text);
        }
        // With eleven arguments the stand-in ending in 1 starts the one ending in 10: each is still replaced whole.
        String many = "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":"
                + "{\"with\":[1,2,3,4,5,6,7,8,9,10,11]}}}";
        String manyMessage = parseStyle(many).error().orElseThrow().message();
        assertTrue(manyMessage.contains("[1,2,3,4,5,6,7,8,9,10,11]"), manyMessage);
    }

    @Test
    void styleChecksComponentKeysOnlyOnComponents() {
        // R296: show_item contents are not a component, so an nbt or interpret key in them is not read, by 1.20.1 or
        // by 1.21.1; neither are the keys of a click event, a hover event or a show_entity's contents.
        Style stone = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ITEM,
                new HoverEvent.ItemStackInfo(new ItemStack(Items.STONE))));
        for (String json : List.of(
                "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_item\",\"contents\":{\"id\":\"minecraft:stone\","
                        + "\"nbt\":\"p\",\"interpret\":\"x\"}}}",
                "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_item\",\"contents\":{\"id\":\"minecraft:stone\","
                        + "\"nbt\":true,\"text\":true,\"insertion\":true}}}")) {
            assertSameStyle(stone, parseStyle(json).result().orElseThrow(() -> new AssertionError(parseStyle(json))));
            assertSameStyle(stone, SeamCodecs.STYLE.decode(styleJson(json)));
        }
        Style click = Style.EMPTY.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, "https://example.com"));
        String json = "{\"text\":\"\",\"clickEvent\":{\"action\":\"open_url\",\"value\":\"https://example.com\","
                + "\"nbt\":\"p\",\"interpret\":\"x\"}}";
        assertSameStyle(click, parseStyle(json).result().orElseThrow(() -> new AssertionError(parseStyle(json))));
        assertSameStyle(click, SeamCodecs.STYLE.decode(styleJson(json)));
        // The hover event object, a show_entity's contents and a score's inner object are not components either: an
        // nbt key there would make them read as the nbt kind, and the interpret beside it would then be refused.
        Map<String, Style> notComponents = new LinkedHashMap<>();
        notComponents.put("{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":\"a\","
                + "\"nbt\":\"p\",\"interpret\":\"x\"}}", Style.EMPTY.withHoverEvent(
                        new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("a"))));
        notComponents.put("{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_entity\",\"contents\":"
                + "{\"type\":\"minecraft:pig\",\"id\":\"" + ENTITY_ID + "\",\"nbt\":\"p\",\"interpret\":\"x\"}}}",
                Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ENTITY,
                        new HoverEvent.EntityTooltipInfo(EntityType.PIG, ENTITY_ID, null))));
        notComponents.put("{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":{\"score\":"
                + "{\"name\":\"n\",\"objective\":\"o\",\"nbt\":\"p\",\"interpret\":\"x\"}}}}",
                Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.score("n", "o"))));
        notComponents.forEach((input, expected) -> {
            assertSameStyle(expected, parseStyle(input).result()
                    .orElseThrow(() -> new AssertionError(input + " -> " + parseStyle(input))));
            assertSameStyle(expected, SeamCodecs.STYLE.decode(styleJson(input)));
        });
    }

    @Test
    void styleChecksInterpretOnlyOnNbtComponents() {
        // R295: vanilla 1.20.1 reads interpret only for the nbt kind of component, as 1.21.1 does; on any other kind
        // both ignore the key. The formatting keys are style keys, read on every component.
        Map<String, Component> ignored = new LinkedHashMap<>();
        ignored.put("{\"text\":\"a\",\"interpret\":\"x\"}", Component.literal("a"));
        ignored.put("{\"translate\":\"k\",\"interpret\":5}", Component.translatable("k"));
        ignored.put("{\"score\":{\"name\":\"n\",\"objective\":\"o\"},\"interpret\":\"x\"}",
                Component.score("n", "o"));
        ignored.put("{\"selector\":\"@p\",\"interpret\":[\"x\"]}", Component.selector("@p", Optional.empty()));
        ignored.put("{\"keybind\":\"key.jump\",\"interpret\":{}}", Component.keybind("key.jump"));
        ignored.put("{\"text\":\"a\",\"nbt\":\"p\",\"interpret\":\"x\"}", Component.literal("a"));
        ignored.forEach((contents, expected) -> {
            Style style = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, expected));
            String json = "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":" + contents + "}}";
            assertSameStyle(style, parseStyle(json).result().orElseThrow(() -> new AssertionError(parseStyle(json))));
            assertSameStyle(style, SeamCodecs.STYLE.decode(styleJson(json)));
        });
        // On an nbt component interpret is still checked, and the formatting keys on every kind.
        Map<String, String> checked = new LinkedHashMap<>();
        checked.put("{\"nbt\":\"p\",\"storage\":\"a:b\",\"interpret\":\"x\"}", "Style interpret must be a boolean");
        checked.put("{\"text\":\"a\",\"bold\":\"x\"}", "Style bold must be a boolean");
        checked.put("{\"keybind\":\"k\",\"italic\":\"x\"}", "Style italic must be a boolean");
        checked.forEach((kind, expected) -> {
            for (String json : topAndNested("{\"action\":\"show_text\",\"contents\":" + kind + "}")) {
                String message = assertStyleRefused(json);
                assertTrue(message.startsWith(expected), json + " gave: " + message);
            }
        });
    }

    @Test
    void styleChecksStringPositionsOnlyOfTheKindVanillaReads() {
        // R295: vanilla 1.20.1's component reader reads one kind of component, the first present of text, translate
        // (with fallback and with), score, selector (with separator), keybind and nbt (with separator and the first
        // of block, entity and storage), and ignores the other kinds' keys; so does the string check. (1.21.1 picks
        // the kind differently; the kit follows 1.20.1, see NOTES.)
        Map<String, Component> ignored = new LinkedHashMap<>();
        ignored.put("{\"text\":\"a\",\"translate\":true}", Component.literal("a"));
        ignored.put("{\"text\":\"a\",\"separator\":true}", Component.literal("a"));
        ignored.put("{\"text\":\"a\",\"score\":{\"name\":true,\"objective\":\"o\"}}", Component.literal("a"));
        ignored.put("{\"text\":\"a\",\"keybind\":true,\"selector\":true,\"nbt\":true}", Component.literal("a"));
        ignored.put("{\"nbt\":\"p\",\"block\":\"b\",\"entity\":true,\"storage\":true}",
                Component.nbt("p", false, Optional.empty(), new BlockDataSource("b")));
        ignored.put("{\"keybind\":\"key.jump\",\"nbt\":true,\"separator\":true}", Component.keybind("key.jump"));
        // R296: the order itself. Each object holds an earlier kind and a later kind's key with a bad value; it reads
        // as the earlier kind, so every swap of two adjacent kinds in 1.20.1's order breaks one of these.
        ignored.put("{\"translate\":\"k\",\"score\":{\"name\":true,\"objective\":\"o\"}}",
                Component.translatable("k"));
        ignored.put("{\"translate\":\"k\",\"selector\":true}", Component.translatable("k"));
        ignored.put("{\"score\":{\"name\":\"n\",\"objective\":\"o\"},\"selector\":true}", Component.score("n", "o"));
        ignored.put("{\"score\":{\"name\":\"n\",\"objective\":\"o\"},\"keybind\":true}", Component.score("n", "o"));
        ignored.put("{\"selector\":\"@p\",\"keybind\":true}", Component.selector("@p", Optional.empty()));
        ignored.forEach((contents, expected) -> {
            Style style = Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, expected));
            String json = "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":" + contents + "}}";
            assertSameStyle(style, parseStyle(json).result().orElseThrow(() -> new AssertionError(parseStyle(json))));
            assertSameStyle(style, SeamCodecs.STYLE.decode(styleJson(json)));
        });
        // From NBT, a number under another kind's key is ignored too.
        CompoundTag contents = new CompoundTag();
        contents.putString("text", "a");
        contents.putInt("fallback", 5);
        CompoundTag hover = new CompoundTag();
        hover.putString("action", "show_text");
        hover.put("contents", contents);
        CompoundTag tag = new CompoundTag();
        tag.put("hoverEvent", hover);
        assertSameStyle(Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("a"))),
                SeamCodecs.STYLE_CODEC.parse(NbtOps.INSTANCE, tag).result().orElseThrow());
        // Each kind's own keys are still checked.
        Map<String, String> checked = new LinkedHashMap<>();
        checked.put("{\"text\":true,\"translate\":\"k\"}", "Style text must be a string");
        checked.put("{\"translate\":\"k\",\"fallback\":true,\"score\":true}", "Style fallback must be a string");
        checked.put("{\"translate\":\"k\",\"with\":[{\"text\":true}]}", "Style text must be a string");
        checked.put("{\"score\":{\"name\":\"n\",\"objective\":true},\"selector\":\"@p\"}",
                "Style score objective must be a string");
        checked.put("{\"selector\":\"@p\",\"separator\":true}", "Style text component must be a string");
        checked.put("{\"selector\":true}", "Style selector must be a string");
        checked.put("{\"keybind\":true,\"nbt\":\"p\"}", "Style keybind must be a string");
        checked.put("{\"nbt\":true,\"storage\":\"a:b\"}", "Style nbt must be a string");
        checked.put("{\"nbt\":\"p\",\"block\":true}", "Style block must be a string");
        checked.put("{\"nbt\":\"p\",\"entity\":true,\"storage\":\"a:b\"}", "Style entity must be a string");
        checked.put("{\"nbt\":\"p\",\"storage\":true}", "Style storage must be a string");
        checked.put("{\"nbt\":\"p\",\"storage\":\"a:b\",\"separator\":[true]}",
                "Style text component must be a string");
        checked.put("{\"text\":\"a\",\"font\":true}", "Style font must be a string");
        checked.put("{\"keybind\":\"k\",\"extra\":[true]}", "Style text component must be a string");
        checked.forEach((kind, expected) -> {
            for (String json : topAndNested("{\"action\":\"show_text\",\"contents\":" + kind + "}")) {
                String message = assertStyleRefused(json);
                assertTrue(message.startsWith(expected), json + " gave: " + message);
            }
        });
    }

    @Test
    void styleRefusesNonFiniteArgumentsInJson() {
        // R291: JSON cannot hold a NaN or infinite number. A JSON number that reads as one (1e400 reads as an infinite
        // float) is refused, and so is writing one to JSON; NBT and STYLE carry them as they are.
        String json = "{\"text\":\"\",\"hoverEvent\":{\"action\":\"show_text\",\"contents\":{\"translate\":"
                + "\"commands.kill.success.single\",\"with\":[1e400]}}}";
        String message = parseStyle(json).error().orElseThrow().message();
        assertEquals("Translation argument 1e400 in a style is not a finite number, which JSON cannot hold", message);
        for (Object argument : List.of(Float.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Float.NaN, Double.NaN)) {
            for (Style style : translationArgumentStyles(argument)) {
                String written = SeamCodecs.STYLE_CODEC.encodeStart(JsonOps.INSTANCE, style).error().orElseThrow()
                        .message();
                assertTrue(written.startsWith("Translation argument " + argument + " in a style is not a finite"),
                        written);
                assertSameStyle(style, decodeWith(NbtOps.INSTANCE, style));
                assertRoundTrip(SeamCodecs.STYLE, style, access, SeamCodecsTest::assertSameStyle);
            }
        }
    }

    @Test
    void styleRefusesNonStringsInStringPositions() {
        // R293: 1.21 reads a string position through DFU's getStringValue, which takes a string or a number from
        // JSON and only a string tag from NBT; vanilla 1.20.1 would read a boolean there as its text.
        String pig = "\"type\":\"minecraft:pig\",\"id\":\"" + ENTITY_ID + "\"";
        Map<String, String> nested = new LinkedHashMap<>();
        nested.put("{\"action\":\"show_text\",\"contents\":true}", "Style text component must be a string");
        nested.put("{\"action\":\"show_text\",\"value\":true}", "Style text component must be a string");
        nested.put("{\"action\":\"show_text\",\"contents\":{\"text\":true}}", "Style text must be a string");
        nested.put("{\"action\":\"show_text\",\"contents\":{\"text\":\"a\",\"extra\":[true]}}",
                "Style text component must be a string");
        nested.put("{\"action\":\"show_text\",\"contents\":{\"translate\":\"k\",\"with\":[[true]]}}",
                "Style text component must be a string");
        nested.put("{\"action\":\"show_text\",\"contents\":{\"translate\":\"k\",\"fallback\":true}}",
                "Style fallback must be a string");
        nested.put("{\"action\":\"show_text\",\"contents\":{\"keybind\":true}}", "Style keybind must be a string");
        nested.put("{\"action\":\"show_text\",\"contents\":{\"score\":{\"name\":true,\"objective\":\"o\"}}}",
                "Style score name must be a string");
        nested.put("{\"action\":\"show_text\",\"contents\":{\"text\":\"a\",\"insertion\":true}}",
                "Style insertion must be a string");
        nested.put("{\"action\":\"show_text\",\"contents\":{\"text\":\"a\",\"clickEvent\":"
                + "{\"action\":\"open_url\",\"value\":true}}}", "Style click event value must be a string");
        nested.put("{\"action\":\"show_entity\",\"contents\":{" + pig + ",\"name\":true}}",
                "Style text component must be a string");
        nested.forEach((hover, expected) -> {
            for (String json : topAndNested(hover)) {
                String message = assertStyleRefused(json);
                assertTrue(message.startsWith(expected), json + " gave: " + message);
            }
        });
        for (String json : List.of("{\"insertion\":true}", "{\"font\":true}",
                "{\"clickEvent\":{\"action\":\"open_url\",\"value\":true}}")) {
            assertTrue(parseStyle(json).error().orElseThrow().message().contains(" must be a string"), json);
        }
        for (String name : List.of(",name:'true'", ",name:'{\"text\":true}'")) {
            for (String json : legacyEntityStyles(name)) {
                assertTrue(assertStyleRefused(json).contains(" must be a string"), json);
            }
        }
        // From JSON a number in a string position reads as its text, as 1.21's JsonOps reads it.
        assertSameStyle(Style.EMPTY.withInsertion("5"), parseStyle("{\"insertion\":5}").result().orElseThrow());
        assertSameStyle(Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("5"))),
                parseStyle("{\"hoverEvent\":{\"action\":\"show_text\",\"contents\":5}}").result().orElseThrow());
        // From NBT only a string tag is a string.
        CompoundTag insertion = new CompoundTag();
        insertion.putInt("insertion", 5);
        CompoundTag hover = new CompoundTag();
        hover.putString("action", "show_text");
        hover.putByte("contents", (byte) 1);
        CompoundTag contents = new CompoundTag();
        contents.put("hoverEvent", hover);
        for (CompoundTag tag : List.of(insertion, contents)) {
            String message = SeamCodecs.STYLE_CODEC.parse(NbtOps.INSTANCE, tag).error().orElseThrow().message();
            assertTrue(message.contains(" must be a string"), message);
            RegistryFriendlyByteBuf buf = newBuf();
            buf.writeNbt(tag);
            assertDecoderException(() -> SeamCodecs.STYLE.decode(buf));
        }
    }

    private static byte[] bytes(ByteBuf buf) {
        byte[] out = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), out);
        return out;
    }
}
