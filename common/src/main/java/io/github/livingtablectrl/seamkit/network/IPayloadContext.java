package io.github.livingtablectrl.seamkit.network;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.world.entity.player.Player;

/**
 * What a payload handler knows about the payload it is handling. Mirrors part of NeoForge 21.1's
 * {@code IPayloadContext}: only the members listed here exist on 1.20.1 (see {@code NOTES/api-differences.md}).
 * The Forge backend implements it; Fabric does not yet, as it has no network backend until Task 11.
 */
public interface IPayloadContext {
    /**
     * The player on the receiving side when the handler was called: the sender on the server, or the local player
     * on the client; for a handler on the main thread, the current player. Never null in a handler.
     *
     * @return the player
     */
    Player player();

    /**
     * Runs a task on the main thread of the receiving side, after the current one if already on it.
     *
     * @param task the task
     * @return a future completed when the task has run, or completed exceptionally if it threw
     */
    CompletableFuture<Void> enqueueWork(Runnable task);

    /**
     * Runs a task that computes a value on the main thread of the receiving side.
     *
     * @param task the task
     * @param <T> the value type
     * @return a future completed with the task's value, or completed exceptionally if it threw
     */
    <T> CompletableFuture<T> enqueueWork(Supplier<T> task);

    /**
     * The direction the payload travelled: {@link PacketFlow#SERVERBOUND} means it was received on the server,
     * {@link PacketFlow#CLIENTBOUND} that it was received on the client.
     *
     * @return the direction
     */
    PacketFlow flow();

    /**
     * Disconnects the connection the payload came on, showing the reason to the player.
     *
     * @param reason the reason
     */
    void disconnect(Component reason);

    /**
     * Sends a payload back the way this one came: to the sending player from the server, or to the server from the
     * client.
     *
     * @param payload the payload; it must be registered for that direction
     */
    void reply(CustomPacketPayload payload);
}
