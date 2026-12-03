package io.github.livingtablectrl.seamkit.network;

import java.util.Objects;
import net.minecraft.network.protocol.PacketFlow;

/**
 * A handler that picks one of two handlers by where the payload was received. Mirrors NeoForge 21.1's
 * {@code DirectionalPayloadHandler}; useful with {@link PayloadRegistrar#playBidirectional}.
 *
 * @param clientSide handles payloads received on the client
 * @param serverSide handles payloads received on the server
 * @param <T> the payload type
 */
public record DirectionalPayloadHandler<T extends CustomPacketPayload>(
        IPayloadHandler<T> clientSide, IPayloadHandler<T> serverSide) implements IPayloadHandler<T> {
    /**
     * Creates the handler.
     *
     * @param clientSide handles payloads received on the client
     * @param serverSide handles payloads received on the server
     * @throws NullPointerException if either handler is null
     */
    public DirectionalPayloadHandler {
        Objects.requireNonNull(clientSide, "clientSide");
        Objects.requireNonNull(serverSide, "serverSide");
    }

    /** Calls {@link #clientSide} for a clientbound payload (received on the client), else {@link #serverSide}. */
    @Override
    public void handle(T payload, IPayloadContext context) {
        if (context.flow() == PacketFlow.CLIENTBOUND) {
            clientSide.handle(payload, context);
        } else {
            serverSide.handle(payload, context);
        }
    }
}
