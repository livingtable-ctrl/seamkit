package io.github.livingtablectrl.seamkit.network;

/**
 * Handles a received payload. Mirrors NeoForge 21.1's {@code IPayloadHandler}.
 *
 * @param <T> the payload type
 */
@FunctionalInterface
public interface IPayloadHandler<T extends CustomPacketPayload> {
    /**
     * Handles one payload. The Forge backend calls it on the thread chosen at registration ({@link HandlerThread#MAIN}
     * unless the registrar said otherwise; see {@link HandlerThread#NETWORK} for its one exception). Fabric has no
     * network backend until Task 11, so nothing calls it there.
     *
     * @param payload the decoded payload
     * @param context what is known about where the payload came from
     */
    void handle(T payload, IPayloadContext context);
}
