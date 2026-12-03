package io.github.livingtablectrl.seamkit.testmod.forge;

import io.github.livingtablectrl.seamkit.testmod.SeamTestModClient;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.common.MinecraftForge;

/**
 * The client-only part of the Forge test mod. {@link SeamTestModForge} calls it only when {@code FMLEnvironment.dist}
 * is {@code CLIENT}, so the dedicated GameTest servers never load it.
 */
public final class SeamTestModForgeClient {
    private SeamTestModForgeClient() {}

    /**
     * Registers the join ping: on {@link ClientPlayerNetworkEvent.LoggingIn}, which Forge posts on the client's main
     * thread while the client handles the server's login packet, the client sends {@code new Ping("ci")} to the
     * server ({@link SeamTestModClient#joined}).
     */
    public static void init() {
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn event) -> SeamTestModClient.joined());
    }
}
