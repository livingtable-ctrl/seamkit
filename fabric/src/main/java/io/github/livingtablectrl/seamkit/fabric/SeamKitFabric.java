package io.github.livingtablectrl.seamkit.fabric;

import io.github.livingtablectrl.seamkit.platform.RunningServer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Registers nothing and logs nothing. It only tracks the running server, which holds state and has no visible
 * effect, so {@code currentRegistryAccess()} works. The one thing it does on purpose is refuse to run under
 * Sinytra Connector.
 */
public final class SeamKitFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        if (FabricLoader.getInstance().isModLoaded("connector")) {
            throw new IllegalStateException("seamkit-fabric is running under Sinytra Connector next to Forge; "
                    + "install only the Forge build of Seam Kit (seamkit-forge).");
        }
        ServerLifecycleEvents.SERVER_STARTING.register(RunningServer::set);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> RunningServer.clearIf(server));
    }
}
