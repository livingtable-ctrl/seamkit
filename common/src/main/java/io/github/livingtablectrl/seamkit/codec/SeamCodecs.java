package io.github.livingtablectrl.seamkit.codec;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Codecs that 1.21 keeps as static fields on vanilla classes ({@code ItemStack.STREAM_CODEC},
 * {@code ItemStack.OPTIONAL_STREAM_CODEC}, {@code ComponentSerialization.STREAM_CODEC}, {@code BlockPos.STREAM_CODEC},
 * {@code GlobalPos.STREAM_CODEC}). Seam Kit cannot add fields to vanilla classes, so they live here.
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

    private SeamCodecs() {}

    /** The text cut to its first 64 characters, so an error message never echoes long client input in full. */
    private static String abbreviate(String text) {
        return text.length() <= 64 ? text : text.substring(0, 64) + "...";
    }

    // Forge deprecates the vanilla registries in favour of ForgeRegistries, which loader-neutral common code
    // cannot use.
    @SuppressWarnings("deprecation")
    private static void writeStack(RegistryFriendlyByteBuf buf, ItemStack stack) {
        int id = BuiltInRegistries.ITEM.getId(stack.getItem());
        // The item registry is defaulted: an unknown item answers air's id, so check the id maps back to the item.
        if (id < 0 || BuiltInRegistries.ITEM.byId(id) != stack.getItem()) {
            throw new EncoderException("Item is not in the item registry: " + stack.getItem());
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
