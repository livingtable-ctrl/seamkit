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

    /**
     * Runs the action and counts the calls of {@code isDamageable(ItemStack)} on the test mod's stack counter item
     * ({@link SeamTestMod#STACK_COUNTER_PATH}) made on the calling thread meanwhile. On Forge every {@code ItemStack}
     * constructor that builds a stack from an item or a tag makes that call (only the one behind
     * {@code ItemStack.EMPTY} does not), so a stack of the item being built always counts. Forge 47.1.3 gathers item
     * capabilities lazily, so building a stack fires no {@code AttachCapabilitiesEvent}, and the count does not use it.
     * Building a stack is what runs a mod item's own code on data a client sent.
     *
     * @param action the action, run on the calling thread
     * @return on Forge, the number of those calls: 0 when no stack of the counter item was built and nothing else
     *     asked whether one is damageable, and at least 1 for each stack of it built
     * @throws UnsupportedOperationException on Fabric, which has no such hook (the unit tests' profile lookup
     *     recorder covers Fabric)
     */
    int countItemStacksBuilt(Runnable action);
}
