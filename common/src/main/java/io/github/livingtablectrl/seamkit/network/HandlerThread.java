package io.github.livingtablectrl.seamkit.network;

/**
 * The thread a payload handler runs on. The Forge backend honours it; Fabric does not yet, as it has no network
 * backend until Task 11. Mirrors NeoForge 21.1's {@code HandlerThread}; choose it with
 * {@link PayloadRegistrar#executesOn}.
 */
public enum HandlerThread {
    /** The main game thread of the receiving side (the server thread, or the client's render thread). The default. */
    MAIN,
    /**
     * The network thread that received the payload. The handler must not touch game state directly; it can hand work
     * to the main thread with {@link IPayloadContext#enqueueWork}.
     *
     * <p>On Forge, a payload that reaches the client before the client has finished logging in (it has no local
     * player or no registry access yet) is decoded and handled on the client main thread instead, NETWORK handlers
     * included.
     *
     * <p>Order: on a Forge client, a NETWORK handler for a later payload can run on the network thread before the
     * handler of an earlier payload that was deferred to the main thread. MAIN handlers keep arrival order.
     */
    NETWORK
}
