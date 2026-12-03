package io.github.livingtablectrl.seamkit.network;

import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.compat.Ids;
import io.github.livingtablectrl.seamkit.platform.NetworkBackend;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/** Shared payloads and a recording {@link NetworkBackend} for the network unit tests. */
final class NetworkTestSupport {
    private NetworkTestSupport() {}

    /** A payload whose type is chosen per instance, so tests can make payloads for any id. */
    record Sample(CustomPacketPayload.Type<Sample> type) implements CustomPacketPayload {}

    /** Ignores every payload. */
    static final IPayloadHandler<Sample> NOOP = (payload, context) -> {};

    static CustomPacketPayload.Type<Sample> type(String namespace, String path) {
        return new CustomPacketPayload.Type<>(Ids.of(namespace, path));
    }

    static Sample sample(String namespace, String path) {
        return new Sample(type(namespace, path));
    }

    /** A codec that writes nothing and decodes to a sample of the given type. */
    static StreamCodec<ByteBuf, Sample> codec(CustomPacketPayload.Type<Sample> type) {
        return StreamCodec.unit(new Sample(type));
    }

    /** One {@link NetworkBackend#registerNamespace} call. */
    record Delivered(String namespace, String hashedVersion, List<PayloadRegistration<?>> registrations) {}

    /** Records every call; {@link #frozen} is what {@link #isFrozen()} reports. */
    static final class RecordingBackend implements NetworkBackend {
        volatile boolean frozen;
        final List<Delivered> delivered = new CopyOnWriteArrayList<>();
        final List<CustomPacketPayload> toServer = new CopyOnWriteArrayList<>();
        final List<Map.Entry<ServerPlayer, CustomPacketPayload>> toPlayers = new CopyOnWriteArrayList<>();
        /** One entry per {@link #sendToPlayers} call: a copy of the recipients, in order, and the payload. */
        final List<Map.Entry<List<Object>, CustomPacketPayload>> groupSends = new CopyOnWriteArrayList<>();
        final List<Entity> trackingQueries = new CopyOnWriteArrayList<>();

        @Override
        public void registerNamespace(String namespace, String hashedVersion,
                List<PayloadRegistration<?>> sortedById) {
            delivered.add(new Delivered(namespace, hashedVersion, sortedById));
        }

        @Override
        public boolean isFrozen() {
            return frozen;
        }

        @Override
        public void sendToServer(CustomPacketPayload payload) {
            toServer.add(payload);
        }

        @Override
        public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
            toPlayers.add(Map.entry(player, payload));
        }

        /**
         * Records a copy of the recipients; fails on an empty call, because the distributor must not call the
         * backend when there is no recipient.
         */
        @Override
        public void sendToPlayers(Collection<ServerPlayer> players, CustomPacketPayload payload) {
            if (players.isEmpty()) {
                throw new IllegalStateException("sendToPlayers called with no players for " + payload);
            }
            groupSends.add(Map.entry(new ArrayList<Object>(players), payload));
        }

        @Override
        public Collection<ServerPlayer> playersTracking(Entity entity) {
            trackingQueries.add(entity);
            return new ArrayList<>();
        }
    }
}
