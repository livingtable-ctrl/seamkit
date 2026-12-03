package io.github.livingtablectrl.seamkit.testmod.forge;

import io.github.livingtablectrl.seamkit.forge.ForgeNetworkBackend;
import io.github.livingtablectrl.seamkit.testmod.LoaderTestHooks;
import java.util.Map;
import net.minecraft.network.Connection;

/** The Forge test seams: remote channel versions go through the backend's test override. */
final class ForgeLoaderTestHooks implements LoaderTestHooks {
    @Override
    public void setRemoteVersions(Connection connection, Map<String, String> versions) {
        ForgeNetworkBackend.overrideRemoteVersionsForTest(connection, versions);
    }
}
