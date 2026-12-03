package io.github.livingtablectrl.seamkit.network;

import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import net.minecraft.network.protocol.PacketFlow;

/**
 * Registers the play payloads of one namespace. Mirrors NeoForge 21.1's {@code PayloadRegistrar}; get one from
 * {@link Payloads#registrar}. Instances are immutable: {@link #executesOn} and {@link #optional} return a new
 * registrar for the same namespace, and every registrar of a namespace shares its payloads.
 *
 * <p>Each register method checks, in this order, and changes nothing when a check fails: null arguments
 * ({@link NullPointerException}); registration already frozen ({@link IllegalStateException}); an id outside the
 * registrar's namespace ({@link IllegalArgumentException}); an id already registered ({@link IllegalStateException});
 * a 257th payload in the namespace ({@link IllegalStateException}, because Forge's channel discriminator is one byte).
 *
 * <p>There are no configuration-phase methods ({@code configurationToClient} and the like): 1.20.1 has no
 * configuration phase. The {@code commonTo*} methods register play payloads.
 */
public final class PayloadRegistrar {
    private final String namespace;
    private final HandlerThread thread;
    private final boolean optional;

    PayloadRegistrar(String namespace, HandlerThread thread, boolean optional) {
        this.namespace = namespace;
        this.thread = thread;
        this.optional = optional;
    }

    /**
     * Registers a payload the client sends to the server.
     *
     * @param type the payload type; its id must be in this registrar's namespace
     * @param codec the payload codec
     * @param handler handles the payload on the server
     * @param <T> the payload type
     * @return this registrar
     */
    public <T extends CustomPacketPayload> PayloadRegistrar playToServer(
            CustomPacketPayload.Type<T> type,
            StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
            IPayloadHandler<T> handler) {
        return register(type, codec, handler, EnumSet.of(PacketFlow.SERVERBOUND));
    }

    /**
     * Registers a payload the server sends to the client.
     *
     * @param type the payload type; its id must be in this registrar's namespace
     * @param codec the payload codec
     * @param handler handles the payload on the client
     * @param <T> the payload type
     * @return this registrar
     */
    public <T extends CustomPacketPayload> PayloadRegistrar playToClient(
            CustomPacketPayload.Type<T> type,
            StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
            IPayloadHandler<T> handler) {
        return register(type, codec, handler, EnumSet.of(PacketFlow.CLIENTBOUND));
    }

    /**
     * Registers a payload sent both ways. To handle each side differently, pass a {@link DirectionalPayloadHandler}.
     *
     * @param type the payload type; its id must be in this registrar's namespace
     * @param codec the payload codec
     * @param handler handles the payload on whichever side receives it
     * @param <T> the payload type
     * @return this registrar
     */
    public <T extends CustomPacketPayload> PayloadRegistrar playBidirectional(
            CustomPacketPayload.Type<T> type,
            StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
            IPayloadHandler<T> handler) {
        return register(type, codec, handler, EnumSet.of(PacketFlow.SERVERBOUND, PacketFlow.CLIENTBOUND));
    }

    /**
     * The same as {@link #playToServer}: 1.20.1 has no configuration phase, so a "common" payload is a play
     * payload. Kept so 1.21 code that registers a common serverbound payload compiles unchanged.
     *
     * @param type the payload type; its id must be in this registrar's namespace
     * @param codec the payload codec
     * @param handler handles the payload
     * @param <T> the payload type
     * @return this registrar
     */
    public <T extends CustomPacketPayload> PayloadRegistrar commonToServer(
            CustomPacketPayload.Type<T> type,
            StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
            IPayloadHandler<T> handler) {
        return playToServer(type, codec, handler);
    }

    /**
     * The same as {@link #playToClient}: 1.20.1 has no configuration phase, so a "common" payload is a play
     * payload. Kept so 1.21 code that registers a common clientbound payload compiles unchanged.
     *
     * @param type the payload type; its id must be in this registrar's namespace
     * @param codec the payload codec
     * @param handler handles the payload
     * @param <T> the payload type
     * @return this registrar
     */
    public <T extends CustomPacketPayload> PayloadRegistrar commonToClient(
            CustomPacketPayload.Type<T> type,
            StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
            IPayloadHandler<T> handler) {
        return playToClient(type, codec, handler);
    }

    /**
     * The same as {@link #playBidirectional}: 1.20.1 has no configuration phase, so a "common" payload is a play
     * payload. Kept so 1.21 code that registers a common payload sent both ways compiles unchanged.
     *
     * @param type the payload type; its id must be in this registrar's namespace
     * @param codec the payload codec
     * @param handler handles the payload
     * @param <T> the payload type
     * @return this registrar
     */
    public <T extends CustomPacketPayload> PayloadRegistrar commonBidirectional(
            CustomPacketPayload.Type<T> type,
            StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
            IPayloadHandler<T> handler) {
        return playBidirectional(type, codec, handler);
    }

    /**
     * A registrar for the same namespace whose payloads are handled on the given thread. This registrar is unchanged.
     *
     * @param thread the handler thread
     * @return the new registrar
     */
    public PayloadRegistrar executesOn(HandlerThread thread) {
        return new PayloadRegistrar(namespace, Objects.requireNonNull(thread, "thread"), optional);
    }

    /**
     * A registrar for the same namespace whose payloads are optional. On the Forge backend, a peer without them is not
     * disconnected and they are not sent to a peer that cannot read them. Fabric has no network backend until
     * Task 11 (on Fabric, registration does not freeze and sends throw). This registrar is unchanged.
     *
     * @return the new registrar
     */
    public PayloadRegistrar optional() {
        return new PayloadRegistrar(namespace, thread, true);
    }

    private <T extends CustomPacketPayload> PayloadRegistrar register(CustomPacketPayload.Type<T> type,
            StreamCodec<? super RegistryFriendlyByteBuf, T> codec, IPayloadHandler<T> handler, Set<PacketFlow> flows) {
        // The record rejects null arguments first, before any state is read.
        Payloads.register(namespace, new PayloadRegistration<>(type, codec, handler, flows, thread, optional));
        return this;
    }
}
