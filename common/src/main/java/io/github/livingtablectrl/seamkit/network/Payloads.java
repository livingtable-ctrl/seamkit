package io.github.livingtablectrl.seamkit.network;

import io.github.livingtablectrl.seamkit.platform.NetworkBackend;
import io.github.livingtablectrl.seamkit.platform.Services;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import javax.annotation.Nullable;
import net.minecraft.ResourceLocationException;
import net.minecraft.resources.ResourceLocation;

/**
 * The entry point for registering payloads, and the registration state shared by every registrar. The 1.21
 * equivalent is NeoForge's {@code RegisterPayloadHandlersEvent#registrar}; see {@code NOTES/api-differences.md}.
 *
 * <p>Register during mod construction (Forge) or {@code onInitialize} (Fabric). The Forge backend freezes
 * registration through {@link #freeze} at its freeze point, before any remote connection can join; registering after
 * that throws. Fabric has no network backend until Task 11 (on Fabric, registration does not freeze and sends
 * throw).
 *
 * <p>All state is guarded by one lock, because Forge constructs mods in parallel. Nothing here registers, attaches
 * or logs anything until a loader backend calls {@link #freeze}, which only the Forge backend does; it then creates
 * channels only for namespaces that have payloads.
 */
public final class Payloads {
    /** Forge's channel discriminator is one byte, so a namespace holds at most this many payloads on any loader. */
    static final int MAX_PAYLOADS_PER_NAMESPACE = 256;
    private static final int MAX_VERSION_LENGTH = 64;

    private static final Object LOCK = new Object();
    /** Per namespace: its version and its payloads. Guarded by {@link #LOCK}. */
    private static final Map<String, Namespace> NAMESPACES = new HashMap<>();
    /** Every registration by id. Guarded by {@link #LOCK}. */
    private static final Map<ResourceLocation, PayloadRegistration<?>> BY_ID = new HashMap<>();
    /** Set by {@link #freeze}. Guarded by {@link #LOCK}. */
    private static boolean frozen;
    /** The backend tests use instead of the platform's; null in the game. */
    @Nullable
    private static volatile NetworkBackend testBackend;

    private Payloads() {}

    /** One namespace's state. */
    private static final class Namespace {
        final String version;
        final Map<ResourceLocation, PayloadRegistration<?>> registrations = new HashMap<>();

        Namespace(String version) {
            this.version = version;
        }
    }

    /**
     * A registrar for the payloads of one namespace. Calling this again for the same namespace and version gives a
     * registrar that shares the same payloads. The registrar records its payloads as handled on the main thread and
     * required; see {@link PayloadRegistrar#executesOn} and {@link PayloadRegistrar#optional}.
     *
     * @param namespace the namespace every payload id registered through it must have; also the channel's
     *     namespace. It must be a valid resource location namespace other than {@code minecraft}
     * @param protocolVersion the mod's protocol version: 1 to 64 printable ASCII characters ({@code !} to {@code ~};
     *     no spaces, no other characters). Change it when the payloads' encoding changes; the channel version also
     *     changes by itself when the payload set does
     * @return the registrar
     * @throws IllegalArgumentException if the namespace or version is invalid
     * @throws IllegalStateException if the namespace already has another version
     * @throws NullPointerException if an argument is null
     */
    public static PayloadRegistrar registrar(String namespace, String protocolVersion) {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(protocolVersion, "protocolVersion");
        checkNamespace(namespace);
        checkVersion(protocolVersion);
        synchronized (LOCK) {
            Namespace state = NAMESPACES.get(namespace);
            if (state == null) {
                NAMESPACES.put(namespace, new Namespace(protocolVersion));
            } else if (!state.version.equals(protocolVersion)) {
                throw new IllegalStateException("Namespace " + namespace + " already uses payload protocol version '"
                        + state.version + "'; it cannot also use '" + protocolVersion + "'");
            }
        }
        return new PayloadRegistrar(namespace, HandlerThread.MAIN, false);
    }

