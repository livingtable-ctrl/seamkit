package io.github.livingtablectrl.seamkit.compat;

import net.minecraft.ResourceLocationException;
import net.minecraft.resources.ResourceLocation;

/**
 * Builds {@link ResourceLocation}s the way 1.21 code does ({@code ResourceLocation.fromNamespaceAndPath},
 * {@code parse}, {@code withDefaultNamespace}); 1.20.1 only has constructors. Invalid input throws
 * {@link ResourceLocationException}.
 */
public final class Ids {
    private Ids() {}

    /**
     * The 1.21 {@code ResourceLocation.fromNamespaceAndPath(namespace, path)}.
     *
     * @param namespace the namespace
     * @param path the path
     * @return the location
     */
    public static ResourceLocation of(String namespace, String path) {
        return new ResourceLocation(namespace, path);
    }

    /**
     * The 1.21 {@code ResourceLocation.parse(id)}; a missing namespace means {@code minecraft}.
     *
     * @param id the id, with or without namespace
     * @return the location
     */
    public static ResourceLocation parse(String id) {
        return new ResourceLocation(id);
    }

    /**
     * The 1.21 {@code ResourceLocation.withDefaultNamespace(path)}; the path is never split on a colon.
     *
     * @param path the path
     * @return the location in the {@code minecraft} namespace
     */
    public static ResourceLocation withDefaultNamespace(String path) {
        return new ResourceLocation(ResourceLocation.DEFAULT_NAMESPACE, path);
    }
}
