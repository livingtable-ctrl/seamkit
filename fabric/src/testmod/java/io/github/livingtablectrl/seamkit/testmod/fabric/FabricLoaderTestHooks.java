package io.github.livingtablectrl.seamkit.testmod.fabric;

import io.github.livingtablectrl.seamkit.compat.Ids;
import io.github.livingtablectrl.seamkit.fabric.FabricNetworkBackend;
import io.github.livingtablectrl.seamkit.testmod.LoaderTestHooks;
import io.netty.buffer.Unpooled;
import io.netty.util.concurrent.GenericFutureListener;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;
import javax.annotation.Nullable;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.api.networking.v1.ServerLoginConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.login.ClientboundCustomQueryPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;

/**
 * The Fabric test seams. A mock becomes a peer the way a real client does: by registering the channels it receives
 * on. Fabric checks versions in the login phase, which mocks skip, so there are no remote versions to set.
 */
final class FabricLoaderTestHooks implements LoaderTestHooks {
    /** The channel a client registers its receivable channels on. */
    private static final ResourceLocation REGISTER = Ids.of("minecraft", "register");

    /** Does nothing: mocks skip the login phase, where Fabric checks versions. */
    @Override
    public void setRemoteVersions(Connection connection, Map<String, String> versions) {}

    /**
     * Hands the player's listener a {@code minecraft:register} payload: the channel ids as ASCII, separated by a zero
     * byte. Fabric applies it on the server thread, at once when called there.
     */
    @Override
    public void registerClientChannels(ServerPlayer player, Set<ResourceLocation> channels) {
        if (channels.isEmpty()) {
            return;
        }
        FriendlyByteBuf data = new FriendlyByteBuf(Unpooled.buffer());
        boolean first = true;
        for (ResourceLocation channel : channels) {
            if (!first) {
                data.writeByte(0);
            }
            first = false;
            data.writeBytes(channel.toString().getBytes(StandardCharsets.US_ASCII));
        }
        player.connection.handleCustomPayload(new ServerboundCustomPayloadPacket(REGISTER, data));
    }

    @Override
    public Set<ResourceLocation> serverPlayReceivers() {
        return ServerPlayNetworking.getGlobalReceivers();
    }

    @Override
    public int pendingLogins() {
        return FabricNetworkBackend.INSTANCE.debugPendingLogins();
    }

    /**
     * Runs every {@code ServerLoginConnectionEvents.QUERY_START} listener on the login, as Fabric does on the login's
     * first tick, with a sender that records each query's channel instead of sending it, and a synchronizer that
     * collects the waits.
     */
    @Override
    public List<Future<?>> startLoginQueries(MinecraftServer server, ServerLoginPacketListenerImpl listener,
            List<ResourceLocation> queried) {
        List<Future<?>> waits = new ArrayList<>();
        ServerLoginConnectionEvents.QUERY_START.invoker().onLoginStart(listener, server, new RecordingSender(queried),
                waits::add);
        return waits;
    }

    /** Fabric has no hook in item stack construction; the unit tests' profile lookup recorder covers Fabric. */
    @Override
    public int countItemStacksBuilt(Runnable action) {
        throw new UnsupportedOperationException("Fabric has no hook that sees item stacks being built");
    }

    /** A login packet sender that records the channel of each query and sends nothing. */
    private static final class RecordingSender implements PacketSender {
        private final List<ResourceLocation> queried;
        private int nextId;

        RecordingSender(List<ResourceLocation> queried) {
            this.queried = queried;
        }

        @Override
        public Packet<?> createPacket(ResourceLocation channel, FriendlyByteBuf buf) {
            return new ClientboundCustomQueryPacket(nextId++, channel, buf);
        }

        @Override
        public void sendPacket(Packet<?> packet) {
            if (packet instanceof ClientboundCustomQueryPacket query) {
                queried.add(query.getIdentifier());
            }
        }

        @Override
        public void sendPacket(Packet<?> packet,
                @Nullable GenericFutureListener<? extends io.netty.util.concurrent.Future<? super Void>> callback) {
            sendPacket(packet);
        }

        @Override
        public void sendPacket(Packet<?> packet, @Nullable PacketSendListener callback) {
            sendPacket(packet);
        }
    }
}