    /**
     * Freezes registration and hands every namespace that has payloads to the backend, in namespace order, each with
     * its registrations sorted by id and its hashed version. Internal: the Forge backend calls it once at its freeze
     * point (Fabric has no network backend until Task 11 and does not call it); not a stable API for other mods.
     * Later calls do nothing. With no payloads it calls nothing.
     *
     * <p>The state is marked frozen before anything is delivered, so if {@code registerNamespace} throws, the
     * namespaces after it are not delivered and nothing retries them. It runs while this class's lock is held.
     *
     * @param backend the backend to create the channels
     * @throws NullPointerException if {@code backend} is null
     */
    public static void freeze(NetworkBackend backend) {
        Objects.requireNonNull(backend, "backend");
        synchronized (LOCK) {
            if (frozen) {
                return;
            }
            frozen = true;
            for (Map.Entry<String, Namespace> entry : new TreeMap<>(NAMESPACES).entrySet()) {
                Namespace state = entry.getValue();
                if (state.registrations.isEmpty()) {
                    continue;
                }
                List<PayloadRegistration<?>> sorted = new ArrayList<>(state.registrations.values());
                sorted.sort(Comparator.comparing(reg -> reg.type().id().toString()));
                List<PayloadRegistration<?>> view = Collections.unmodifiableList(sorted);
                backend.registerNamespace(entry.getKey(), ProtocolHash.versionFor(state.version, view), view);
            }
        }
    }

    /**
     * Records a registration, after the checks in this order: frozen, namespace, duplicate id, payload cap. A
     * failed check changes nothing.
     *
     * @param namespace the registrar's namespace
     * @param registration the registration
     */
    static void register(String namespace, PayloadRegistration<?> registration) {
        ResourceLocation id = registration.type().id();
        // Read outside the lock: a backend may hold its own lock while it calls freeze. Under the backends' contract
        // its freeze point calls freeze, which sets our own flag under the lock, so a registration racing that
        // point is still caught.
        boolean backendFrozen = backend().isFrozen();
        synchronized (LOCK) {
            if (frozen || backendFrozen) {
                throw new IllegalStateException("Payload " + id + " registered after Seam Kit froze networking; "
                        + "register during mod construction (Forge) or onInitialize (Fabric)");
            }
            if (!id.getNamespace().equals(namespace)) {
                throw new IllegalArgumentException("Payload " + id + " is not in namespace " + namespace
                        + "; register it through Payloads.registrar(\"" + id.getNamespace() + "\", ...)");
            }
            if (BY_ID.containsKey(id)) {
                throw new IllegalStateException("Payload " + id + " is already registered");
            }
            Namespace state = NAMESPACES.get(namespace);
            if (state.registrations.size() + 1 > MAX_PAYLOADS_PER_NAMESPACE) {
                throw new IllegalStateException("Namespace " + namespace + " exceeds " + MAX_PAYLOADS_PER_NAMESPACE
                        + " payloads (Forge discriminator is one byte)");
            }
            state.registrations.put(id, registration);
            BY_ID.put(id, registration);
        }
    }

    /**
     * The registration of a payload id.
     *
     * @param id the id
     * @return the registration, or null when none
     */
    @Nullable
    static PayloadRegistration<?> registration(ResourceLocation id) {
        synchronized (LOCK) {
            return BY_ID.get(id);
        }
    }

    /**
     * The backend in use: the test override if set, else the platform's.
     *
     * @return the backend
     */
    static NetworkBackend backend() {
        NetworkBackend override = testBackend;
        return override != null ? override : Services.PLATFORM.network();
    }

    /**
     * Test hook: uses the given backend instead of the platform's.
     *
     * @param backend the backend, or null to use the platform's again
     */
    static void setBackendForTest(@Nullable NetworkBackend backend) {
        testBackend = backend;
    }

    /** Test hook: forgets every namespace and registration, unfreezes, and removes the backend override. */
    static void resetForTest() {
        synchronized (LOCK) {
            NAMESPACES.clear();
            BY_ID.clear();
            frozen = false;
            testBackend = null;
        }
    }

    private static void checkNamespace(String namespace) {
        if (namespace.isEmpty() || ResourceLocation.DEFAULT_NAMESPACE.equals(namespace)
                || !isValidNamespace(namespace)) {
            throw new IllegalArgumentException("Invalid payload namespace '" + namespace
                    + "': it must be a non-empty resource location namespace ([a-z0-9_.-]) other than minecraft");
        }
    }

    /** Vanilla 1.20.1's own namespace rule; its {@code isValidNamespace} is private, so this builds a location. */
    private static boolean isValidNamespace(String namespace) {
        try {
            new ResourceLocation(namespace, "payload");
            return true;
        } catch (ResourceLocationException e) {
            return false;
        }
    }

    private static void checkVersion(String version) {
        boolean valid = !version.isEmpty() && version.length() <= MAX_VERSION_LENGTH
                && version.chars().allMatch(c -> c >= '!' && c <= '~');
        if (!valid) {
            throw new IllegalArgumentException("Invalid payload protocol version '" + version
                    + "': it must be 1 to " + MAX_VERSION_LENGTH
                    + " printable ASCII characters (! to ~), with no spaces");
        }
    }
}
