package io.github.livingtablectrl.seamkit.testmod.fabric;

import io.github.livingtablectrl.seamkit.testmod.SeamTestModClient;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

/**
 * The Fabric test mod's {@code client} entrypoint. Fabric runs it only on a physical client, so the dedicated GameTest
 * servers never load it.
 */
public final class SeamTestModFabricClient implements ClientModInitializer {
    /** Creates the entrypoint; Fabric Loader calls this. */
    public SeamTestModFabricClient() {}

    /**
     * Registers the join ping: on {@link ClientPlayConnectionEvents#JOIN}, which Fabric API fires on the client's
     * main thread when the client has handled the server's login packet, the client sends {@code new Ping("ci")} to
     * the server ({@link SeamTestModClient#joined}).
     */
    @Override
    public void onInitializeClient() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> SeamTestModClient.joined());
    }
}
