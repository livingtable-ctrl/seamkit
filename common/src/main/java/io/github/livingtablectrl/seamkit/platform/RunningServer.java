package io.github.livingtablectrl.seamkit.platform;

import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.MinecraftServer;

/**
 * Tracks the running {@link MinecraftServer} for {@link SeamPlatform#currentRegistryAccess()}. The loader modules
 * call {@link #set} and {@link #clearIf} from their server lifecycle hooks. Holds state only: nothing is registered
 * or logged.
 */
public final class RunningServer {
    private static final Tracker<MinecraftServer> SERVER = new Tracker<>();

    private RunningServer() {}

    /**
     * Records the server that is starting.
     *
     * @param started the running server
     */
    public static void set(MinecraftServer started) {
        SERVER.set(started);
    }

    /**
     * Forgets the server once it has stopped, unless a newer server has been recorded since.
     *
     * @param stopped the server that stopped
     */
    public static void clearIf(MinecraftServer stopped) {
        SERVER.clearIf(stopped);
    }

    /**
     * The running server. Internal: it backs {@code PacketDistributor.sendToAllPlayers}; not a stable API for other
     * mods.
     *
     * @return the server recorded by {@link #set} and not yet cleared, or empty when none runs
     */
    public static Optional<MinecraftServer> current() {
        return Optional.ofNullable(SERVER.get());
    }

    /**
     * The server's registry access if a server runs; otherwise, on a physical client, the connection's.
     *
     * @param physicalClient whether this is a physical client
     * @return the registry access, or empty when neither exists
     */
    public static Optional<RegistryAccess> registryAccess(boolean physicalClient) {
        MinecraftServer current = SERVER.get();
        Optional<RegistryAccess> fromServer =
                current == null ? Optional.empty() : Optional.of(current.registryAccess());
        // A lambda, not a method reference: the Client class is then resolved only when it runs, never on a server.
        return select(fromServer, physicalClient, () -> Client.connectionRegistries());
    }

    /**
     * Chooses between the server's registries and the client connection's. The client source is only asked on a
     * physical client with no server, so the client classes are never touched elsewhere.
     *
     * @param fromServer the running server's registries, empty when no server runs
     * @param physicalClient whether this is a physical client
     * @param fromClient the client connection's registries, read lazily
     * @return the chosen registry access, or empty when neither exists
     */
    static Optional<RegistryAccess> select(Optional<RegistryAccess> fromServer, boolean physicalClient,
            Supplier<Optional<RegistryAccess>> fromClient) {
        if (fromServer.isPresent()) {
            return fromServer;
        }
        return physicalClient ? fromClient.get() : Optional.empty();
    }

    /** Isolated so the client class is only touched on a physical client. */
    private static final class Client {
        static Optional<RegistryAccess> connectionRegistries() {
            Minecraft minecraft = Minecraft.getInstance();
            // Null before the client has started (and under JUnit, which reports the client environment).
            ClientPacketListener connection = minecraft == null ? null : minecraft.getConnection();
            return connection == null ? Optional.empty() : Optional.of(connection.registryAccess());
        }
    }
}
