package io.github.livingtablectrl.seamkit.fabric;

import io.github.livingtablectrl.seamkit.SeamKit;
import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import io.github.livingtablectrl.seamkit.network.HandlerThread;
import io.github.livingtablectrl.seamkit.network.JoinCheck;
import io.github.livingtablectrl.seamkit.network.NetworkMessages;
import io.github.livingtablectrl.seamkit.network.PayloadWire;
import io.github.livingtablectrl.seamkit.platform.Services;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.world.entity.player.Player;

/**
 * The client-only parts of the Fabric network backend. Every member touches client classes, so this class is only
 * used on a physical client (Fabric's environment type is {@code CLIENT}); the dedicated server never loads it.
 *
 * <p>It keeps one record of the server's versions, per namespace, as the server's login queries gave them: a client
 * has one connection at a time, and the record is cleared when a new login starts.
 */
final class FabricClientNetwork {
    /** The current server's version of each namespace it sent a query for. */
    private static final Map<String, String> SERVER_VERSIONS = new ConcurrentHashMap<>();

    private FabricClientNetwork() {}

    /**
     * Registers the client play receiver of one payload, on its id.
     *
     * @param target the payload
     * @return false if another receiver is already registered on the id
     */
    static boolean registerPlayReceiver(FabricNetworkBackend.Target target) {
        return ClientPlayNetworking.registerGlobalReceiver(target.id(),
                (client, listener, buf, sender) -> receive(target, listener.getConnection(), buf));
    }

    /**
     * Registers the client's login receiver of one namespace: it stores the server's version from the query, and
     * answers with the client's own.
     *
     * @param namespace the namespace
     * @return false if another receiver is already registered on the namespace's channel
     */
    static boolean registerLoginReceiver(FabricNetworkBackend.Namespace namespace) {
        return ClientLoginNetworking.registerGlobalReceiver(namespace.channel(), (client, handler, buf, listeners) -> {
            SERVER_VERSIONS.put(namespace.namespace(), VersionHandshake.read(buf));
            return CompletableFuture.completedFuture(VersionHandshake.write(namespace.version()));
        });
    }

    /**
     * Attaches the client's listeners: a new login clears the record of the server's versions, and on joining the
     * server the client runs {@link JoinCheck} against that record, closing the connection with its text on a failure.
     * A server without the kit, or without a namespace, sent no query for it, so that namespace counts as absent.
     *
     * @param backend the backend that holds the namespaces
     */
    static void attachListeners(FabricNetworkBackend backend) {
        ClientLoginConnectionEvents.INIT.register((handler, client) -> SERVER_VERSIONS.clear());
        ClientPlayConnectionEvents.JOIN.register((listener, sender, client) -> {
            String failure = JoinCheck.firstFailure(backend.localChannels(), SERVER_VERSIONS::get,
                    JoinCheck.Side.CLIENT);
            if (failure != null) {
                listener.getConnection().disconnect(Component.literal(failure));
            }
        });
    }

    /**
     * Sends encoded bytes to the server, if the server has the payload's namespace at the same version.
     *
     * @param target the payload
     * @param bytes its encoded body
     * @throws IllegalStateException if the client is not connected to a server
     */
    static void sendToServer(FabricNetworkBackend.Target target, ByteBuf bytes) {
        ClientPacketListener listener = Minecraft.getInstance().getConnection();
        if (listener == null) {
            throw new IllegalStateException("Cannot send payload " + target.id() + ": not connected to a server");
        }
        String namespace = target.namespace().namespace();
        if (!target.namespace().version().equals(SERVER_VERSIONS.get(namespace))) {
            FabricNetworkBackend.skipped(target, "the server");
            return;
        }
        listener.send(ClientPlayNetworking.createC2SPacket(target.id(), new FriendlyByteBuf(bytes)));
    }

    /**
     * Queues a task on the client's main thread, behind the tasks already queued; never runs it inline.
     *
     * @param task the task
     */
    static void queueOnMain(Runnable task) {
        Minecraft.getInstance().tell(task);
    }

    /**
     * Handles one payload received on the client, on the network thread that received it.
     *
     * <p>When the client has its local player and its registries, the payload is decoded at once. A
     * {@link HandlerThread#NETWORK} handler then runs right there; a {@link HandlerThread#MAIN} handler is queued on
     * the main thread and runs with the local player as it is then, unless the connection has closed or the client
     * has no local player by then.
     *
     * <p>A payload the server sent while the player was joining can arrive before the client has handled the login
     * (no local player or no registry access yet). Its bytes are copied, because Fabric releases its buffer once this
     * method returns, and queued on the main thread behind the login, where they are decoded and handled, NETWORK
     * handlers included.
     */
    private static void receive(FabricNetworkBackend.Target target, Connection connection, FriendlyByteBuf buf) {
        Player player = Minecraft.getInstance().player;
        Optional<RegistryAccess> access = Services.PLATFORM.currentRegistryAccess();
        if (PayloadWire.defersToClientMain(PacketFlow.CLIENTBOUND, player != null, access.isPresent())) {
            ByteBuf copy = Unpooled.copiedBuffer(buf);
            queueOnMain(() -> receiveDeferred(target, copy, connection));
            return;
        }
        CustomPacketPayload payload =
                FabricNetworkBackend.decodeOrDisconnect(target, buf, access.get(), connection::disconnect);
        if (payload == null) {
            return;
        }
        if (target.registration().thread() == HandlerThread.NETWORK) {
            FabricNetworkBackend.handle(target, payload, FabricPayloadContext.client(player, connection));
            return;
        }
        queueOnMain(() -> {
            if (!connection.isConnected()) {
                FabricNetworkBackend.closed(target);
                return;
            }
            Player current = Minecraft.getInstance().player;
            if (current == null) {
                noLocalPlayer(target);
                return;
            }
            FabricNetworkBackend.handle(target, payload, FabricPayloadContext.client(current, connection));
        });
    }

    /**
     * The main thread's part of a deferred payload: decodes the copied bytes and runs the handler right here,
     * whatever its {@link HandlerThread}, with the current local player. If the connection has closed it decodes
     * nothing and runs no handler. With still no local player or no registry access it disconnects and runs no
     * handler. The copy is released when this task runs, on every path; a task dropped on disconnect leaves its
     * unpooled heap copy to the garbage collector.
     */
    private static void receiveDeferred(FabricNetworkBackend.Target target, ByteBuf copy, Connection connection) {
        try {
            if (!connection.isConnected()) {
                FabricNetworkBackend.closed(target);
                return;
            }
            Player player = Minecraft.getInstance().player;
            Optional<RegistryAccess> access = Services.PLATFORM.currentRegistryAccess();
            if (player == null || access.isEmpty()) {
                connection.disconnect(Component.literal(NetworkMessages.unreadablePayload(target.id(),
                        NetworkMessages.arrivedBeforeReadyReason(PacketFlow.CLIENTBOUND))));
                return;
            }
            CustomPacketPayload payload =
                    FabricNetworkBackend.decodeOrDisconnect(target, copy, access.get(), connection::disconnect);
            if (payload != null) {
                FabricNetworkBackend.handle(target, payload, FabricPayloadContext.client(player, connection));
            }
        } finally {
            copy.release();
        }
    }

    private static void noLocalPlayer(FabricNetworkBackend.Target target) {
        if (FabricNetworkBackend.DEBUG) {
            SeamKit.LOGGER.debug("Not running the handler of payload {}: the client has no local player",
                    target.id());
        }
    }
}
