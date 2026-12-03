package io.github.livingtablectrl.seamkit.network;

/**
 * Handles a received payload. Mirrors NeoForge 21.1's {@code IPayloadHandler}.
 *
 * @param <T> the payload type
 */
@FunctionalInterface
public interface IPayloadHandler<T extends CustomPacketPayload> {
    /**
     * Handles one payload. Under the loader backends' contract (Tasks 10 and 11) it is called on the thread chosen at
     * registration ({@link HandlerThread#MAIN} unless the registrar said otherwise).
     *
     * @param payload the decoded payload
     * @param context what is known about where the payload came from
     */
    void handle(T payload, IPayloadContext context);
}
