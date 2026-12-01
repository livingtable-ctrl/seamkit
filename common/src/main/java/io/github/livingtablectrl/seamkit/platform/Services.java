package io.github.livingtablectrl.seamkit.platform;

import java.util.List;
import java.util.ServiceLoader;
import java.util.stream.Collectors;

/** Resolves the loader implementations of the kit's interfaces. Resolving logs nothing. */
public final class Services {
    /** The platform of the loader the kit runs on. Exactly one provider must exist. */
    public static final SeamPlatform PLATFORM = load(SeamPlatform.class);

    private Services() {}

    private static <T> T load(Class<T> type) {
        return select(type, ServiceLoader.load(type, type.getClassLoader()).stream().toList());
    }

    /**
     * Picks the one provider of {@code type}.
     *
     * @param type the service interface, used in messages
     * @param providers every provider found
     * @param <T> the service type
     * @return the single provider's instance
     * @throws IllegalStateException if there is no provider or more than one
     */
    static <T> T select(Class<T> type, List<? extends ServiceLoader.Provider<T>> providers) {
        if (providers.isEmpty()) {
            throw new IllegalStateException("No " + type.getName()
                    + " implementation found; the Seam Kit loader jar is missing or broken.");
        }
        if (providers.size() > 1) {
            String names = providers.stream().map(p -> p.type().getName()).collect(Collectors.joining(", "));
            throw new IllegalStateException("More than one " + type.getName() + " implementation found: " + names
                    + ". Install only one Seam Kit loader build (seamkit-forge or seamkit-fabric).");
        }
        return providers.get(0).get();
    }
}
