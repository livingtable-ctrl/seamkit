package io.github.livingtablectrl.seamkit.component;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;

/**
 * The opt-in state behind {@link SeamLoot#enableCopyComponents}: not enabled, enabled (registered or scheduled), or
 * refused because the registration window has closed. Thread-safe; the loader does the registering.
 */
final class LootFunctionOptIn {
    /** Registers the type on the running loader. Implemented by {@code SeamPlatform}; faked in unit tests. */
    @FunctionalInterface
    interface Registrar {
        /**
         * Registers the type, or schedules it for the loader's registration event.
         *
         * @param id the id
         * @param type the type
         * @return true if it is registered or will be; false if the window has closed and nothing was done
         */
        boolean register(ResourceLocation id, LootItemFunctionType type);
    }

    private final String apiCall;
    private final ResourceLocation id;
    private final LootItemFunctionType type;
    private final Object lock = new Object();
    private volatile boolean enabled;

    /**
     * Creates the state for one loot function type.
     *
     * @param apiCall the public call that opts in, named in the "too late" message
     * @param id the id
     * @param type the type
     */
    LootFunctionOptIn(String apiCall, ResourceLocation id, LootItemFunctionType type) {
        this.apiCall = apiCall;
        this.id = id;
        this.type = type;
    }

    /**
     * Registers the type the first time; every later call does nothing, at any time.
     *
     * @param registrar the loader's registrar
     * @throws IllegalStateException if the type is not registered yet and the window has closed
     */
    void enable(Registrar registrar) {
        if (enabled) {
            return;
        }
        synchronized (lock) {
            if (enabled) {
                return;
            }
            if (!registrar.register(id, type)) {
                throw new IllegalStateException(apiCall + " was called too late: the " + id
                        + " loot function type can no longer be registered. Call it during mod construction (Forge) "
                        + "or onInitialize (Fabric).");
            }
            enabled = true;
        }
    }

    /**
     * Whether a call to {@link #enable} has succeeded.
     *
     * @return true once enabled
     */
    boolean isEnabled() {
        return enabled;
    }
}
