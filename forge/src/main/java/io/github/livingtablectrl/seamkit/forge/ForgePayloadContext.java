package io.github.livingtablectrl.seamkit.forge;

import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import io.github.livingtablectrl.seamkit.network.IPayloadContext;
import io.github.livingtablectrl.seamkit.network.PacketDistributor;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLEnvironment;

/**
 * The Forge {@link IPayloadContext}: what a handler knows about one received payload. Internal: created by
 * {@link ForgeNetworkBackend}; not a stable API for other mods.
 *
 * <p>On the server it wraps the sending player; on the client the local player and the connection to the server.
 * The player is the one when the context was made: on the receiving network thread for a {@code NETWORK} handler,
 * and on the main thread, just before the handler runs, for a {@code MAIN} handler and for a payload deferred to the
 * client main thread.
 * Work handed to {@link #enqueueWork} is always queued on the receiving side's main thread, behind the tasks already
 * there, even when called on that thread (Forge's own {@code NetworkEvent.Context#enqueueWork} runs the task at once
 * when called on the main thread).
 */
public final class ForgePayloadContext implements IPayloadContext {
    private final PacketFlow flow;
    private final Player player;
    /** The sending player on the server; null on the client. */
    @Nullable
    private final ServerPlayer sender;
    private final Connection connection;

    /**
     * Creates a context.
     *
     * @param flow {@link PacketFlow#SERVERBOUND} when the payload was received on the server
     * @param player on the server the sending player, on the client the local player, as it is on the thread that
     *     calls the handler
     * @param connection the connection the payload arrived on
     * @throws NullPointerException if an argument is null
     * @throws IllegalArgumentException if a serverbound context's player is not a {@link ServerPlayer}
     */
    ForgePayloadContext(PacketFlow flow, Player player, Connection connection) {
        this.flow = Objects.requireNonNull(flow, "flow");
        this.player = Objects.requireNonNull(player, "player");
        this.connection = Objects.requireNonNull(connection, "connection");
        if (flow == PacketFlow.SERVERBOUND) {
            if (!(player instanceof ServerPlayer serverPlayer)) {
                throw new IllegalArgumentException("A payload received on the server needs its sending ServerPlayer");
            }
            this.sender = serverPlayer;
        } else {
            this.sender = null;
        }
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
     * On the server through the player's connection listener, which sends the reason to the client first; on the
     * client by closing the connection with the reason.
     */
    @Override
    public void disconnect(Component reason) {
        Objects.requireNonNull(reason, "reason");
        if (sender != null) {
            sender.connection.disconnect(reason);
        } else {
            connection.disconnect(reason);
        }
    }

    /**
     * Through {@link PacketDistributor#sendToPlayer} to the sender on the server, or
     * {@link PacketDistributor#sendToServer} on the client, so the registration and direction checks apply.
     */
    @Override
    public void reply(CustomPacketPayload payload) {
        Objects.requireNonNull(payload, "payload");
        if (sender != null) {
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
    void queueOnMain(Runnable task) {
        if (sender != null) {
            queueOnServer(sender.server, task);
            return;
        }
        if (FMLEnvironment.dist != Dist.CLIENT) {
            throw new IllegalStateException("Seam Kit cannot queue client work for a payload: this is a dedicated "
                    + "server, which has no client main thread");
        }
        ForgeClientNetwork.queueOnMain(task);
    }

    /**
     * Queues a task on the server thread, behind the tasks already queued; never runs it inline.
     *
     * @param server the server
     * @param task the task
     */
    static void queueOnServer(MinecraftServer server, Runnable task) {
        // tell() only adds to the queue; execute() and submit() would run the task at once on the main thread.
        server.tell(new TickTask(server.getTickCount(), task));
    }
}
