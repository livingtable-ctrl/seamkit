package io.github.livingtablectrl.seamkit.fabric;

import io.github.livingtablectrl.seamkit.platform.RunningServer;
import java.util.function.Predicate;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Registers nothing and logs nothing. It only tracks the running server, which holds state and has no visible
 * effect, so {@code currentRegistryAccess()} works. The one thing it does on purpose is refuse to run under
 * Sinytra Connector.
 */
public final class SeamKitFabric implements ModInitializer {
    /** The text the Fabric build stops with under Sinytra Connector. */
    static final String CONNECTOR_REFUSAL = "seamkit-fabric is running under Sinytra Connector next to Forge; "
            + "install only the Forge build of Seam Kit (seamkit-forge).";

    @Override
    public void onInitialize() {
        refuseUnderConnector(FabricLoader.getInstance()::isModLoaded);
        ServerLifecycleEvents.SERVER_STARTING.register(RunningServer::set);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> RunningServer.clearIf(server));
    }

    /**
     * Throws when Sinytra Connector is loaded. Connector's Forge mod id is {@code connectormod} (the id in its
     * jar's {@code META-INF/mods.toml}); {@code connector} is checked too.
     *
     * @param isModLoaded answers whether a mod id is loaded
     * @throws IllegalStateException with {@link #CONNECTOR_REFUSAL} when either id is loaded
     */
    static void refuseUnderConnector(Predicate<String> isModLoaded) {
        if (isModLoaded.test("connectormod") || isModLoaded.test("connector")) {
            throw new IllegalStateException(CONNECTOR_REFUSAL);
        }
    }
}
