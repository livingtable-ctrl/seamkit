package io.github.livingtablectrl.seamkit.testmod.forge;

import io.github.livingtablectrl.seamkit.testmod.SeamTestModClient;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.gui.ModMismatchDisconnectedScreen;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

/**
 * The client-only part of the Forge test mod. {@link SeamTestModForge} calls it only when {@code FMLEnvironment.dist}
 * is {@code CLIENT}, so the dedicated GameTest servers never load it.
 */
public final class SeamTestModForgeClient {
    /** The {@code screen=} label of Forge's {@link ModMismatchDisconnectedScreen}: a fixed name, never the class's. */
    private static final String MOD_MISMATCH_SCREEN = "ModMismatchDisconnectedScreen";

    private SeamTestModForgeClient() {}

    /**
     * Registers the client hooks:
     * <ul>
     *   <li>the join pings: on {@link ClientPlayerNetworkEvent.LoggingIn}, which Forge posts on the client's main
     *       thread while the client handles the server's login packet ({@link SeamTestModClient#joined});
     *   <li>the disconnect line: after the init of a {@code DisconnectedScreen} or of Forge's
     *       {@link ModMismatchDisconnectedScreen}, which is not one ({@link SeamTestModClient#disconnectScreenShown});
     *   <li>the quit countdown, at the end of every client tick ({@link SeamTestModClient#clientTick}).
     * </ul>
     */
    public static void init() {
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn event) -> SeamTestModClient.joined());
        MinecraftForge.EVENT_BUS.addListener((ScreenEvent.Init.Post event) -> {
            Screen screen = event.getScreen();
            if (SeamTestModClient.isDisconnectScreen(screen)) {
                SeamTestModClient.disconnectScreenShown(screen, SeamTestModClient.DISCONNECTED_SCREEN);
            } else if (screen instanceof ModMismatchDisconnectedScreen) {
                SeamTestModClient.disconnectScreenShown(screen, MOD_MISMATCH_SCREEN);
            }
        });
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END) {
                SeamTestModClient.clientTick();
            }
        });
    }
}
