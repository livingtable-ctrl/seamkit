package io.github.livingtablectrl.seamkit.platform;

import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import io.github.livingtablectrl.seamkit.network.PayloadLimits;
import io.github.livingtablectrl.seamkit.network.PayloadRegistration;
import io.github.livingtablectrl.seamkit.network.Payloads;
import java.util.Collection;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * The loader's side of Seam Kit networking: channels, sending and the "can send" check. Internal: each loader module
 * implements it behind {@link SeamPlatform#network()} (Forge does; Fabric returns {@link UnavailableNetworkBackend}
 * until Task 11); not a stable API for other mods.
 *
 * <p>Contract every backend must keep:
 * <ul>
 *   <li>At its freeze point (before any remote connection can join) it calls {@link Payloads#freeze} once, which
 *       hands it each namespace through {@link #registerNamespace}. It creates channels only for those namespaces,
 *       so nothing exists when no mod registered payloads.</li>
 *   <li>The send methods do, per player, the "can send" check: a payload whose registration is optional is skipped
 *       for a peer without that channel, and is never sent to a peer that cannot read it.</li>
 *   <li>They encode the payload with its registered codec and check the size with {@link PayloadLimits#check}
 *       before anything is sent.</li>
 *   <li>Each send call sends that one payload as its own packet to each player; payloads are never bundled.</li>
 *   <li>{@link #isFrozen()} must not wait on a lock the backend holds while it calls {@link Payloads#freeze}: it is
 *       read by threads registering payloads.</li>
 * </ul>
 */
public interface NetworkBackend {
    /**
     * Creates the channel of one namespace. Called by {@link Payloads#freeze}, once per namespace that has payloads,
     * in namespace order. It runs while {@code Payloads}' lock is held, so it must not wait on a lock that another
     * thread may hold while calling into {@code Payloads} (registering a payload, for example).
     *
     * @param namespace the namespace, also the channel's namespace
     * @param hashedVersion the channel version, from {@code ProtocolHash.versionFor}
     * @param sortedById the namespace's registrations sorted by id; unmodifiable
     */
    void registerNamespace(String namespace, String hashedVersion, List<PayloadRegistration<?>> sortedById);

    /**
     * Whether the backend has reached its freeze point, after which no payload can be registered.
     *
     * @return true once registration is closed
     */
    boolean isFrozen();

    /**
     * Sends a payload from the client to the server.
     *
     * @param payload a payload registered for serverbound sending
     */
    void sendToServer(CustomPacketPayload payload);

    /**
     * Sends a payload from the server to one player.
     *
     * @param player the player
     * @param payload a payload registered for clientbound sending
     */
    void sendToPlayer(ServerPlayer player, CustomPacketPayload payload);

    /**
     * Sends a payload from the server to several players. By default it calls {@link #sendToPlayer} for each, in
     * iteration order.
     *
     * @param players the players
     * @param payload a payload registered for clientbound sending
     */
    default void sendToPlayers(Collection<ServerPlayer> players, CustomPacketPayload payload) {
        for (ServerPlayer player : players) {
            sendToPlayer(player, payload);
        }
    }

    /**
     * The players whose clients currently track an entity, never the entity itself. Vanilla 1.20.1 keeps this set
     * private, so each loader supplies it from its own API.
     *
     * @param entity a server-side entity
     * @return the tracking players
     */
    Collection<ServerPlayer> playersTracking(Entity entity);
}
