package io.github.livingtablectrl.seamkit.forge;

import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.common.MinecraftForge;

/**
 * The client-only parts of the Forge network backend. Every member touches client classes, so this class is only
 * used on a physical client ({@code FMLEnvironment.dist} is {@code CLIENT}); the dedicated server never loads it.
 */
final class ForgeClientNetwork {
    private ForgeClientNetwork() {}

    /**
     * Attaches the client side of the join check: on {@link ClientPlayerNetworkEvent.LoggingIn} the backend checks
     * the server's channel versions, and on a failure the connection is closed with the message.
     *
     * @param backend the backend that holds the channels
     */
    static void attachJoinCheck(ForgeNetworkBackend backend) {
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn event) -> {
            Connection connection = event.getConnection();
            backend.clientJoinFailure(connection)
                    .ifPresent(message -> connection.disconnect(Component.literal(message)));
        });
    }

    /**
     * The local player.
     *
     * @return the client's player, or null when the client has none
     */
    @Nullable
    static Player localPlayer() {
        return Minecraft.getInstance().player;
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
     * The connection to the server.
     *
     * @return the connection, or null when the client is not connected
     */
    @Nullable
    static Connection serverConnection() {
        ClientPacketListener listener = Minecraft.getInstance().getConnection();
        return listener == null ? null : listener.getConnection();
    }
}
