package io.github.livingtablectrl.seamkit.testmod.fabric;

import io.github.livingtablectrl.seamkit.testmod.SeamTestModClient;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;

/**
 * The Fabric test mod's {@code client} entrypoint. Fabric runs it only on a physical client, so the dedicated GameTest
 * servers never load it.
 */
public final class SeamTestModFabricClient implements ClientModInitializer {
    /** Creates the entrypoint; Fabric Loader calls this. */
    public SeamTestModFabricClient() {}

    /**
     * Registers the client hooks:
     * <ul>
     *   <li>the join pings: on {@link ClientPlayConnectionEvents#JOIN}, which Fabric API fires on the client's main
     *       thread when the client has handled the server's login packet ({@link SeamTestModClient#joined});
     *   <li>the disconnect line: after the init of a {@code DisconnectedScreen}
     *       ({@link SeamTestModClient#disconnectScreenShown});
     *   <li>the quit countdown, at the end of every client tick ({@link SeamTestModClient#clientTick}).
     * </ul>
     */
    @Override
    public void onInitializeClient() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> SeamTestModClient.joined());
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (SeamTestModClient.isDisconnectScreen(screen)) {
                SeamTestModClient.disconnectScreenShown(screen, SeamTestModClient.DISCONNECTED_SCREEN);
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> SeamTestModClient.clientTick());
    }
}
