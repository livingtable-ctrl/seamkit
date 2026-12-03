package io.github.livingtablectrl.seamkit.platform;

import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import io.github.livingtablectrl.seamkit.network.NetworkMessages;
import io.github.livingtablectrl.seamkit.network.PayloadLimits;
import io.github.livingtablectrl.seamkit.network.PayloadRegistration;
import io.github.livingtablectrl.seamkit.network.Payloads;
import java.util.Collection;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * The loader's side of Seam Kit networking: channels or receivers, sending and the "can send" check. Internal: each
 * loader module implements it behind {@link SeamPlatform#network()} ({@code ForgeNetworkBackend} on Forge,
 * {@code FabricNetworkBackend} on Fabric); not a stable API for other mods.
 *
 * <p>Contract every backend must keep:
 * <ul>
 *   <li>At its freeze point (before any remote connection can join) it calls {@link Payloads#freeze} once, which
 *       hands it each namespace through {@link #registerNamespace}. It registers channels, receivers and listeners
 *       only for those namespaces, so nothing exists when no mod registered payloads.</li>
 *   <li>The send methods do, per peer, the "can send" check: a payload whose registration is optional is skipped
 *       for a peer without that namespace at the same version, and is never sent to a peer that cannot read it.</li>
 *   <li>They encode the payload with its registered codec and check the size with {@link PayloadLimits#check}
 *       before anything is sent, whoever is online.</li>
 *   <li>Each send call sends that one payload as its own packet to each player; payloads are never bundled.</li>
 *   <li>{@link #isFrozen()} must not wait on a lock the backend holds while it calls {@link Payloads#freeze}: it is
 *       read by threads registering payloads.</li>
 * </ul>
 */
public interface NetworkBackend {
    /**
     * Registers one namespace: its channel or receivers. Called by {@link Payloads#freeze}, once per namespace that
     * has payloads, in namespace order. It runs while {@code Payloads}' lock is held, so it must not wait on a lock
     * that another thread may hold while calling into {@code Payloads} (registering a payload, for example).
     *
     * @param namespace the namespace
     * @param hashedVersion the namespace's version, from {@code ProtocolHash.versionFor}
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
     * Sends a payload from the server to several players, in iteration order. The payload is encoded and
     * size-checked once, before any player is looked at.
     *
     * @param players the players
     * @param payload a payload registered for clientbound sending
     */
    void sendToPlayers(Collection<ServerPlayer> players, CustomPacketPayload payload);

    /**
     * The players whose clients currently track an entity, never the entity itself. Vanilla 1.20.1 keeps this set
     * private, so each loader supplies it from its own API. Server thread only, as vanilla's tracking is: called on
     * any thread other than that of the entity's own server ({@code entity.getServer()}), it throws, with
     * {@link NetworkMessages#trackingOffServerThread()}. An entity with no server is not checked for the thread.
     *
     * @param entity a server-side entity
     * @return the tracking players
     * @throws IllegalStateException if called off the thread of the entity's server
     */
    Collection<ServerPlayer> playersTracking(Entity entity);
}
