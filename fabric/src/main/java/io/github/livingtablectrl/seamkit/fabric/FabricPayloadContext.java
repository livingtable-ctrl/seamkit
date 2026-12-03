package io.github.livingtablectrl.seamkit.fabric;

import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import io.github.livingtablectrl.seamkit.network.IPayloadContext;
import io.github.livingtablectrl.seamkit.network.PacketDistributor;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.player.Player;

/**
 * The Fabric {@link IPayloadContext}: what a handler knows about one received payload. Internal: created by
 * {@link FabricNetworkBackend}; not a stable API for other mods.
 *
 * <p>On the server it wraps the sending player and its connection listener; on the client the local player and the
 * connection to the server. The player is the one when the context was made: on the receiving network thread for a
 * {@code NETWORK} handler, and on the main thread, just before the handler runs, for a {@code MAIN} handler and for a
 * payload deferred to the client main thread. Work handed to {@link #enqueueWork} is always queued on the receiving
 * side's main thread, behind the tasks already there, even when called on that thread.
 */
public final class FabricPayloadContext implements IPayloadContext {
    private final PacketFlow flow;
    private final Player player;
    /** The server; null on the client. */
    @Nullable
    private final MinecraftServer server;
    /** The sender's connection listener; null on the client. */
    @Nullable
    private final ServerGamePacketListenerImpl listener;
    /** The connection to the server; null on the server. */
    @Nullable
    private final Connection connection;

    private FabricPayloadContext(PacketFlow flow, Player player, @Nullable MinecraftServer server,
            @Nullable ServerGamePacketListenerImpl listener, @Nullable Connection connection) {
        this.flow = flow;
        this.player = Objects.requireNonNull(player, "player");
        this.server = server;
        this.listener = listener;
        this.connection = connection;
    }

    /**
     * A context for a payload received on the server.
     *
     * @param server the server
     * @param player the sending player, as it is on the thread that calls the handler
     * @param listener the sender's connection listener
     * @return the context
     */
    static FabricPayloadContext server(MinecraftServer server, ServerPlayer player,
            ServerGamePacketListenerImpl listener) {
        return new FabricPayloadContext(PacketFlow.SERVERBOUND, player, Objects.requireNonNull(server, "server"),
                Objects.requireNonNull(listener, "listener"), null);
    }

    /**
     * A context for a payload received on the client.
     *
     * @param player the local player, as it is on the thread that calls the handler
     * @param connection the connection to the server
     * @return the context
     */
    static FabricPayloadContext client(Player player, Connection connection) {
        return new FabricPayloadContext(PacketFlow.CLIENTBOUND, player, null, null,
                Objects.requireNonNull(connection, "connection"));
    }

    /**
     * The player when the handler was called: the sender on the server, the local player on the client. For a
     * handler on the main thread it is the current player. Never null.
     */
    @Override
    public Player player() {
        return player;
    }

    @Override
    public CompletableFuture<Void> enqueueWork(Runnable task) {
        Objects.requireNonNull(task, "task");
        return enqueueWork(() -> {
            task.run();
            return null;
        });
    }

    @Override
    public <T> CompletableFuture<T> enqueueWork(Supplier<T> task) {
        Objects.requireNonNull(task, "task");
        CompletableFuture<T> future = new CompletableFuture<>();
        queueOnMain(() -> {
            try {
                future.complete(task.get());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return future;
    }

    @Override
    public PacketFlow flow() {
        return flow;
    }

    /**
     * On the server through the sender's connection listener, which sends the reason to the client first; on the
     * client by closing the connection with the reason.
     */
    @Override
    public void disconnect(Component reason) {
        Objects.requireNonNull(reason, "reason");
        if (listener != null) {
            listener.disconnect(reason);
        } else {
            Objects.requireNonNull(connection, "connection").disconnect(reason);
        }
    }

    /**
     * Through {@link PacketDistributor#sendToPlayer} to the sender on the server, or
     * {@link PacketDistributor#sendToServer} on the client, so the registration and direction checks apply.
     */
    @Override
    public void reply(CustomPacketPayload payload) {
        Objects.requireNonNull(payload, "payload");
        if (player instanceof ServerPlayer sender && flow == PacketFlow.SERVERBOUND) {
            PacketDistributor.sendToPlayer(sender, payload);
        } else {
            PacketDistributor.sendToServer(payload);
        }
    }

    /**
     * Queues a task on the receiving side's main thread, behind the tasks already queued; never runs it inline.
     *
     * @param task the task
     * @throws IllegalStateException if this is a client context on a dedicated server
     */
    private void queueOnMain(Runnable task) {
        if (server != null) {
            FabricNetworkBackend.queueOnServer(server, task);
            return;
        }
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) {
            throw new IllegalStateException("Seam Kit cannot queue client work for a payload: this is a dedicated "
                    + "server, which has no client main thread");
        }
        FabricClientNetwork.queueOnMain(task);
    }
}
