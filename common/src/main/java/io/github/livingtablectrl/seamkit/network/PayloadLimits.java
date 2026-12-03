package io.github.livingtablectrl.seamkit.network;

import java.util.Objects;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;

/**
 * The size limits of a custom payload on 1.20.1, the same as vanilla's custom payload packets. The Forge backend
 * checks every payload with {@link #check} before sending it, so an oversized payload fails at the sender with a
 * clear error instead of a disconnect at the receiver. Fabric has no network backend until Task 11 (sends there
 * throw).
 */
public final class PayloadLimits {
    /** The largest payload, in bytes, a server may send to a client. */
    public static final int CLIENTBOUND_MAX = 1048576;
    /** The largest payload, in bytes, a client may send to a server. */
    public static final int SERVERBOUND_MAX = 32767;

    private PayloadLimits() {}

    /**
     * Checks that an encoded payload fits the limit for its direction.
     *
     * @param id the payload id, for the message
     * @param encodedBytes the size of the encoded payload
     * @param flow the direction it is sent in
     * @param loaderOverhead the bytes the loader adds inside the same limit (such as a discriminator)
     * @throws IllegalArgumentException if {@code encodedBytes + loaderOverhead} is over the limit, or either is
     *     negative
     * @throws NullPointerException if {@code id} or {@code flow} is null
     */
    public static void check(ResourceLocation id, int encodedBytes, PacketFlow flow, int loaderOverhead) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(flow, "flow");
        if (encodedBytes < 0) {
            throw new IllegalArgumentException("Payload " + id + " has a negative size: " + encodedBytes);
        }
        if (loaderOverhead < 0) {
            throw new IllegalArgumentException("Payload " + id + " has a negative loader overhead: " + loaderOverhead);
        }
        long total = (long) encodedBytes + loaderOverhead;
        int limit = flow == PacketFlow.CLIENTBOUND ? CLIENTBOUND_MAX : SERVERBOUND_MAX;
        if (total > limit) {
            throw new IllegalArgumentException("Payload " + id + " is " + total + " bytes; the 1.20.1 "
                    + directionName(flow) + " limit is " + limit);
        }
    }

    /**
     * The lowercase name of a direction, for messages.
     *
     * @param flow the direction
     * @return {@code "clientbound"} or {@code "serverbound"}
     */
    static String directionName(PacketFlow flow) {
        return flow == PacketFlow.CLIENTBOUND ? "clientbound" : "serverbound";
    }
}
