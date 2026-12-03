package io.github.livingtablectrl.seamkit.network;

import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import net.minecraft.network.protocol.PacketFlow;

/**
 * One registered payload. Internal: the Forge backend reads these when Seam Kit freezes networking (Fabric has no
 * network backend until Task 11, so on Fabric registration does not freeze); not a stable API for other mods. Mods
 * register payloads through {@link PayloadRegistrar}.
 *
 * @param type the payload type
 * @param codec the payload codec
 * @param handler the handler for received payloads
 * @param flows the directions the payload may travel: never empty, and unmodifiable
 * @param thread the thread the handler runs on
 * @param optional whether the payload is optional; on the Forge backend, a peer without it is not disconnected and
 *     the payload is not sent to that peer
 * @param <T> the payload type
 */
public record PayloadRegistration<T extends CustomPacketPayload>(
        CustomPacketPayload.Type<T> type,
        StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
        IPayloadHandler<T> handler,
        Set<PacketFlow> flows,
        HandlerThread thread,
        boolean optional) {
    /**
     * Creates a registration, storing an unmodifiable copy of {@code flows}.
     *
     * @param type the payload type
     * @param codec the payload codec
     * @param handler the handler for received payloads
     * @param flows the directions the payload may travel
     * @param thread the thread the handler runs on
     * @param optional whether the payload is optional
     * @throws NullPointerException if any argument or any direction is null
     * @throws IllegalArgumentException if {@code flows} is empty
     */
    public PayloadRegistration {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(handler, "handler");
        Objects.requireNonNull(flows, "flows");
        Objects.requireNonNull(thread, "thread");
        if (flows.isEmpty()) {
            throw new IllegalArgumentException("Payload " + type.id() + " has no direction");
        }
        flows = Collections.unmodifiableSet(EnumSet.copyOf(flows));
    }
}
