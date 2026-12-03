package io.github.livingtablectrl.seamkit.fabric;

import net.fabricmc.api.ClientModInitializer;

/**
 * The physical client's freeze point for payload registration. Fabric Loader runs this after every mod's
 * {@code main} entrypoint, so every mod has registered its payloads by then. With no payloads registered it registers
 * and logs nothing.
 */
public final class SeamKitFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        FabricNetworkBackend.INSTANCE.freeze();
    }
}
