package io.github.livingtablectrl.seamkit.network;

import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.platform.Services;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;

/**
 * The bytes of one packet on a namespace channel: one unsigned byte, the payload's index in the namespace's
 * registrations sorted by id, followed by the payload's codec bytes. Internal: shared by the loader backends; not a
 * stable API for other mods.
 */
public final class PayloadWire {
    /** The bytes the index adds in front of the codec bytes. */
    public static final int INDEX_BYTES = 1;
    /** The reason given for a packet with no bytes at all. */
    public static final String EMPTY_REASON = "the packet is empty";
    private static final int MAX_INDEX = 255;

    private PayloadWire() {}

    /**
     * The registries to encode and decode with: {@code Services.PLATFORM.currentRegistryAccess()}.
     *
     * @return the registry access
     * @throws IllegalStateException if there is none yet
     */
    public static RegistryAccess currentAccess() {
        return Services.PLATFORM.currentRegistryAccess().orElseThrow(() -> new IllegalStateException(
                "Seam Kit cannot encode or decode payloads: there is no registry access yet (no server is running "
                        + "and the client is not connected)"));
    }

    /**
     * Encodes a payload into a fresh heap buffer: the index byte, then the registration's codec bytes. An exception
     * from the codec reaches the caller unchanged.
     *
     * @param index the payload's index in its namespace, 0 to 255
     * @param registration the payload's registration
     * @param payload the payload; its class must be the one the registration's codec takes
     * @param access the registries the codec may use
     * @return the buffer, its reader index at 0
     * @throws IllegalArgumentException if the index is out of range
     * @throws ClassCastException if the payload is not of the codec's type
     */
    public static ByteBuf encode(int index, PayloadRegistration<?> registration, CustomPacketPayload payload,
            RegistryAccess access) {
        Objects.requireNonNull(registration, "registration");
        Objects.requireNonNull(payload, "payload");
        Objects.requireNonNull(access, "access");
        if (index < 0 || index > MAX_INDEX) {
            throw new IllegalArgumentException("Payload index " + index + " is outside 0.." + MAX_INDEX);
        }
        ByteBuf buf = Unpooled.buffer();
        buf.writeByte(index);
        encodeBody(registration, payload, new RegistryFriendlyByteBuf(buf, access));
        return buf;
    }

    /**
     * Decodes one packet, reading all its readable bytes.
     *
     * @param data the packet's bytes
     * @param sortedById the namespace's registrations, sorted by id
     * @param arriving the direction the packet arrived in: {@link PacketFlow#SERVERBOUND} on the server
     * @param access the registries the codec may use
     * @return the registration and the payload
     * @throws UnreadablePayloadException if the packet is empty, its index names no payload, the payload is not
     *     registered for the arriving direction, the decoder throws, or bytes are left over after decoding
     */
    public static Decoded decode(ByteBuf data, List<PayloadRegistration<?>> sortedById, PacketFlow arriving,
            RegistryAccess access) {
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(sortedById, "sortedById");
        Objects.requireNonNull(arriving, "arriving");
        Objects.requireNonNull(access, "access");
        if (!data.isReadable()) {
            throw new UnreadablePayloadException(null, -1, EMPTY_REASON, null);
        }
        int index = data.readUnsignedByte();
        if (index >= sortedById.size()) {
            throw new UnreadablePayloadException(null, index, "unknown payload index " + index + "; this side has "
                    + sortedById.size() + " payloads on the channel", null);
        }
        PayloadRegistration<?> registration = sortedById.get(index);
        ResourceLocation id = registration.type().id();
        if (!registration.flows().contains(arriving)) {
            throw new UnreadablePayloadException(id, index, "it is not registered as "
                    + PayloadLimits.directionName(arriving), null);
        }
        CustomPacketPayload payload;
        try {
            payload = registration.codec().decode(new RegistryFriendlyByteBuf(data, access));
        } catch (RuntimeException e) {
            throw new UnreadablePayloadException(id, index, "the decoder failed: " + e, e);
        }
        int left = data.readableBytes();
        if (left > 0) {
            throw new UnreadablePayloadException(id, index, (left == 1 ? "1 byte" : left + " bytes")
                    + " left over after decoding", null);
        }
        return new Decoded(registration, payload);
    }

    /**
     * The index byte of a packet, read without moving its reader index.
     *
     * @param data the packet's bytes
     * @return the index, 0 to 255, or -1 when the packet is empty
     */
    public static int peekIndex(ByteBuf data) {
        Objects.requireNonNull(data, "data");
        return data.isReadable() ? data.getUnsignedByte(data.readerIndex()) : -1;
    }

    /**
     * Whether a received packet waits for the client's main thread before it is decoded and handled: true only for a
     * packet received on the client while the client has no local player or no registry access yet, which happens
     * to a payload the server sends while the player is joining.
     *
     * @param arriving the direction the packet arrived in: {@link PacketFlow#CLIENTBOUND} on the client
     * @param localPlayerPresent whether the client has its local player
     * @param registryAccessPresent whether there is registry access to decode with
     * @return true to queue the packet's bytes on the client's main thread; false to decode it at once
     */
    public static boolean defersToClientMain(PacketFlow arriving, boolean localPlayerPresent,
            boolean registryAccessPresent) {
        Objects.requireNonNull(arriving, "arriving");
        return arriving == PacketFlow.CLIENTBOUND && !(localPlayerPresent && registryAccessPresent);
    }

    @SuppressWarnings("unchecked")
    private static <T extends CustomPacketPayload> void encodeBody(PayloadRegistration<T> registration,
            CustomPacketPayload payload, RegistryFriendlyByteBuf buf) {
        // The cast is checked by the codec's own use of the payload: a payload of another class throws there.
        StreamCodec<? super RegistryFriendlyByteBuf, T> codec = registration.codec();
        codec.encode(buf, (T) payload);
    }

    /**
     * A decoded packet.
     *
     * @param registration the payload's registration
     * @param payload the payload
     */
    public record Decoded(PayloadRegistration<?> registration, CustomPacketPayload payload) {}

    /** A received packet that cannot be read. Its message is the reason. */
    public static final class UnreadablePayloadException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        @Nullable
        private final transient ResourceLocation id;
        /** The index read from the packet, or -1 when it is empty. */
        private final int index;
        /** Why the packet cannot be read. */
        private final String reason;

        UnreadablePayloadException(@Nullable ResourceLocation id, int index, String reason,
                @Nullable Throwable cause) {
            super(reason, cause);
            this.id = id;
            this.index = index;
            this.reason = reason;
        }

        /**
         * The payload id.
         *
         * @return the id, or null when the index names no payload
         */
        @Nullable
        public ResourceLocation id() {
            return id;
        }

        /**
         * The index read from the packet.
         *
         * @return the index, or -1 when the packet is empty
         */
        public int index() {
            return index;
        }

        /**
         * Why the packet cannot be read.
         *
         * @return the reason
         */
        public String reason() {
            return reason;
        }
    }
}
