package io.github.livingtablectrl.seamkit.testmod;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;

/** Loader-specific test seams the GameTests need; each loader's test entrypoint binds one. */
public interface LoaderTestHooks {
    /**
     * Makes the kit see these remote versions for a connection. Called before the mock joins. On Forge the kit
     * checks them at join and before every send; on Fabric it does nothing, because Fabric checks versions in the
     * login phase, which mocks skip.
     *
     * @param connection the connection
     * @param versions namespace to the remote's hashed version; a namespace not in the map counts as absent
     */
    void setRemoteVersions(Connection connection, Map<String, String> versions);

    /**
     * Declares the channels a joined mock's client receives on. Called after the mock joined. On Fabric it hands the
     * player's listener a serverbound {@code minecraft:register} payload naming them, as a real client does; on Forge
     * it does nothing.
     *
     * @param player the joined player
     * @param channels the channels its client receives on
     */
    void registerClientChannels(ServerPlayer player, Set<ResourceLocation> channels);

    /**
     * The ids the loader has server play receivers for.
     *
     * @return on Fabric, Fabric's global server play receivers
     * @throws UnsupportedOperationException on Forge, where the kit uses one channel per namespace instead
     */
    Set<ResourceLocation> serverPlayReceivers();

    /**
     * The number of logins the kit holds records for while it waits for their version replies.
     *
     * @return on Fabric, the Fabric backend's count
     * @throws UnsupportedOperationException on Forge, where the kit has no login-phase check; it checks when a
     *     player joins
     */
    int pendingLogins();

    /**
     * Starts the login queries of a login that said hello and was never ticked, the way the loader does on the
     * login's first tick, and returns every wait the listeners handed to the login's synchronizer. Packets the
     * listeners send are not sent: only their channels are recorded.
     *
     * @param server the server
     * @param listener the login's listener
     * @param queried receives the channel of every query the listeners sent, in order
     * @return on Fabric, the futures handed to {@code ServerLoginConnectionEvents.QUERY_START}'s synchronizer
     * @throws UnsupportedOperationException on Forge, where the kit has no login-phase check; it checks when a
     *     player joins
     */
    List<Future<?>> startLoginQueries(MinecraftServer server, ServerLoginPacketListenerImpl listener,
            List<ResourceLocation> queried);
}
