package io.github.livingtablectrl.seamkit.testmod;

import java.util.Map;
import net.minecraft.network.Connection;

/** Loader-specific test seams the GameTests need; each loader's test entrypoint binds one. */
public interface LoaderTestHooks {
    /**
     * Makes the kit see these remote channel versions for a connection.
     *
     * @param connection the connection
     * @param versions namespace to the remote's hashed version; a namespace not in the map counts as absent
     */
    void setRemoteVersions(Connection connection, Map<String, String> versions);
}
