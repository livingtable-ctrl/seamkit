package io.github.livingtablectrl.seamkit.platform;

import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import io.github.livingtablectrl.seamkit.network.PayloadRegistration;
import java.util.Collection;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * The network backend of a loader whose Seam Kit networking is not written yet. Internal: not a stable API for other
 * mods. It reports "not frozen", so payloads can be registered, and every other method throws
 * {@link UnsupportedOperationException}. It logs nothing.
 *
 * <p>Temporary: the real Forge and Fabric backends (Tasks 10 and 11 of the foundations plan) replace it, and it is
 * deleted then.
 */
public final class UnavailableNetworkBackend implements NetworkBackend {
    /** The one instance. */
    public static final UnavailableNetworkBackend INSTANCE = new UnavailableNetworkBackend();

    private static final String MESSAGE = "Seam Kit networking is not available yet on this loader";

    private UnavailableNetworkBackend() {}

    @Override
    public void registerNamespace(String namespace, String hashedVersion, List<PayloadRegistration<?>> sortedById) {
        throw new UnsupportedOperationException(MESSAGE);
    }

    /** Always false: registration stays open. */
    @Override
    public boolean isFrozen() {
        return false;
    }

    @Override
    public void sendToServer(CustomPacketPayload payload) {
        throw new UnsupportedOperationException(MESSAGE);
    }

    @Override
    public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        throw new UnsupportedOperationException(MESSAGE);
    }

    @Override
    public void sendToPlayers(Collection<ServerPlayer> players, CustomPacketPayload payload) {
        throw new UnsupportedOperationException(MESSAGE);
    }

    @Override
    public Collection<ServerPlayer> playersTracking(Entity entity) {
        throw new UnsupportedOperationException(MESSAGE);
    }
}
