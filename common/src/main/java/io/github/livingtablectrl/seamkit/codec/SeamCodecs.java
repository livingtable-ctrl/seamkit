package io.github.livingtablectrl.seamkit.codec;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.NbtContents;
import net.minecraft.network.chat.contents.SelectorContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Codecs that 1.21 keeps as static fields on vanilla classes ({@code ItemStack.STREAM_CODEC},
 * {@code ItemStack.OPTIONAL_STREAM_CODEC}, {@code ComponentSerialization.STREAM_CODEC}, {@code BlockPos.STREAM_CODEC},
 * {@code GlobalPos.STREAM_CODEC}, {@code Style.Serializer.TRUSTED_STREAM_CODEC}, {@code Style.Serializer.CODEC}).
 * Seam Kit cannot add fields to vanilla classes, so they live here.
 *
 * <p>Item stacks are written as a var-int count (0 means empty), a var-int item id, then the nullable full item tag
 * ({@link ItemStack#getTag()}). Malformed input throws {@link DecoderException}.
 */
public final class SeamCodecs {
    /**
     * An item stack that must not be empty. Encoding an empty stack throws {@link EncoderException}; decoding a
     * count of 0, a negative count, an unknown item id, or the air item throws {@link DecoderException}.
     *
     * <p>The count has no upper bound: any positive count decodes, as in 1.21's stream codecs, and mods may
     * raise the stack size above 99. 1.21's persistent codec does cap counts, so do not use this codec to validate
     * stack sizes.
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, ItemStack> ITEM_STACK = StreamCodec.of(
            (buf, stack) -> {
                if (stack.isEmpty()) {
                    throw new EncoderException("Empty ItemStack not allowed");
                }
                writeStack(buf, stack);
            },
            buf -> {
                ItemStack stack = readStack(buf);
                if (stack.isEmpty()) {
                    throw new DecoderException("Empty ItemStack not allowed");
                }
                return stack;
            });

    /**
     * An item stack that may be empty, which is the single count byte 0. A non-empty count with the air item decodes
     * to {@link ItemStack#EMPTY}.
     *
     * <p>The count has no upper bound, like {@link #ITEM_STACK}; see there for why.
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, ItemStack> OPTIONAL_ITEM_STACK = StreamCodec.of(
            (buf, stack) -> {
                if (stack.isEmpty()) {
                    buf.writeVarInt(0);
                } else {
                    writeStack(buf, stack);
                }
            },
            SeamCodecs::readStack);

    /**
     * A text component as vanilla's JSON string form. Vanilla 1.20.1 limits the JSON to 262144 characters in both
     * directions: encoding a longer component throws {@link EncoderException}, and decoding malformed or longer
     * input throws {@link DecoderException}.
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, Component> COMPONENT = StreamCodec.of(
            (buf, component) -> buf.writeComponent(component),
            buf -> {
                // Vanilla's parser answers null (no exception) for empty or "null" JSON.
                Component component = ByteBufCodecs.decoding("component", buf::readComponent);
                if (component == null) {
                    throw new DecoderException("Failed to read component: empty or null JSON");
                }
                return component;
            });

    /**
     * A block position packed into one long ({@link BlockPos#asLong()}), as 1.21's {@code BlockPos.STREAM_CODEC} and
     * vanilla 1.20.1's {@code FriendlyByteBuf#writeBlockPos}. Every long decodes to a position; fewer than 8 readable
     * bytes throw {@link DecoderException}.
     */
    public static final StreamCodec<ByteBuf, BlockPos> BLOCK_POS = StreamCodec.of(
            (buf, pos) -> buf.writeLong(pos.asLong()),
            buf -> BlockPos.of(ByteBufCodecs.decoding("block position", buf::readLong)));

    /**
     * A dimension and a position, as 1.21's {@code GlobalPos.STREAM_CODEC}: the dimension id as a UTF-8 string (see
     * {@link ByteBufCodecs#STRING_UTF8}), then the position as {@link #BLOCK_POS}. A dimension id that is not a valid
     * resource location throws {@link DecoderException}, whose message shows only the first 64 characters of it. The
     * dimension need not exist. A null dimension or position throws {@link EncoderException} before anything is
     * written.
     */
    public static final StreamCodec<ByteBuf, GlobalPos> GLOBAL_POS = StreamCodec.of(
            (buf, pos) -> {
                if (pos.dimension() == null || pos.pos() == null) {
                    throw new EncoderException("Cannot encode a global position with a null dimension or position");
                }
                ByteBufCodecs.STRING_UTF8.encode(buf, pos.dimension().location().toString());
                BLOCK_POS.encode(buf, pos.pos());
            },
            buf -> {
                String text = ByteBufCodecs.STRING_UTF8.decode(buf);
                ResourceLocation id = ResourceLocation.tryParse(text);
                if (id == null) {
                    // The id is client input of up to 32767 characters; echo only its start.
                    throw new DecoderException("Invalid dimension id: " + abbreviate(text));
                }
                return GlobalPos.of(ResourceKey.create(Registries.DIMENSION, id), BLOCK_POS.decode(buf));
            });

    /**
     * A text style, standing in for 1.21's {@code Style.Serializer.TRUSTED_STREAM_CODEC}. As in 1.21, it travels as the
     * NBT that {@link #STYLE_CODEC} writes for the style, a compound tag sent as {@link ByteBufCodecs#COMPOUND_TAG}
     * sends one, so every part of the style arrives: colour, formatting, insertion, font, and click and hover events,
     * translation arguments keeping their NBT types. Encoding throws {@link EncoderException}, before anything is
     * written, wherever {@link #STYLE_CODEC} refuses the style, for a string or key in the NBT longer than 65535 UTF-8
     * bytes, which NBT cannot hold, and for NBT that this codec's own reader would refuse: the encoder reads the
     * written bytes back with that reader's quota and depth limit, so the measure is exactly what it charges on this
     * loader (a byte of the wire may cost the reader far more, about 160 bytes for a short sibling). Decoding reads the
     * compound with vanilla's 2 MiB NBT quota and its depth limit of 512, where 1.21's trusted form reads without a
     * quota: here the bytes may come from a client. It then reads the style as {@link #STYLE_CODEC} does from NBT,
     * ignoring keys that are not style keys as 1.21 does, and throws {@link DecoderException} wherever that codec fails
     * or the bytes are not a compound tag. It reads exactly the bytes of one compound tag and leaves any that follow.
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, Style> STYLE = StreamCodec.of(
            (buf, style) -> {
                DataResult<Tag> written = SeamCodecs.STYLE_CODEC.encodeStart(NbtOps.INSTANCE, style);
                Tag tag = written.result().orElseThrow(() -> new EncoderException(
                        written.error().map(DataResult.PartialResult::message).orElse("Cannot write style")));
                // Written to a buffer of its own first, then read back exactly as the decoder reads it, so a style
                // the reader would refuse (its NBT quota or depth) fails here, before anything reaches buf.
                ByteBuf bytes = Unpooled.buffer();
                try {
                    ByteBufCodecs.COMPOUND_TAG.encode(bytes, (CompoundTag) tag);
                    String unreadable = unreadableNbt(bytes.duplicate());
                    if (unreadable != null) {
                        throw new EncoderException(unreadable);
                    }
                    buf.writeBytes(bytes);
                } finally {
                    bytes.release();
                }
            },
            buf -> {
                CompoundTag tag = ByteBufCodecs.COMPOUND_TAG.decode(buf);
                DataResult<Style> style = SeamCodecs.STYLE_CODEC.parse(NbtOps.INSTANCE, tag);
                return style.result().orElseThrow(() -> new DecoderException(
                        style.error().map(DataResult.PartialResult::message).orElse("Invalid style")));
            });

    /**
     * Why {@link #STYLE}'s reader would refuse these bytes, or null when it reads them: it reads them as it reads a
     * style's compound tag, with vanilla's 2 MiB NBT quota and depth limit of 512, so the measure is exactly what that
     * reader charges on this loader.
     */
    @Nullable
    private static String unreadableNbt(ByteBuf bytes) {
        try {
            ByteBufCodecs.COMPOUND_TAG.decode(bytes);
            return null;
        } catch (DecoderException e) {
            return "Style NBT that the reader would refuse (vanilla's 2 MiB NBT quota or depth limit of 512): "
                    + abbreviate(String.valueOf(e.getMessage()));
        }
    }

    /** The keys of a stored style, in 1.21's names; any other key is ignored when reading, as 1.21's codec does. */
    private static final List<String> STYLE_KEYS = List.of("color", "bold", "italic", "underlined", "strikethrough",
            "obfuscated", "clickEvent", "hoverEvent", "insertion", "font");

    /**
     * Component JSON keys whose value is a boolean, at any depth (a hover text's own formatting included): the style
     * keys of {@link #FORMATTING_KEYS} and an nbt component's {@code interpret}. {@link #withBooleans} turns NBT
     * numbers under any of them into booleans.
     */
    private static final Set<String> BOOLEAN_KEYS = Set.of("bold", "italic", "underlined", "strikethrough",
            "obfuscated", "interpret");

    /** The formatting style keys, which vanilla reads on every component and every style. */
    private static final Set<String> FORMATTING_KEYS = Set.of("bold", "italic", "underlined", "strikethrough",
            "obfuscated");

    /**
     * A text style as a persistent codec, standing in for 1.21's {@code Style.Serializer.CODEC}. Unlike
     * {@code Style.FORMATTING_CODEC}, 1.20.1's own style codec, it keeps every part of the style: colour,
     * formatting, insertion, font, and click and hover events. The shape is 1.21's: an object with the keys
     * {@code color}, {@code bold}, {@code italic}, {@code underlined}, {@code strikethrough}, {@code obfuscated},
     * {@code clickEvent} ({@code action}, {@code value}), {@code hoverEvent} ({@code action}, {@code contents}),
     * {@code insertion} and {@code font}, each written only when set; the empty style is the empty object. It is
     * built on vanilla 1.20.1's JSON style serializer and works with any {@code DynamicOps}, NBT included: a
     * boolean that NBT stored as a byte reads back as a boolean. As DFU's {@code JsonOps} reads one, a number under a
     * formatting key or under an NBT component's {@code interpret} key, at any depth, is read as {@code true} when its
     * low byte is not 0.
     *
     * <p>Translation arguments keep 1.21's types on every path. A {@code Byte}, {@code Short}, {@code Integer},
     * {@code Long}, {@code Float} or {@code Double} argument is written with its own type and a {@code Boolean} as a
     * boolean; any other {@code Number} is written as DFU's {@code createNumeric} writes it (a JSON number, or an NBT
     * double). Reading from JSON (any ops whose empty value is a {@code JsonElement}) turns a number into the
     * narrowest of {@code Byte}, {@code Short}, {@code Integer} and {@code Long} when it is whole, else a
     * {@code Float} when that holds it exactly, else a {@code Double}, and a boolean into a {@code Boolean}, as DFU
     * reads JSON. Reading from other ops keeps a {@code Byte}, {@code Short}, {@code Integer}, {@code Long},
     * {@code Float} or {@code Double} as it is, so a boolean stored in NBT, a byte tag, reads back as the {@code Byte}
     * 1 or 0, and narrows any other {@code Number} type as from JSON. A number in a legacy {@code show_entity} name,
     * which is JSON text inside SNBT, is narrowed as from JSON whatever ops carry the style. A string argument stays a
     * string. Vanilla 1.20.1's own reader turns every number and boolean argument into a string; the codec puts the
     * type back after that read. JSON cannot hold a NaN or infinite number: writing one to JSON-backed ops fails, and
     * so does reading a JSON number that reads as one (such as {@code 1e400}); NBT carries them as they are.
     *
     * <p>Reading ignores keys that are not style keys, at the top level of the style. It fails, with a message naming
     * the problem, where vanilla 1.20.1 would drop part of the style silently: a value that is not an object, a colour,
     * click event, hover event or font that does not parse, a formatting value that is neither a boolean nor a number,
     * and a click or hover action a server may not send (on 1.20.1, the click action {@code open_file}) or that 1.20.1
     * does not know, anywhere in the style (in a hover text and every component nested in it, selector and NBT
     * separators included); 1.21's codec refuses those too. The check also looks under keys that vanilla's reader
     * ignores inside a hover text, and refuses such an action there too, where 1.21 would ignore it.
     *
     * <p>The formatting and colour rules hold at every depth, in hover texts, entity names and every component nested
     * in them: every value under {@code bold}, {@code italic}, {@code underlined}, {@code strikethrough},
     * {@code obfuscated} (style keys, read on every component) or {@code interpret} (read only on a component of the
     * {@code nbt} kind, see below, so ignored on any other) must be a boolean once numbers are read as above (vanilla
     * 1.20.1 would read {@code "true"} as true and {@code "yes"} as false), and every value under {@code color} must be
     * a string that 1.20.1's {@code TextColor.parseColor} reads (vanilla would drop any other) to a colour from 0 to
     * {@code #FFFFFF}. A colour outside that range, such as {@code "#-1"} or {@code "#1000000"}, which 1.20.1 reads,
     * fails with a message naming it as sent, as 1.21 refuses it. Writing a colour outside that range, which a 1.20.1
     * {@code TextColor} can hold, writes its low 24 bits, as 1.21's {@code TextColor} keeps them, so it reads back as
     * that masked colour. In the legacy {@code show_entity} name, which is JSON text inside SNBT and never stored as
     * NBT, a number under a formatting key fails as well (vanilla would read it as false). Inside the value of any
     * style key, at any depth, a JSON null fails, and so does an empty array, except as the value of a {@code with}
     * key, where it is a translation with no arguments: vanilla reads either as no component, dropping the hover event
     * or name that holds it, or keeping a null translation argument that it writes back as the text {@code null}. A
     * top-level style key whose value is null is read as absent. These checks look under keys vanilla's reader ignores
     * too.
     *
     * <p>Every string position vanilla reads, at any depth, must hold a string, as 1.21 reads it through DFU's
     * {@code getStringValue}. As 1.20.1's component reader does, the check reads one kind of component, the first
     * present of: {@code text}; {@code translate}, with {@code fallback} and the component arguments in {@code with};
     * {@code score}, with its {@code name} and {@code objective}; {@code selector}, with its {@code separator};
     * {@code keybind}; {@code nbt}, with its {@code separator}, its {@code interpret} (which must be a boolean) and the
     * first present of {@code block}, {@code entity} and {@code storage}. The other kinds' keys are ignored, as 1.20.1
     * ignores them. 1.21.1 picks the kind differently: it tries text, translatable, keybind, score, selector and nbt in
     * that order and takes the first that decodes, and a {@code type} key picks the kind strictly; the kit follows
     * 1.20.1's reader, so an object holding the keys of two kinds may be read as another kind than 1.21.1 would read.
     * Only objects vanilla reads as components are checked this way: not show_item contents, click or hover events, or
     * show_entity contents. Every component's {@code insertion}, {@code font} and click event {@code value} are string
     * positions too, and so is a component read from a primitive (a hover text's {@code contents}, a legacy hover
     * {@code value}, an element of {@code extra} or of a component list). A boolean there fails on every path (vanilla
     * 1.20.1 would read it as its text), and so does a number when the style comes from other ops than JSON, as 1.21's
     * {@code NbtOps} takes only a string tag; from JSON a number reads as its text, as 1.21's {@code JsonOps} reads it.
     * A legacy {@code show_entity} name is JSON text inside SNBT, so a number in it reads as its text even when the
     * style comes from NBT. A primitive translation argument is not a string position (see above), and keys vanilla
     * ignores are not checked for this.
     *
     * <p>Both directions also fail, at any depth, for a click event without a value or a hover event without
     * contents (vanilla's writer would leave the null out, and its reader drops the event), for an event without an
     * action, and for a hover event that 1.20.1's reader would drop or change: one it cannot read, a {@code show_item}
     * whose item is empty or unknown (1.21 refuses an empty item too), whose count it would read as another number
     * (a legacy {@code Count} that is not a whole byte, a {@code count} that is not a whole int) or whose {@code tag}
     * does not parse, a {@code show_item} in the legacy form (a {@code value} holding SNBT) that carries an item
     * {@code tag} or names a damageable item, which 1.20.1 would build the item to read (the contents form carries any
     * tag), and a {@code show_entity} whose entity type is unknown (on reading, a key that is not registered, which
     * vanilla reads as the pig; on writing, a type that is not registered, which vanilla writes as the pig), or, in
     * the contents form, whose contents are not an object or whose {@code id} is not a UUID. An {@code id} may be in
     * any form Java's {@code UUID.fromString} reads, as vanilla 1.20.1 reads it, including short forms such as
     * {@code 1-1-1-1-1}; it is written back in the canonical form ({@code 00000001-0001-0001-0001-000000000001}), the
     * same UUID. 1.21 also reads an {@code id} written as an int array, and writes one that way; 1.20.1's reader takes
     * only a string, so the kit refuses an int array and writes a string.
     *
     * <p>In the legacy {@code show_entity} form, whose {@code name} is JSON text inside the SNBT, the name must be a
     * string; one that is empty or only JSON whitespace (space, tab, CR, LF) is read as no name, and any other must
     * hold one strict JSON value (a name of another blank character, such as a vertical tab, fails, as vanilla fails
     * to parse it and drops the event). It is checked as a hover text is: for depth, for every event in it, and for
     * the rules above (so a name of {@code []} or {@code null} fails).
     *
     * <p>Writing also refuses a {@code show_item} whose item tag would not read back as written (a NaN or infinite
     * number is written as SNBT that reads as a string) and, at any depth, a translation argument that is null or an
     * object other than a component, string, number or boolean, as 1.21 does: vanilla 1.20.1 would write it as its
     * text, so the receiver would read the text {@code null} or the object's {@code toString}. Style keys whose JSON
     * nests more than 256 levels deep fail both ways too, leaving room below NBT's own limit of 512 for the tags
     * around the style, and so does a style nested too deeply for vanilla's writer or an SNBT item tag nested too
     * deeply to parse. Reading accepts only a style that can be written back, so a style read by this codec always
     * encodes.
     *
     * <p>No item stack is ever built from the input or from a style being written, so no item's own code runs on it.
     * Vanilla's legacy reader would build one, which runs the item's {@code verifyTagAfterLoad} (a player head's
     * profile lookup) and, on Forge, its {@code isDamageable(ItemStack)}; Forge 47.1.3 gathers item capabilities
     * lazily, so building a stack runs no capability code. A legacy {@code show_item} or {@code show_entity} is read
     * in the contents form instead, which gives the item and count vanilla's legacy reader reads (a legacy item with
     * a tag, or a damageable one, is refused above).
     */
    public static final Codec<Style> STYLE_CODEC = new Codec<>() {
        @Override
        public <T> DataResult<Pair<Style, T>> decode(DynamicOps<T> ops, T input) {
            // JSON-backed ops (RegistryOps over JsonOps included) read numbers as DFU reads JSON: narrowed.
            boolean fromJson = ops.empty() instanceof JsonElement;
            JsonElement json;
            try {
                // JSON is read as it is, as DFU's Dynamic.convert keeps a value already in the target ops.
                json = input instanceof JsonElement element ? element : ops.convertTo(JsonOps.INSTANCE, input);
            } catch (RuntimeException e) {
                return DataResult.error(() -> "Cannot read style: " + abbreviate(String.valueOf(e.getMessage())));
            } catch (StackOverflowError e) {
                return DataResult.error(() -> "Style nests too deeply to read");
            }
            return readStyle(json, fromJson).map(style -> Pair.of(style, ops.empty()));
        }

        @Override
        public <T> DataResult<T> encode(Style style, DynamicOps<T> ops, T prefix) {
            return writeStyle(style).flatMap(json -> {
                String notFinite = ops.empty() instanceof JsonElement ? notFiniteArgument(json) : null;
                if (notFinite != null) {
                    return DataResult.error(() -> "Translation argument " + notFinite
                            + " in a style is not a finite number, which JSON cannot hold");
                }
                T value = exactly(ops, json);
                if (prefix == ops.empty()) {
                    return DataResult.success(value);
                }
                return ops.getMap(value).flatMap(map -> ops.mergeToMap(prefix, map));
            });
        }

        @Override
        public String toString() {
            return "SeamCodecs.STYLE_CODEC";
        }
    };

    private SeamCodecs() {}

    /**
     * Reads a style from its JSON, as {@link #STYLE_CODEC} describes.
     *
     * @param fromJson whether the JSON came from JSON-backed ops, so that number translation arguments are narrowed
     *     as DFU reads JSON; otherwise each keeps its own type
     */
    private static DataResult<Style> readStyle(JsonElement json, boolean fromJson) {
        if (!json.isJsonObject()) {
            // Name only the kind of an array: printing a deeply nested one would recurse through all of it.
            String got = json.isJsonArray() ? "an array" : abbreviate(json.toString());
            return DataResult.error(() -> "Expected a style object, got: " + got);
        }
        // Only the style keys are read, so only they count towards the depth limit; other keys are ignored.
        JsonObject in = json.getAsJsonObject();
        JsonObject picked = new JsonObject();
        picked.addProperty("text", "");
        for (String key : STYLE_KEYS) {
            JsonElement value = in.get(key);
            if (value != null && !value.isJsonNull()) {
                picked.add(key, value);
            }
        }
        if (deeperThan(picked, MAX_STYLE_DEPTH)) {
            return DataResult.error(() -> "Style JSON nests deeper than " + MAX_STYLE_DEPTH + " levels");
        }
        JsonObject text = withBooleans(picked.deepCopy(), null).getAsJsonObject();
        for (String key : STYLE_KEYS) {
            JsonElement value = text.get(key);
            if (value != null && BOOLEAN_KEYS.contains(key)
                    && !(value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean())) {
                return DataResult.error(() -> "Style " + key + " must be a boolean, got: " + abbreviate(value));
            }
        }
        // The top-level formatting is checked above and the top-level colour below, each with its own message.
        String refused = refusedInJson(text, false, false, !fromJson);
        if (refused != null) {
            String message = refused;
            return DataResult.error(() -> message);
        }
        Style style;
        // Number and boolean translation arguments, which vanilla's reader turns into strings, by their stand-ins.
        StandIns arguments = new StandIns();
        try {
            // Vanilla reads a legacy show_item by building the item; it reads the contents form without doing so.
            style = Component.Serializer.fromJson(markedArguments(contentsForm(text), arguments, fromJson)).getStyle();
        } catch (RuntimeException e) {
            // Vanilla's message may quote the JSON it read, stand-ins included: show the arguments as sent instead.
            return DataResult.error(() -> "Invalid style " + abbreviate(text) + ": "
                    + abbreviate(arguments.unmarked(String.valueOf(e.getMessage()))));
        } catch (StackOverflowError e) {
            // An SNBT item tag has no depth limit of its own; deep input must never crash the reading thread.
            return DataResult.error(() -> "Style nests too deeply to read: " + abbreviate(text));
        }
        // R291: JSON cannot hold a NaN or infinite number, so one read from JSON (1e400) could not be written back.
        String notFinite = fromJson ? arguments.notFinite() : null;
        if (notFinite != null) {
            return DataResult.error(() -> "Translation argument " + abbreviate(notFinite)
                    + " in a style is not a finite number, which JSON cannot hold");
        }
        // Vanilla 1.20.1 drops a part it cannot read instead of failing; fail instead, so nothing is lost unnoticed.
        if (text.has("color") && style.getColor() == null) {
            return DataResult.error(() -> "Invalid style color: " + abbreviate(text.get("color")));
        }
        // 1.20.1 reads a colour outside 0..#FFFFFF, which 1.21 refuses; the message names the colour as sent.
        if (style.getColor() != null && !inColourRange(style.getColor())) {
            return DataResult.error(() -> "Color value out of range in a style: "
                    + abbreviate(text.get("color").getAsString()));
        }
        // Safety nets only, which no known input reaches. The walks above refuse every click and hover event vanilla
        // would drop: one without an action or its value, with an action it does not know or a server may not send,
        // a hover it cannot read, and contents or a legacy value that hold a null or an empty array (the only way a
        // hover text reads as nothing). Vanilla's reader reads any other JSON primitive as an insertion and throws
        // for anything else, and a null top-level insertion is left out above as absent.
        if (text.has("clickEvent") && style.getClickEvent() == null) {
            return DataResult.error(() -> "Invalid style click event: " + abbreviate(text.get("clickEvent")));
        }
        if (text.has("hoverEvent") && style.getHoverEvent() == null) {
            return DataResult.error(() -> "Invalid style hover event: " + abbreviate(text.get("hoverEvent")));
        }
        if (text.has("insertion") && style.getInsertion() == null) {
            return DataResult.error(() -> "Invalid style insertion: " + abbreviate(text.get("insertion")));
        }
        if (!arguments.isEmpty()) {
            style = rewritten(style, argument -> argument instanceof String marker && arguments.holds(marker)
                    ? arguments.value(marker) : argument);
        }
        // Reading accepts only what writing accepts. A legacy entity name, for one, is a string here but nests as
        // JSON once written, and an item tag may hold a number that does not survive being written as SNBT.
        String unwritable = writtenStyleJson(style).error().map(DataResult.PartialResult::message).orElse(null);
        if (unwritable != null) {
            return DataResult.error(() -> unwritable);
        }
        return DataResult.success(style);
    }

    private static DataResult<JsonElement> writeStyle(Style style) {
        return writtenStyleJson(style).map(json -> {
            json.remove("text");
            return json;
        });
    }

    /**
     * The JSON vanilla 1.20.1 writes for the style (an empty text component carrying it), with two changes vanilla
     * does not make: a colour outside 0..{@code #FFFFFF}, at any depth, is written as its low 24 bits, as 1.21's
     * {@code TextColor} keeps it, and a number or boolean translation argument, which vanilla writes as its text, is
     * written as a JSON number or boolean holding the argument itself, its Java type included. Or the reason the
     * style cannot be written: a part vanilla cannot write, JSON nested deeper than {@link #MAX_STYLE_DEPTH}
     * (vanilla's reader has no limit of its own), anything {@link #refusedInJson} refuses when writing, such as a
     * click event whose null value vanilla's writer left out, so the receiver would lose the event, or anything
     * {@link #refusedInStyle} refuses.
     */
    private static DataResult<JsonObject> writtenStyleJson(Style style) {
        // Number and boolean translation arguments, which vanilla writes as text, by their stand-ins.
        StandIns arguments = new StandIns();
        JsonObject written;
        try {
            Style prepared = rewritten(style, argument -> argument instanceof Number || argument instanceof Boolean
                    ? arguments.standIn(argument, String.valueOf(argument)) : argument);
            written = Component.Serializer.toJsonTree(Component.empty().setStyle(prepared)).getAsJsonObject();
        } catch (RuntimeException e) {
            return DataResult.error(() -> "Cannot write style: "
                    + abbreviate(arguments.unmarked(String.valueOf(e.getMessage()))));
        } catch (StackOverflowError e) {
            // Vanilla's writer recurses once per nested hover text; printing the style here would recurse again.
            return DataResult.error(() -> "Style nests too deeply to write");
        }
        // Checked first, so that no message below prints deeply nested JSON.
        if (deeperThan(written, MAX_STYLE_DEPTH)) {
            return DataResult.error(() -> "Style JSON nests deeper than " + MAX_STYLE_DEPTH + " levels");
        }
        if (!arguments.isEmpty()) {
            typedArguments(written, arguments);
        }
        String refused = refusedInJson(written, true, true, false);
        if (refused != null) {
            return DataResult.error(() -> refused);
        }
        String unwritable = refusedInStyle(style, "");
        if (unwritable != null) {
            return DataResult.error(() -> unwritable);
        }
        return DataResult.success(written);
    }

    /** Whether the colour is one 1.21 can hold: from 0 to {@code #FFFFFF}. */
    private static boolean inColourRange(TextColor colour) {
        return (colour.getValue() & ~0xFFFFFF) == 0;
    }

    /**
     * Stand-ins for number and boolean translation arguments, which vanilla 1.20.1 reads and writes only as text. A
     * stand-in is a string whose random part no input can predict; the random prefix is made only when the first
     * argument needs one. Each keeps the argument's value and its text as sent, so a message can show the argument
     * instead of the stand-in.
     */
    private static final class StandIns {
        private final Map<String, Object> values = new HashMap<>();
        private final Map<String, String> sent = new HashMap<>();
        @Nullable
        private String prefix;

        /** A new stand-in for the value, which was sent as the given text. */
        String standIn(Object value, String asSent) {
            if (prefix == null) {
                prefix = "\u0000seamkit:argument:" + UUID.randomUUID() + ":";
            }
            String standIn = prefix + values.size();
            values.put(standIn, value);
            sent.put(standIn, asSent);
            return standIn;
        }

        boolean isEmpty() {
            return values.isEmpty();
        }

        boolean holds(String text) {
            return values.containsKey(text);
        }

        @Nullable
        Object value(String standIn) {
            return values.get(standIn);
        }

        /**
         * The text with each stand-in replaced by its argument as sent: written as a JSON string (escaped, as Gson
         * writes one in a message), quoted as it is, or bare.
         */
        String unmarked(String text) {
            String out = text;
            // Longest first, so a stand-in is never replaced inside a longer one that starts with it (...:1, ...:10).
            List<String> standIns = new ArrayList<>(sent.keySet());
            standIns.sort(Comparator.comparingInt(String::length).reversed());
            for (String standIn : standIns) {
                String asSent = sent.get(standIn);
                out = out.replace(new JsonPrimitive(standIn).toString(), asSent).replace("\"" + standIn + "\"", asSent)
                        .replace(standIn, asSent);
            }
            return out;
        }

        /** The text as sent of the first argument that is a NaN or infinite float or double, or null. */
        @Nullable
        String notFinite() {
            for (Map.Entry<String, Object> entry : values.entrySet()) {
                if ((entry.getValue() instanceof Float || entry.getValue() instanceof Double)
                        && !Double.isFinite(((Number) entry.getValue()).doubleValue())) {
                    return sent.get(entry.getKey());
                }
            }
            return null;
        }
    }

    /**
     * The JSON, changed in place, with each number or boolean translation argument (an element of a {@code with}
     * array, at any depth) replaced by a stand-in ({@link StandIns}), and returned. Each stand-in keeps its value:
     * from JSON, narrowed as DFU reads JSON ({@link #narrowed}); from other ops, the number's own type when it is one
     * of the six NBT number types, and narrowed as from JSON when it is not (a number Gson parsed from JSON text, such
     * as one in a legacy entity name, whatever ops carry the style). Vanilla's reader turns the stand-in into a string
     * argument, which {@link #readStyle} then swaps back. The JSON must already be known to nest no deeper than
     * {@link #MAX_STYLE_DEPTH}.
     */
    private static JsonElement markedArguments(JsonElement json, StandIns arguments, boolean fromJson) {
        markArguments(json, null, arguments, fromJson);
        return json;
    }

    private static void markArguments(JsonElement json, @Nullable String key, StandIns arguments, boolean fromJson) {
        if (json.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject().entrySet()) {
                markArguments(entry.getValue(), entry.getKey(), arguments, fromJson);
            }
        } else if (json.isJsonArray()) {
            JsonArray array = json.getAsJsonArray();
            for (int i = 0; i < array.size(); i++) {
                JsonElement element = array.get(i);
                if ("with".equals(key) && element.isJsonPrimitive() && !element.getAsJsonPrimitive().isString()) {
                    JsonPrimitive primitive = element.getAsJsonPrimitive();
                    String standIn = arguments.standIn(argumentValue(primitive, fromJson), primitive.toString());
                    array.set(i, new JsonPrimitive(standIn));
                } else {
                    markArguments(element, null, arguments, fromJson);
                }
            }
        }
    }

    /** The Java value 1.21 reads for a number or boolean translation argument; see {@link #markedArguments}. */
    private static Object argumentValue(JsonPrimitive primitive, boolean fromJson) {
        if (primitive.isBoolean()) {
            return primitive.getAsBoolean();
        }
        Number number = primitive.getAsNumber();
        boolean nbtType = number instanceof Byte || number instanceof Short || number instanceof Integer
                || number instanceof Long || number instanceof Float || number instanceof Double;
        if (!fromJson && nbtType) {
            return number;
        }
        if ((number instanceof Float || number instanceof Double) && !Double.isFinite(number.doubleValue())) {
            // No BigDecimal holds it; it is refused from JSON (R291).
            return number;
        }
        try {
            return narrowed(primitive.getAsBigDecimal());
        } catch (NumberFormatException e) {
            // A NaN or infinity Gson read leniently, which no BigDecimal holds either.
            return number.doubleValue();
        }
    }

    /**
     * The number as DFU reads a JSON number: the narrowest of {@code Byte}, {@code Short}, {@code Integer} and
     * {@code Long} when it is whole and fits a long, else a {@code Float} when that equals its double value, else a
     * {@code Double}.
     */
    private static Number narrowed(BigDecimal value) {
        try {
            long whole = value.longValueExact();
            if ((byte) whole == whole) {
                return (byte) whole;
            }
            if ((short) whole == whole) {
                return (short) whole;
            }
            if ((int) whole == whole) {
                return (int) whole;
            }
            return whole;
        } catch (ArithmeticException e) {
            double real = value.doubleValue();
            if ((float) real == real) {
                return (float) real;
            }
            return real;
        }
    }

    /**
     * Puts each stand-in a {@code with} array of the written JSON holds, at any depth, back as the argument it stands
     * for: a JSON number holding the {@code Number} itself, or a JSON boolean. The JSON must already be known to nest
     * no deeper than {@link #MAX_STYLE_DEPTH}.
     */
    private static void typedArguments(JsonElement json, StandIns arguments) {
        if (json.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject().entrySet()) {
                JsonElement value = entry.getValue();
                if (entry.getKey().equals("with") && value.isJsonArray()) {
                    JsonArray array = value.getAsJsonArray();
                    for (int i = 0; i < array.size(); i++) {
                        JsonElement element = array.get(i);
                        Object argument = element.isJsonPrimitive() ? arguments.value(element.getAsString()) : null;
                        if (argument instanceof Boolean bool) {
                            array.set(i, new JsonPrimitive(bool));
                        } else if (argument instanceof Number number) {
                            array.set(i, new JsonPrimitive(number));
                        }
                    }
                }
                typedArguments(value, arguments);
            }
        } else if (json.isJsonArray()) {
            for (JsonElement element : json.getAsJsonArray()) {
                typedArguments(element, arguments);
            }
        }
    }

    /**
     * The first translation argument (an element of a {@code with} array, at any depth) that is a NaN or infinite
     * float or double, as text, or null. JSON cannot hold one (R291). The JSON is what {@link #writtenStyleJson}
     * wrote, so it nests no deeper than {@link #MAX_STYLE_DEPTH}.
     */
    @Nullable
    private static String notFiniteArgument(JsonElement json) {
        if (json.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject().entrySet()) {
                JsonElement value = entry.getValue();
                if (entry.getKey().equals("with") && value.isJsonArray()) {
                    for (JsonElement element : value.getAsJsonArray()) {
                        Number number = element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()
                                ? element.getAsNumber() : null;
                        if ((number instanceof Float || number instanceof Double)
                                && !Double.isFinite(number.doubleValue())) {
                            return String.valueOf(number);
                        }
                    }
                }
                String found = notFiniteArgument(value);
                if (found != null) {
                    return found;
                }
            }
        } else if (json.isJsonArray()) {
            for (JsonElement element : json.getAsJsonArray()) {
                String found = notFiniteArgument(element);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /**
     * The JSON as a value of the ops, keeping each number's own Java type, as 1.21 writes a translation argument
     * through DFU's {@code JavaOps}: a {@code Byte} through {@code createByte} and so on for {@code Short},
     * {@code Integer}, {@code Long}, {@code Float} and {@code Double}, a boolean through {@code createBoolean}, and any
     * other number through {@code createNumeric}. DFU's own {@code JsonOps.convertTo} would narrow every number. The
     * JSON is what {@link #writtenStyleJson} wrote, so it nests no deeper than {@link #MAX_STYLE_DEPTH}.
     */
    private static <T> T exactly(DynamicOps<T> ops, JsonElement json) {
        if (json.isJsonObject()) {
            Map<T, T> map = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject().entrySet()) {
                map.put(ops.createString(entry.getKey()), exactly(ops, entry.getValue()));
            }
            return ops.createMap(map);
        }
        if (json.isJsonArray()) {
            List<T> list = new ArrayList<>();
            for (JsonElement element : json.getAsJsonArray()) {
                list.add(exactly(ops, element));
            }
            return ops.createList(list.stream());
        }
        if (!json.isJsonPrimitive()) {
            return ops.empty();
        }
        JsonPrimitive primitive = json.getAsJsonPrimitive();
        if (primitive.isBoolean()) {
            return ops.createBoolean(primitive.getAsBoolean());
        }
        if (primitive.isString()) {
            return ops.createString(primitive.getAsString());
        }
        Number number = primitive.getAsNumber();
        if (number instanceof Byte value) {
            return ops.createByte(value);
        } else if (number instanceof Short value) {
            return ops.createShort(value);
        } else if (number instanceof Integer value) {
            return ops.createInt(value);
        } else if (number instanceof Long value) {
            return ops.createLong(value);
        } else if (number instanceof Float value) {
            return ops.createFloat(value);
        } else if (number instanceof Double value) {
            return ops.createDouble(value);
        }
        return ops.createNumeric(number);
    }

    /**
     * The style with every translation argument, at any depth, replaced by what {@code argument} gives for it (a
     * component argument is walked into instead), and every colour outside 0..{@code #FFFFFF} replaced by its low 24
     * bits, as 1.21's {@code TextColor} keeps it. It visits the places {@link #refusedInStyle} visits; a part nothing
     * changes is kept as it is. A style nested too deeply throws {@link StackOverflowError}, as vanilla's writer
     * would; the callers catch it.
     */
    private static Style rewritten(Style style, UnaryOperator<Object> argument) {
        Style out = style;
        TextColor colour = style.getColor();
        if (colour != null && !inColourRange(colour)) {
            out = out.withColor(TextColor.fromRgb(colour.getValue() & 0xFFFFFF));
        }
        HoverEvent hover = style.getHoverEvent();
        if (hover == null) {
            return out;
        }
        Component text = hover.getValue(HoverEvent.Action.SHOW_TEXT);
        HoverEvent.EntityTooltipInfo entity = hover.getValue(HoverEvent.Action.SHOW_ENTITY);
        if (text != null) {
            Component changed = rewritten(text, argument);
            if (changed != text) {
                out = out.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, changed));
            }
        } else if (entity != null && entity.name != null) {
            Component changed = rewritten(entity.name, argument);
            if (changed != entity.name) {
                out = out.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ENTITY,
                        new HoverEvent.EntityTooltipInfo(entity.type, entity.id, changed)));
            }
        }
        return out;
    }

    /** {@link #rewritten(Style, UnaryOperator)} for a component, its siblings and every component it holds. */
    private static Component rewritten(Component component, UnaryOperator<Object> argument) {
        boolean changed = false;
        Style style = rewritten(component.getStyle(), argument);
        changed |= style != component.getStyle();
        ComponentContents contents = component.getContents();
        if (contents instanceof TranslatableContents translatable) {
            Object[] arguments = translatable.getArgs().clone();
            boolean argumentsChanged = false;
            for (int i = 0; i < arguments.length; i++) {
                Object before = arguments[i];
                arguments[i] = before instanceof Component nested ? rewritten(nested, argument)
                        : argument.apply(before);
                argumentsChanged |= arguments[i] != before;
            }
            if (argumentsChanged) {
                contents = new TranslatableContents(translatable.getKey(), translatable.getFallback(), arguments);
                changed = true;
            }
        } else if (contents instanceof SelectorContents selector && selector.getSeparator().isPresent()) {
            Component separator = selector.getSeparator().get();
            Component rewrittenSeparator = rewritten(separator, argument);
            if (rewrittenSeparator != separator) {
                contents = new SelectorContents(selector.getPattern(), Optional.of(rewrittenSeparator));
                changed = true;
            }
        } else if (contents instanceof NbtContents nbt && nbt.getSeparator().isPresent()) {
            Component separator = nbt.getSeparator().get();
            Component rewrittenSeparator = rewritten(separator, argument);
            if (rewrittenSeparator != separator) {
                contents = new NbtContents(nbt.getNbtPath(), nbt.isInterpreting(), Optional.of(rewrittenSeparator),
                        nbt.getDataSource());
                changed = true;
            }
        }
        List<Component> siblings = new ArrayList<>();
        for (Component sibling : component.getSiblings()) {
            Component rewrittenSibling = rewritten(sibling, argument);
            changed |= rewrittenSibling != sibling;
            siblings.add(rewrittenSibling);
        }
        if (!changed) {
            return component;
        }
        MutableComponent out = MutableComponent.create(contents).setStyle(style);
        siblings.forEach(out::append);
        return out;
    }

    /**
     * The refusal message for the first part of the style, anywhere in it, that vanilla 1.20.1 writes as something
     * else, so the receiver would read another value, or null when there is none. The written JSON cannot show these,
     * so the style itself is walked:
     * <ul>
     *     <li>a {@code show_entity} hover whose entity type is not in the entity type registry. That registry is
     *     defaulted, so vanilla writes such a type as the default, the pig. The message names the place, never the
     *     type's own text, which for an unregistered type is built from that default key;</li>
     *     <li>a translation argument that is null or another object than a component, string, number or boolean
     *     ({@link #refusedArgument}).</li>
     * </ul>
     * It visits every place a component nests in a style, as {@link #refusedActionInJson} does in JSON: hover texts,
     * entity names, siblings, translation arguments, and selector and NBT separators. The style must already be known
     * to write as JSON nesting no deeper than {@link #MAX_STYLE_DEPTH}.
     *
     * @param where the place of this style, outermost last, such as {@code " in a sibling in a hover text"}; empty
     *     for the style itself
     */
    // Forge deprecates the vanilla registries in favour of ForgeRegistries, which loader-neutral common code
    // cannot use.
    @SuppressWarnings("deprecation")
    @Nullable
    private static String refusedInStyle(Style style, String where) {
        HoverEvent hover = style.getHoverEvent();
        if (hover == null) {
            return null;
        }
        HoverEvent.EntityTooltipInfo entity = hover.getValue(HoverEvent.Action.SHOW_ENTITY);
        if (entity != null) {
            // As writeStack checks an item: the key the registry gives must map back to the same type.
            if (BuiltInRegistries.ENTITY_TYPE.get(BuiltInRegistries.ENTITY_TYPE.getKey(entity.type)) != entity.type) {
                return "Hover event show_entity with an unregistered entity type" + where
                        + " in a style (1.20.1 would write the entity type registry's default instead)";
            }
            return entity.name == null ? null : refusedInStyle(entity.name, " in an entity name" + where);
        }
        Component text = hover.getValue(HoverEvent.Action.SHOW_TEXT);
        return text == null ? null : refusedInStyle(text, " in a hover text" + where);
    }

    /** {@link #refusedInStyle(Style, String)} for a component, its siblings and every component its contents hold. */
    @Nullable
    private static String refusedInStyle(Component component, String where) {
        String refused = refusedInStyle(component.getStyle(), where);
        for (Iterator<Component> it = component.getSiblings().iterator(); refused == null && it.hasNext(); ) {
            refused = refusedInStyle(it.next(), " in a sibling" + where);
        }
        ComponentContents contents = component.getContents();
        if (contents instanceof TranslatableContents translatable) {
            for (Object argument : translatable.getArgs()) {
                if (refused == null) {
                    refused = refusedArgument(argument, where);
                }
            }
        }
        Optional<Component> separator = contents instanceof SelectorContents selector ? selector.getSeparator()
                : contents instanceof NbtContents nbt ? nbt.getSeparator() : Optional.empty();
        if (refused == null && separator.isPresent()) {
            String place = contents instanceof SelectorContents ? " in a selector separator" : " in an NBT separator";
            refused = refusedInStyle(separator.get(), place + where);
        }
        return refused;
    }

    /**
     * The refusal message for a translation argument the kit cannot write as 1.21 does, or null. Vanilla 1.20.1 writes
     * a component as JSON text and any other argument as the string {@code String.valueOf} gives. A string is written
     * as itself, and a number or boolean is written with its own type ({@link #writtenStyleJson}, R288). A null would
     * come back as the text {@code null} and any other object as its {@code toString}, so both are refused, as 1.21
     * refuses them.
     *
     * @param where the place of the translation holding the argument
     */
    @Nullable
    private static String refusedArgument(@Nullable Object argument, String where) {
        if (argument instanceof Component nested) {
            return refusedInStyle(nested, " in a translation argument" + where);
        }
        if (argument instanceof String || argument instanceof Number || argument instanceof Boolean) {
            return null;
        }
        if (argument == null) {
            return "Translation argument that is null" + where + " in a style (1.20.1 would write the text null)";
        }
        return "Translation argument of type " + abbreviate(argument.getClass().getName()) + where
                + " in a style (1.20.1 would write its toString as text, and keeps only components, strings, numbers"
                + " and booleans)";
    }

    /** Reads one JSON value; the reader it is given decides how strict the parse is. */
    private static final TypeAdapter<JsonElement> JSON_VALUE = new Gson().getAdapter(JsonElement.class);

    /**
     * Parses text that must be exactly one JSON value, parsed strictly as vanilla 1.20.1's component reader parses it;
     * unlike that reader, input after the value is an error rather than ignored. Throws {@link JsonParseException} for
     * malformed, empty or trailing input.
     */
    private static JsonElement strictJson(String text) {
        JsonReader reader = new JsonReader(new StringReader(text));
        reader.setLenient(false);
        JsonElement json;
        try {
            json = JSON_VALUE.read(reader);
        } catch (IOException e) {
            throw new JsonParseException(e.getMessage(), e);
        }
        boolean trailing;
        try {
            trailing = reader.peek() != JsonToken.END_DOCUMENT;
        } catch (IOException | RuntimeException e) {
            // A strict reader throws here, rather than answering, when more input follows the value.
            trailing = true;
        }
        if (trailing) {
            throw new JsonParseException("More input follows the JSON value");
        }
        return json;
    }

    /**
     * How deeply a style's JSON may nest objects and arrays, the outer object being level 1; deeper JSON fails before
     * it is walked, either way. NBT refuses nesting deeper than 512, and a stored style sits several levels below the
     * item tag, so half that leaves room for the tags around it.
     */
    private static final int MAX_STYLE_DEPTH = 256;

    /** Whether the JSON nests objects and arrays more than {@code depth} levels deep. Looks no deeper than that. */
    private static boolean deeperThan(JsonElement json, int depth) {
        if (!json.isJsonObject() && !json.isJsonArray()) {
            return false;
        }
        if (depth == 0) {
            return true;
        }
        Iterable<JsonElement> children =
                json.isJsonObject() ? json.getAsJsonObject().asMap().values() : json.getAsJsonArray();
        for (JsonElement child : children) {
            if (deeperThan(child, depth - 1)) {
                return true;
            }
        }
        return false;
    }

    /** The text cut to its first 64 characters, so an error message never echoes long client input in full. */
    private static String abbreviate(String text) {
        return text.length() <= 64 ? text : text.substring(0, 64) + "...";
    }

    /** The JSON, cut as {@link #abbreviate(String)} cuts text. Only for JSON already known to nest within the limit. */
    private static String abbreviate(JsonElement json) {
        return abbreviate(json.toString());
    }

    /**
     * The refusal message for the first click or hover event, at any depth of the JSON, that vanilla's reader would
     * drop or change silently, or null when there is none. That is an event without an action, with an action a
     * server may not send or that 1.20.1 does not know, or without its value (a click event's {@code value}; a hover
     * event's {@code contents}, or its legacy {@code value}), and any hover event {@link #refusedHover} refuses.
     * Vanilla's writer leaves out a null value, so a style holding one is refused here.
     *
     * <p>Both codecs run it on the JSON they write ({@code writing} true) as well as on the JSON they read, so every
     * place a component can nest (hover texts, siblings, translation arguments, entity names, selector and NBT
     * separators) is checked the same way in both directions. It looks under every key, including keys vanilla's
     * reader ignores, so an event there is refused too. Nested events are checked before the events of the object
     * holding them, so the message names the innermost problem. The JSON must already be known to nest no deeper than
     * {@link #MAX_STYLE_DEPTH}.
     */
    @Nullable
    private static String refusedActionInJson(JsonElement json, boolean writing) {
        String refused = null;
        if (json.isJsonObject()) {
            JsonObject object = json.getAsJsonObject();
            for (Iterator<Map.Entry<String, JsonElement>> it = object.entrySet().iterator();
                    refused == null && it.hasNext(); ) {
                refused = refusedActionInJson(it.next().getValue(), writing);
            }
            if (refused == null) {
                refused = refusedAction(object.get("clickEvent"), true, writing);
            }
            if (refused == null) {
                refused = refusedAction(object.get("hoverEvent"), false, writing);
            }
        } else if (json.isJsonArray()) {
            for (Iterator<JsonElement> it = json.getAsJsonArray().iterator(); refused == null && it.hasNext(); ) {
                refused = refusedActionInJson(it.next(), writing);
            }
        }
        return refused;
    }

    /**
     * The refusal message for the first problem in the JSON of a style or of a legacy entity name, or null when there
     * is none: first any event {@link #refusedActionInJson} refuses, then any value {@link #refusedValueInJson}
     * refuses, so an event's own message wins over a null or empty part inside it. Both codecs run it on the JSON they
     * read and on the JSON they write. The JSON must already be known to nest no deeper than {@link #MAX_STYLE_DEPTH}.
     *
     * <p>Last come the string positions ({@link #refusedStringInComponent}): a boolean there fails on every path, and
     * a number fails when the style was read from other ops than JSON.
     *
     * @param topFormatting whether the formatting and colour of the outer object's own keys are checked too; false
     *     only for a style being read, whose top-level keys {@link #readStyle} checks itself
     * @param fromNbt whether the JSON came from other ops than JSON (NBT), where a string position holds only a string
     */
    @Nullable
    private static String refusedInJson(JsonElement json, boolean writing, boolean topFormatting, boolean fromNbt) {
        String refused = refusedActionInJson(json, writing);
        if (refused == null) {
            refused = refusedValueInJson(json, null, topFormatting);
        }
        return refused != null ? refused : refusedStringInComponent(json, fromNbt);
    }

    /**
     * The keys vanilla 1.20.1's component reader reads for the one kind of component it picks, in its order: the
     * first present of {@code text}; {@code translate} (with {@code fallback} and {@code with}); {@code score};
     * {@code selector} (with {@code separator}); {@code keybind}; {@code nbt} (with {@code separator},
     * {@code interpret} and the first present of {@code block}, {@code entity} and {@code storage}). It ignores the
     * other kinds' keys. 1.21.1 picks the kind differently (it tries text, translatable, keybind, score, selector and
     * nbt and takes the first that decodes, and a {@code type} key picks the kind strictly); the kit follows 1.20.1's
     * reader. Empty when the object is none of these, which vanilla refuses.
     */
    private static List<String> kindKeys(JsonObject component) {
        if (component.has("text")) {
            return List.of("text");
        } else if (component.has("translate")) {
            return List.of("translate", "fallback", "with");
        } else if (component.has("score")) {
            return List.of("score");
        } else if (component.has("selector")) {
            return List.of("selector", "separator");
        } else if (component.has("keybind")) {
            return List.of("keybind");
        } else if (component.has("nbt")) {
            String source = component.has("block") ? "block" : component.has("entity") ? "entity" : "storage";
            return List.of("nbt", "separator", "interpret", source);
        }
        return List.of();
    }

    /**
     * The refusal message for the first string position, in component JSON as vanilla 1.20.1 reads it, that holds
     * something 1.21 would not read as a string, or null when there is none. 1.21 reads these through DFU's
     * {@code getStringValue}: {@code JsonOps} takes a string or a number (read as its text, as 1.20.1 reads it too),
     * {@code NbtOps} only a string tag. So a boolean fails on every path, and a number fails when the style came from
     * other ops than JSON; an object or array fails too. The positions, as vanilla reads them (R295): the string keys
     * of the one kind of component it reads ({@link #kindKeys}: {@code text}; {@code translate} and
     * {@code fallback}; a score's {@code name} and {@code objective}; {@code selector}; {@code keybind}; {@code nbt}
     * and its one data source), the style keys every component has ({@code insertion}, {@code font} and a click
     * event's {@code value}), and a component read from a primitive (a hover text's {@code contents}, a legacy hover
     * {@code value}, an element of {@code extra} or of a component list), at any depth: in hover texts, entity names,
     * siblings, the separator and translation arguments of the kinds that read them, and translation arguments that
     * are components. Another kind's keys, which vanilla ignores, are not checked; nor is a primitive translation
     * argument (R288). An nbt component's {@code interpret} is checked here too, and must be a boolean. Only objects
     * vanilla reads as components are walked as components (R296): a show_item's contents, a click or hover event and
     * a show_entity's contents are not. The JSON must already be known to nest no deeper than {@link #MAX_STYLE_DEPTH}.
     */
    @Nullable
    private static String refusedStringInComponent(JsonElement component, boolean fromNbt) {
        if (component.isJsonPrimitive()) {
            return refusedString(component, "text component", fromNbt);
        }
        if (component.isJsonArray()) {
            for (JsonElement element : component.getAsJsonArray()) {
                String refused = refusedStringInComponent(element, fromNbt);
                if (refused != null) {
                    return refused;
                }
            }
            return null;
        }
        if (!component.isJsonObject()) {
            return null;
        }
        JsonObject object = component.getAsJsonObject();
        String refused = null;
        for (String key : kindKeys(object)) {
            JsonElement value = object.get(key);
            if (refused == null && value != null) {
                refused = refusedStringInKind(key, value, fromNbt);
            }
        }
        for (Iterator<String> it = List.of("insertion", "font").iterator(); refused == null && it.hasNext(); ) {
            String key = it.next();
            JsonElement value = object.get(key);
            refused = value == null ? null : refusedString(value, key, fromNbt);
        }
        JsonElement extra = object.get("extra");
        if (refused == null && extra != null) {
            refused = refusedStringInComponent(extra, fromNbt);
        }
        JsonElement click = object.get("clickEvent");
        JsonElement clickValue = click != null && click.isJsonObject() ? click.getAsJsonObject().get("value") : null;
        if (refused == null && clickValue != null) {
            refused = refusedString(clickValue, "click event value", fromNbt);
        }
        JsonElement hover = object.get("hoverEvent");
        if (refused == null && hover != null && hover.isJsonObject()) {
            refused = refusedStringInHover(hover.getAsJsonObject(), fromNbt);
        }
        return refused;
    }

    /** {@link #refusedStringInComponent} for one key of the component's kind ({@link #kindKeys}). */
    @Nullable
    private static String refusedStringInKind(String key, JsonElement value, boolean fromNbt) {
        if (key.equals("with")) {
            String refused = null;
            if (value.isJsonArray()) {
                for (Iterator<JsonElement> it = value.getAsJsonArray().iterator(); refused == null && it.hasNext(); ) {
                    JsonElement argument = it.next();
                    refused = argument.isJsonPrimitive() ? null : refusedStringInComponent(argument, fromNbt);
                }
            }
            return refused;
        }
        if (key.equals("separator")) {
            return refusedStringInComponent(value, fromNbt);
        }
        if (key.equals("interpret")) {
            // A style read from NBT has had a number here turned into a boolean (withBooleans); a legacy name has not.
            boolean bool = value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean();
            return bool ? null : "Style interpret must be a boolean, got: " + abbreviate(value);
        }
        if (key.equals("score")) {
            String refused = null;
            if (value.isJsonObject()) {
                for (Iterator<String> it = List.of("name", "objective").iterator(); refused == null && it.hasNext(); ) {
                    String part = it.next();
                    JsonElement string = value.getAsJsonObject().get(part);
                    refused = string == null ? null : refusedString(string, "score " + part, fromNbt);
                }
            }
            return refused;
        }
        return refusedString(value, key, fromNbt);
    }

    /** {@link #refusedStringInComponent} for the components a hover event holds: its text, name or legacy value. */
    @Nullable
    private static String refusedStringInHover(JsonObject hover, boolean fromNbt) {
        JsonElement action = hover.get("action");
        String name = action != null && action.isJsonPrimitive() ? action.getAsString() : "";
        JsonElement contents = hover.get("contents");
        JsonElement value = hover.get("value");
        if (contents == null) {
            // A legacy value is a component; its text is the SNBT or the hover text.
            return value == null ? null : refusedStringInComponent(value, fromNbt);
        }
        if (name.equals("show_text")) {
            return refusedStringInComponent(contents, fromNbt);
        }
        JsonElement entityName = name.equals("show_entity") && contents.isJsonObject()
                ? contents.getAsJsonObject().get("name") : null;
        return entityName == null ? null : refusedStringInComponent(entityName, fromNbt);
    }

    /** The refusal message for a value in a string position that 1.21 would not read as a string, or null. */
    @Nullable
    private static String refusedString(JsonElement value, String position, boolean fromNbt) {
        boolean string = value.isJsonPrimitive() && (value.getAsJsonPrimitive().isString()
                || !fromNbt && value.getAsJsonPrimitive().isNumber());
        return string || value.isJsonNull() ? null
                : "Style " + position + " must be a string, got: " + abbreviate(value);
    }

    /**
     * The refusal message for the first value, at any depth of the JSON, that vanilla 1.20.1's reader would read as
     * something else or drop, or null when there is none. It refuses:
     * <ul>
     *     <li>every JSON null, and every empty array except the value of a {@code with} key. Where a component is
     *     read (hover contents, a legacy value, an entity name, an element of {@code extra} or {@code with}) vanilla
     *     reads either as no component: it drops the hover event or entity name that holds one, keeps a null
     *     translation argument that it then writes as the text {@code null}, or fails. Under any other key it fails
     *     or ignores the value. An empty {@code with} list is a translation with no arguments, read as written;</li>
     *     <li>a value under a formatting style key ({@link #FORMATTING_KEYS}) that is not a JSON boolean. Vanilla
     *     reads {@code "true"} and {@code ["true"]} as true, a number as false, and fails on an object; 1.21 refuses
     *     them all. A style being read has had its numbers turned into booleans first ({@link #withBooleans}). An nbt
     *     component's {@code interpret} is checked by {@link #refusedStringInComponent} instead, only on objects
     *     vanilla reads as components of the {@code nbt} kind (R295, R296);</li>
     *     <li>a value under a {@code color} key that is not a string 1.20.1's {@link TextColor#parseColor} reads,
     *     which vanilla drops, or that it reads to a colour outside 0..{@code #FFFFFF}, which 1.21 refuses
     *     ({@link #refusedColour}).</li>
     * </ul>
     * It looks under every key, including keys vanilla's reader ignores, as {@link #refusedActionInJson} does. The
     * JSON must already be known to nest no deeper than {@link #MAX_STYLE_DEPTH}.
     *
     * @param key the key the value is under, or null for an array element or the outer value
     * @param formatting whether the formatting and colour of this value's own keys, if it is an object, are checked;
     *     every value nested in it is checked either way
     */
    @Nullable
    private static String refusedValueInJson(JsonElement json, @Nullable String key, boolean formatting) {
        String where = key == null ? "" : " under " + abbreviate(key);
        if (json.isJsonNull()) {
            return "Null" + where + " in a style";
        }
        if (json.isJsonArray()) {
            JsonArray array = json.getAsJsonArray();
            if (array.isEmpty() && !"with".equals(key)) {
                return "Empty array" + where + " in a style";
            }
            for (JsonElement element : array) {
                String refused = refusedValueInJson(element, null, true);
                if (refused != null) {
                    return refused;
                }
            }
        } else if (json.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject().entrySet()) {
                String name = entry.getKey();
                JsonElement value = entry.getValue();
                String refused = refusedValueInJson(value, name, true);
                if (refused != null) {
                    return refused;
                }
                if (formatting && FORMATTING_KEYS.contains(name)
                        && !(value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean())) {
                    return "Style " + abbreviate(name) + " must be a boolean, got: " + abbreviate(value);
                }
                if (formatting && name.equals("color")) {
                    String colour = refusedColour(value);
                    if (colour != null) {
                        return colour;
                    }
                }
            }
        }
        return null;
    }

    /**
     * The refusal message for a colour value, or null when it is a string that 1.20.1's {@link TextColor#parseColor}
     * reads to a colour from 0 to {@code #FFFFFF}. A colour it reads outside that range, which 1.21 refuses, is named
     * as sent.
     */
    @Nullable
    private static String refusedColour(JsonElement json) {
        TextColor colour = json.isJsonPrimitive() && json.getAsJsonPrimitive().isString()
                ? TextColor.parseColor(json.getAsString()) : null;
        if (colour == null) {
            return "Invalid style color: " + abbreviate(json);
        }
        if (!inColourRange(colour)) {
            return "Color value out of range in a style: " + abbreviate(json.getAsString());
        }
        return null;
    }

    @Nullable
    private static String refusedAction(@Nullable JsonElement event, boolean click, boolean writing) {
        if (event == null || !event.isJsonObject()) {
            return null;
        }
        JsonObject object = event.getAsJsonObject();
        String kind = click ? "Click" : "Hover";
        JsonElement action = object.get("action");
        if (action == null || !action.isJsonPrimitive()) {
            return kind + " event without an action in a style: " + abbreviate(object);
        }
        String name = action.getAsString();
        boolean known;
        boolean allowed;
        if (click) {
            ClickEvent.Action found = ClickEvent.Action.getByName(name);
            known = found != null;
            allowed = known && found.isAllowedFromServer();
        } else {
            HoverEvent.Action<?> found = HoverEvent.Action.getByName(name);
            known = found != null;
            allowed = known && found.isAllowedFromServer();
        }
        if (!known) {
            return "Unknown " + kind.toLowerCase(Locale.ROOT) + " action " + abbreviate(name) + " in a style";
        }
        if (!allowed) {
            return kind + " action " + name + " cannot be used in a style";
        }
        if (click ? !hasValue(object, "value") : !hasValue(object, "contents") && !hasValue(object, "value")) {
            return kind + " event " + name + " without its " + (click ? "value" : "contents") + " in a style";
        }
        return click ? null : refusedHover(object, name, writing);
    }

    /**
     * The refusal message for a hover event, whose action is known and allowed, that vanilla 1.20.1's reader would
     * drop or change silently; null when it reads the event as written. It refuses:
     * <ul>
     *     <li>a {@code show_text} whose contents are null (beside a legacy {@code value}) or an empty array. Contents
     *     that hold a null or an empty array deeper down are refused by {@link #refusedValueInJson} after this walk,
     *     and other malformed contents make vanilla's reader throw, which the caller reports;</li>
     *     <li>a {@code show_entity} in the contents form that is not an object, whose {@code type} is not a known
     *     entity type (an unknown type is read as the pig) or whose {@code id} is not a UUID;</li>
     *     <li>a {@code show_entity} in the legacy form whose {@code name} vanilla would drop or read in part: one that
     *     is not a string, or not one strict JSON value, or that nests too deeply or holds an event refused here (the
     *     name is JSON inside the SNBT, so the walk over the style's JSON cannot see into it);</li>
     *     <li>a {@code show_item} with a {@code tag} the reader drops: an SNBT string that does not parse (the reader
     *     would log a warning and drop it), or in the legacy form a {@code tag} that is not a compound. The tag is
     *     checked before the reader runs, so a refused tag logs nothing. When writing, also a tag whose SNBT does not
     *     read back as written;</li>
     *     <li>a {@code show_item} whose count the reader would read as another number, or whose item reads as empty:
     *     an unknown item id (read as air), air itself, or a count below 1. 1.21 refuses an empty item too;</li>
     *     <li>a {@code show_item} in the legacy form that carries an item {@code tag} or names a damageable item. See
     *     {@link #contentsForm}: vanilla would build the item to read it, which may change the tag.</li>
     * </ul>
     * Vanilla's reader runs only on {@code show_item} and the legacy {@code show_entity}, and only on their contents
     * form ({@link #contentsForm}), which it reads without building an item stack; emptiness is decided from the item
     * and count it read, never from a built stack. {@code show_text} and the contents form of {@code show_entity} are
     * checked directly, so a hover text is not read again by every hover event around it. SNBT has no depth limit of
     * its own, so input nested too deeply to parse is refused too, never a {@link StackOverflowError}.
     */
    // Forge deprecates the vanilla registries in favour of ForgeRegistries, which loader-neutral common code
    // cannot use.
    @SuppressWarnings("deprecation")
    @Nullable
    private static String refusedHover(JsonObject object, String name, boolean writing) {
        String cannotRead = "Hover event " + name + " that 1.20.1 cannot read in a style: ";
        try {
            // Vanilla reads the legacy value only when there is no contents key at all, not even a null one.
            JsonElement contents = object.get("contents");
            JsonElement value = object.get("value");
            if (name.equals("show_text")) {
                boolean empty = contents != null && (contents.isJsonNull()
                        || contents.isJsonArray() && contents.getAsJsonArray().size() == 0);
                return empty ? "Hover event show_text with null or empty contents in a style: " + abbreviate(object)
                        : null;
            }
            if (name.equals("show_entity") && contents != null) {
                return refusedEntityContents(contents, object);
            }
            if (name.equals("show_entity")) {
                String refusedName = refusedLegacyName(legacySnbt(value), object, writing);
                if (refusedName != null) {
                    return refusedName;
                }
            }
            if (name.equals("show_item") && itemTagDropped(contents, value, writing)) {
                return "Hover event show_item whose item tag 1.20.1 would drop or change in a style: "
                        + abbreviate(object);
            }
            if (name.equals("show_item") && countChanged(contents, value)) {
                return "Hover event show_item whose count 1.20.1 would read as another number in a style: "
                        + abbreviate(object);
            }
            // The contents form, which vanilla reads without building the item stack (its legacy reader builds it).
            HoverEvent hover = HoverEvent.deserialize(contentsEvent(object));
            if (hover == null) {
                // A safety net, which no known input reaches: only show_item and the legacy show_entity get here,
                // and vanilla reads both forms as an event or throws.
                return cannotRead + abbreviate(object);
            }
            HoverEvent.ItemStackInfo item = hover.getValue(HoverEvent.Action.SHOW_ITEM);
            if (item != null && contents == null && legacyItemRebuilt(legacySnbt(value))) {
                return "Hover event show_item in the legacy form with an item tag or a damageable item in a style"
                        + " (1.20.1 builds the item to read it; use the contents form): " + abbreviate(object);
            }
            if (item != null && emptyItem(hover)) {
                return "Hover event show_item with an empty or unknown item in a style: " + abbreviate(object);
            }
            HoverEvent.EntityTooltipInfo entity = hover.getValue(HoverEvent.Action.SHOW_ENTITY);
            if (entity != null) {
                String type = legacySnbt(value).getString("type");
                if (!BuiltInRegistries.ENTITY_TYPE.getKey(entity.type).equals(ResourceLocation.tryParse(type))) {
                    return "Hover event show_entity with an unknown entity type " + abbreviate(type) + " in a style";
                }
            }
            return null;
        } catch (RuntimeException e) {
            return cannotRead + abbreviate(String.valueOf(e.getMessage()));
        } catch (StackOverflowError e) {
            return cannotRead + "it nests too deeply";
        }
    }

    /**
     * The refusal message for the contents of a {@code show_entity} event that vanilla 1.20.1's reader would drop or
     * change, checked without running that reader: contents that are not an object (read as no event), a
     * {@code type} that is not a known entity type (an unknown one is read as the pig), or an {@code id} that is not a
     * UUID. A name is part of the style's JSON, so the caller's walk checks it.
     */
    // Forge deprecates the vanilla registries in favour of ForgeRegistries, which loader-neutral common code
    // cannot use.
    @SuppressWarnings("deprecation")
    @Nullable
    private static String refusedEntityContents(JsonElement contents, JsonObject object) {
        if (!contents.isJsonObject()) {
            return "Hover event show_entity whose contents are not an object in a style: " + abbreviate(object);
        }
        JsonElement type = contents.getAsJsonObject().get("type");
        ResourceLocation typeId = type != null && type.isJsonPrimitive() ? ResourceLocation.tryParse(type.getAsString())
                : null;
        if (typeId == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(typeId)) {
            return "Hover event show_entity with an unknown entity type in a style: " + abbreviate(object);
        }
        JsonElement id = contents.getAsJsonObject().get("id");
        try {
            UUID.fromString(id != null && id.isJsonPrimitive() ? id.getAsString() : "");
        } catch (IllegalArgumentException e) {
            return "Hover event show_entity whose id is not a UUID in a style: " + abbreviate(object);
        }
        return null;
    }

    /**
     * The refusal message for the name in a legacy {@code show_entity} value, or null when vanilla 1.20.1 reads it as
     * written or there is none. Vanilla reads a name only from an SNBT string (any other tag is read as no name), and
     * reads only the first JSON value in it. A name that is present must therefore be a string. One that is empty or
     * only JSON whitespace ({@link #isJsonBlank}) is no name; any other must hold exactly one strict JSON value (so a
     * name of another blank character, which vanilla fails to parse and so drops the event, is refused), nest no deeper
     * than {@link #MAX_STYLE_DEPTH}, and hold nothing {@link #refusedInJson} refuses: no refused event, no null or
     * empty array (the name itself included, which vanilla reads as no name), and no formatting value or colour vanilla
     * would read as something else.
     */
    @Nullable
    private static String refusedLegacyName(CompoundTag entity, JsonObject object, boolean writing) {
        if (!entity.contains("name")) {
            return null;
        }
        if (!entity.contains("name", Tag.TAG_STRING)) {
            return "Hover event show_entity whose name is not a string in a style: " + abbreviate(object);
        }
        String text = entity.getString("name");
        if (isJsonBlank(text)) {
            // Vanilla's reader reads an empty name as no name, as the contents form writes it.
            return null;
        }
        JsonElement name;
        try {
            name = strictJson(text);
        } catch (RuntimeException e) {
            return "Hover event show_entity whose name is not one JSON value in a style: "
                    + abbreviate(String.valueOf(e.getMessage()));
        }
        if (deeperThan(name, MAX_STYLE_DEPTH)) {
            return "Hover event show_entity whose name nests deeper than " + MAX_STYLE_DEPTH + " levels in a style";
        }
        // The name never passes through withBooleans, so a number under a formatting key in it is refused.
        return refusedInJson(name, writing, true, false);
    }

    /**
     * Whether vanilla 1.20.1's reader would drop or change the item tag of a {@code show_item} event. In the contents
     * form, a {@code tag} string that does not parse as SNBT, and, when writing, one that does not read back as the
     * same SNBT (a NaN or infinite number is written as {@code NaNd}, which reads back as a string); in the legacy
     * form, a {@code tag} that is not a compound. A legacy value that does not parse at all throws, as does a contents
     * {@code tag} that is not a string (vanilla's reader throws for that too).
     */
    private static boolean itemTagDropped(@Nullable JsonElement contents, @Nullable JsonElement value,
            boolean writing) {
        if (contents == null) {
            CompoundTag legacy = legacySnbt(value);
            return legacy.contains("tag") && !legacy.contains("tag", Tag.TAG_COMPOUND);
        }
        JsonElement tag = contents.isJsonObject() ? contents.getAsJsonObject().get("tag") : null;
        if (tag == null || !tag.isJsonPrimitive()) {
            return false;
        }
        try {
            Tag parsed = TagParser.parseTag(tag.getAsString());
            // Vanilla writes canonical SNBT (keys sorted), so a tag that survives writing reads back as the same text.
            // Hand-written SNBT is formatted freely, so this applies only when writing.
            return writing && !parsed.toString().equals(tag.getAsString());
        } catch (CommandSyntaxException e) {
            return true;
        }
    }

    /**
     * Whether vanilla 1.20.1's reader would read the count of a {@code show_item} event as another number: a
     * contents {@code count} that is not a whole int, or a legacy {@code Count} that is not a whole byte (an int of
     * 300 is read as the byte 44).
     */
    private static boolean countChanged(@Nullable JsonElement contents, @Nullable JsonElement value) {
        if (contents == null) {
            Tag count = legacySnbt(value).get("Count");
            return count instanceof NumericTag number && number.getAsDouble() != number.getAsByte();
        }
        JsonElement count = contents.isJsonObject() ? contents.getAsJsonObject().get("count") : null;
        return count != null && count.isJsonPrimitive() && count.getAsJsonPrimitive().isNumber()
                && count.getAsDouble() != count.getAsInt();
    }

    /**
     * Whether vanilla 1.20.1's legacy {@code show_item} reader could read the item differently from its contents form
     * ({@link #contentsForm}): when the value carries a {@code tag}, or names a damageable item. That reader builds
     * the item stack, which runs the item's own check of its tag (a player head with a {@code SkullOwner} name looks
     * the profile up and rewrites the tag; a mod's item may do anything) and gives a damageable item a
     * {@code Damage} of 0. Neither can be told apart without building the stack, so both are refused. Damageable
     * means {@link Item#canBeDepleted()}, vanilla's test; on Forge, a mod's item that overrides
     * {@code isDamageable(ItemStack)} to answer otherwise for a stack with no tag is not detected.
     */
    // Forge deprecates the vanilla registries in favour of ForgeRegistries, which loader-neutral common code
    // cannot use.
    @SuppressWarnings("deprecation")
    private static boolean legacyItemRebuilt(CompoundTag snbt) {
        ResourceLocation id = ResourceLocation.tryParse(snbt.getString("id"));
        Item item = id == null ? Items.AIR : BuiltInRegistries.ITEM.get(id);
        return snbt.contains("tag") || item.canBeDepleted();
    }

    /**
     * Whether the item a {@code show_item} event was read as is empty: air (which an unknown id reads as) or a count
     * below 1, as {@link ItemStack#isEmpty()} decides. It reads the item and count back through vanilla's own writer
     * of the event, so it builds no item stack: building one would run the item's check of its tag, such as a player
     * head's profile lookup, on data a client sent.
     */
    // Forge deprecates the vanilla registries in favour of ForgeRegistries, which loader-neutral common code
    // cannot use.
    @SuppressWarnings("deprecation")
    private static boolean emptyItem(HoverEvent hover) {
        JsonObject read = hover.serialize().getAsJsonObject("contents");
        Item item = BuiltInRegistries.ITEM.get(new ResourceLocation(read.get("id").getAsString()));
        int count = read.has("count") ? read.get("count").getAsInt() : 1;
        return item == Items.AIR || count < 1;
    }

    /**
     * A copy of the JSON in which every hover event in the legacy {@code show_item} or {@code show_entity} form (a
     * {@code value} and no {@code contents} key), at any depth, is rewritten into the contents form
     * ({@link #contentsEvent}). Vanilla 1.20.1 reads a legacy {@code show_item} by building the item stack with its
     * tag ({@code ItemStack.of}), which runs item code such as a player head's profile lookup; it reads the contents
     * form into the item, count and tag alone. Every vanilla read of client JSON goes through this. The JSON must
     * already be known to nest no deeper than {@link #MAX_STYLE_DEPTH}. Throws when a legacy value does not parse.
     */
    private static JsonElement contentsForm(JsonElement json) {
        if (json.isJsonArray()) {
            JsonArray copy = new JsonArray();
            for (JsonElement element : json.getAsJsonArray()) {
                copy.add(contentsForm(element));
            }
            return copy;
        }
        if (!json.isJsonObject()) {
            return json;
        }
        JsonObject copy = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject().entrySet()) {
            copy.add(entry.getKey(), contentsForm(entry.getValue()));
        }
        JsonElement hover = copy.get("hoverEvent");
        if (hover != null && hover.isJsonObject()) {
            copy.add("hoverEvent", contentsEvent(hover.getAsJsonObject()));
        }
        return copy;
    }

    /**
     * The hover event in the contents form, or the event itself when it is not a legacy {@code show_item} or
     * {@code show_entity}. Vanilla 1.20.1 reads the rewritten event as it would read the legacy one, except where
     * {@link #refusedHover} refuses the legacy event first:
     * <ul>
     *     <li>{@code show_item}: the {@code id} (one that is not a resource location becomes air, which vanilla reads
     *     it as, through the empty stack), the {@code Count} byte, and the {@code tag} compound as SNBT. Vanilla's
     *     legacy reader builds the stack, which runs the item's {@code verifyTagAfterLoad} on a tag (it may rewrite
     *     the tag) and, on Forge, its {@code isDamageable(ItemStack)}, and gives a damageable item a {@code Damage}
     *     of 0; such events (an item tag, or a damageable item) are refused ({@link #legacyItemRebuilt}). For any
     *     other item the rewritten event reads as the item and count vanilla reads, without a tag, and runs none of
     *     that item code. Forge 47.1.3 gathers item capabilities lazily, so vanilla's build runs no capability code
     *     either. Other keys are dropped, as vanilla's hover value keeps only the item, count and tag: on Forge, that
     *     includes {@code ForgeCaps}, which vanilla would read into the stack it builds (common code cannot carry
     *     capabilities);</li>
     *     <li>{@code show_entity}: the {@code type} and {@code id} strings, and the {@code name}, read as JSON text
     *     (and itself rewritten, so a legacy {@code show_item} inside the name builds no stack either) unless it is
     *     empty or only JSON whitespace. Vanilla reads a name only from a string, and such a name as no name; a name
     *     that is not a string or not one strict JSON value is refused ({@link #refusedLegacyName}).</li>
     * </ul>
     * Throws when the legacy value does not parse.
     */
    private static JsonObject contentsEvent(JsonObject event) {
        JsonElement action = event.get("action");
        String name = action != null && action.isJsonPrimitive() ? action.getAsString() : "";
        // Vanilla reads the legacy value only when there is no contents key at all, not even a null one.
        boolean legacy = !event.has("contents") && hasValue(event, "value");
        if (!legacy || !name.equals("show_item") && !name.equals("show_entity")) {
            return event;
        }
        CompoundTag snbt = legacySnbt(event.get("value"));
        JsonObject contents = new JsonObject();
        if (name.equals("show_item")) {
            ResourceLocation id = ResourceLocation.tryParse(snbt.getString("id"));
            contents.addProperty("id", id == null ? "minecraft:air" : id.toString());
            contents.addProperty("count", snbt.getByte("Count"));
            if (snbt.contains("tag", Tag.TAG_COMPOUND)) {
                contents.addProperty("tag", snbt.getCompound("tag").toString());
            }
        } else {
            contents.addProperty("type", snbt.getString("type"));
            contents.addProperty("id", snbt.getString("id"));
            String text = snbt.getString("name");
            if (!isJsonBlank(text)) {
                contents.add("name", contentsForm(strictJson(text)));
            }
        }
        JsonObject rewritten = new JsonObject();
        rewritten.addProperty("action", name);
        rewritten.add("contents", contents);
        return rewritten;
    }

    /**
     * The SNBT compound that the text of a legacy {@code show_item} or {@code show_entity} value holds, parsed as
     * vanilla 1.20.1's reader parses it. The value is component JSON; it is read in the contents form
     * ({@link #contentsForm}), so no hover event inside it builds an item. Throws when it does not parse.
     */
    private static CompoundTag legacySnbt(JsonElement value) {
        Component text = value == null ? null : Component.Serializer.fromJson(contentsForm(value));
        if (text == null) {
            throw new IllegalArgumentException("no legacy value");
        }
        try {
            return TagParser.parseTag(text.getString());
        } catch (CommandSyntaxException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
    }

    /**
     * Whether the text is empty or holds only JSON whitespace (space, tab, carriage return, line feed), which vanilla
     * 1.20.1's strict JSON reader reads as no value. Any other character, even one Java counts as whitespace, makes
     * that reader fail.
     */
    private static boolean isJsonBlank(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c != ' ' && c != '\t' && c != '\r' && c != '\n') {
                return false;
            }
        }
        return true;
    }

    private static boolean hasValue(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && !value.isJsonNull();
    }

    /**
     * Turns numbers under boolean keys back into booleans, at every depth. NBT has no boolean type and stores one as
     * a byte, which 1.20.1's JSON readers would otherwise read as false.
     */
    private static JsonElement withBooleans(JsonElement value, @Nullable String key) {
        if (key != null && BOOLEAN_KEYS.contains(key) && value.isJsonPrimitive()
                && value.getAsJsonPrimitive().isNumber()) {
            // As DFU's JsonOps reads a number as a boolean: only its low byte counts.
            return new JsonPrimitive(value.getAsNumber().byteValue() != 0);
        }
        if (value.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : value.getAsJsonObject().entrySet()) {
                entry.setValue(withBooleans(entry.getValue(), entry.getKey()));
            }
        } else if (value.isJsonArray()) {
            JsonArray array = value.getAsJsonArray();
            for (int i = 0; i < array.size(); i++) {
                array.set(i, withBooleans(array.get(i), null));
            }
        }
        return value;
    }

    // Forge deprecates the vanilla registries in favour of ForgeRegistries, which loader-neutral common code
    // cannot use.
    @SuppressWarnings("deprecation")
    private static void writeStack(RegistryFriendlyByteBuf buf, ItemStack stack) {
        int id = BuiltInRegistries.ITEM.getId(stack.getItem());
        // The item registry is defaulted: an unknown item answers air's id, so check the id maps back to the item.
        if (id < 0 || BuiltInRegistries.ITEM.byId(id) != stack.getItem()) {
            // An unregistered item's own text comes from the registry's default key (air), so name its class.
            throw new EncoderException("Item is not in the item registry: an unregistered "
                    + stack.getItem().getClass().getName());
        }
        buf.writeVarInt(stack.getCount());
        buf.writeVarInt(id);
        buf.writeNbt(stack.getTag());
    }

    /** Reads a stack; a count of 0 or the air item gives {@link ItemStack#EMPTY} (after consuming any tag). */
    // Forge deprecates the vanilla registries in favour of ForgeRegistries, which loader-neutral common code
    // cannot use.
    @SuppressWarnings("deprecation")
    private static ItemStack readStack(RegistryFriendlyByteBuf buf) {
        int count = ByteBufCodecs.readVarInt(buf);
        if (count < 0) {
            throw new DecoderException("Negative ItemStack count " + count);
        }
        if (count == 0) {
            return ItemStack.EMPTY;
        }
        int id = ByteBufCodecs.readVarInt(buf);
        Holder.Reference<Item> holder = BuiltInRegistries.ITEM.getHolder(id)
                .orElseThrow(() -> new DecoderException("Unknown item id " + id));
        CompoundTag tag = ByteBufCodecs.decoding("item tag", buf::readNbt);
        Item item = holder.value();
        if (item == Items.AIR) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = new ItemStack(item, count);
        // setTag on a damageable item writes Damage:0 even for a null tag, so only call it for a real tag.
        if (tag != null) {
            stack.setTag(tag);
        }
        return stack;
    }
}
