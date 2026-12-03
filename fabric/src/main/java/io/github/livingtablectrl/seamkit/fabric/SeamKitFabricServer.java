package io.github.livingtablectrl.seamkit.fabric;

import net.fabricmc.api.DedicatedServerModInitializer;

/**
 * The dedicated server's freeze point for payload registration. Fabric Loader runs this after every mod's
 * {@code main} entrypoint, so every mod has registered its payloads by then. With no payloads registered it registers
 * and logs nothing.
 */
public final class SeamKitFabricServer implements DedicatedServerModInitializer {
    @Override
    public void onInitializeServer() {
        FabricNetworkBackend.INSTANCE.freeze();
    }
}
