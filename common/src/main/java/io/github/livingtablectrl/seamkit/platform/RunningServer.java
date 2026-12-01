package io.github.livingtablectrl.seamkit.platform;

import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.MinecraftServer;

/**
 * Tracks the running {@link MinecraftServer} for {@link SeamPlatform#currentRegistryAccess()}. The loader modules
 * call {@link #set} and {@link #clear} from their server lifecycle hooks. Holds state only: nothing is registered
 * or logged.
 */
public final class RunningServer {
    /** Null when no server runs. */
    private static volatile MinecraftServer server;

    private RunningServer() {}

    /**
     * Records the server that is starting.
     *
     * @param started the running server
     */
    public static void set(MinecraftServer started) {
        server = started;
    }

    /** Forgets the server once it has stopped. */
    public static void clear() {
        server = null;
    }

    /**
     * The server's registry access if a server runs; otherwise, on a physical client, the connection's.
     *
     * @param physicalClient whether this is a physical client
     * @return the registry access, or empty when neither exists
     */
    public static Optional<RegistryAccess> registryAccess(boolean physicalClient) {
        MinecraftServer current = server;
        if (current != null) {
            return Optional.of(current.registryAccess());
        }
        return physicalClient ? Client.connectionRegistries() : Optional.empty();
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
