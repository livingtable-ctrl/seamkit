package io.github.livingtablectrl.seamkit.testmod.forge;

import io.github.livingtablectrl.seamkit.forge.ForgeNetworkBackend;
import io.github.livingtablectrl.seamkit.testmod.LoaderTestHooks;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;

/** The Forge test seams: remote channel versions go through the backend's test override. */
final class ForgeLoaderTestHooks implements LoaderTestHooks {
    private static final String NO_LOGIN_CHECK =
            "the kit has no login-phase check on Forge; it checks when a player joins";

    @Override
    public void setRemoteVersions(Connection connection, Map<String, String> versions) {
        ForgeNetworkBackend.overrideRemoteVersionsForTest(connection, versions);
    }

    /** Does nothing: on Forge the kit reads the remote's channels from the versions set above. */
    @Override
    public void registerClientChannels(ServerPlayer player, Set<ResourceLocation> channels) {}

    /** Forge has no per-payload receivers: the kit registers one channel per namespace. */
    @Override
    public Set<ResourceLocation> serverPlayReceivers() {
        throw new UnsupportedOperationException("Forge has no per-payload server play receivers");
    }

    /** The kit has no login-phase check on Forge; it checks when a player joins. */
    @Override
    public int pendingLogins() {
        throw new UnsupportedOperationException(NO_LOGIN_CHECK);
    }

    /** The kit has no login-phase check on Forge; it checks when a player joins. */
    @Override
    public List<Future<?>> startLoginQueries(MinecraftServer server, ServerLoginPacketListenerImpl listener,
            List<ResourceLocation> queried) {
        throw new UnsupportedOperationException(NO_LOGIN_CHECK);
    }

    /** Counts through the test mod's stack counter item. */
    @Override
    public int countItemStacksBuilt(Runnable action) {
        return StackCountingItem.count(action);
    }
}
