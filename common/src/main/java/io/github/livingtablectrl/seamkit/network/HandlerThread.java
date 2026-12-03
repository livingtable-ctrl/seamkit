package io.github.livingtablectrl.seamkit.network;

/**
 * The thread a payload handler runs on, which the loader backends (Tasks 10 and 11) are to honour. Mirrors NeoForge
 * 21.1's {@code HandlerThread}; choose it with {@link PayloadRegistrar#executesOn}.
 */
public enum HandlerThread {
    /** The main game thread of the receiving side (the server thread, or the client's render thread). The default. */
    MAIN,
    /**
     * The network thread that received the payload. The handler must not touch game state directly; it can hand work
     * to the main thread with {@link IPayloadContext#enqueueWork}.
     */
    NETWORK
}
