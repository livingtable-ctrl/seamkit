package io.github.livingtablectrl.seamkit.platform;

import java.util.Optional;
import net.minecraft.core.RegistryAccess;

/** The few things the kit needs from the loader it runs on. One implementation per loader module. */
public interface SeamPlatform {
    /**
     * The loader name.
     *
     * @return {@code "forge"} or {@code "fabric"}
     */
    String loaderName();

    /**
     * Whether this is the physical client (including its integrated server).
     *
     * @return false on a dedicated server
     */
    boolean isPhysicalClient();

    /**
     * The registry access of the running server if there is one, otherwise the client connection's. Empty when
     * neither exists.
     *
     * @return the registry access, or empty when neither exists
     */
    Optional<RegistryAccess> currentRegistryAccess();
}
