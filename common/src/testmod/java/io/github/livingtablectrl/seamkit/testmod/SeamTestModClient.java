package io.github.livingtablectrl.seamkit.testmod;

import io.github.livingtablectrl.seamkit.network.IPayloadContext;
import io.github.livingtablectrl.seamkit.network.PacketDistributor;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

/**
 * The client side of CI's runtime round trip. Client-only: it uses {@link Minecraft} and sends to the server, so it
 * is called only from the pong handler and from each loader's client-only join hook, which run only on a physical
 * client.
 *
 * <p>The lines it logs are the contract {@code .github/scripts/check-runtime-log.sh} checks.
 */
public final class SeamTestModClient {
    private SeamTestModClient() {}

    /**
     * Sends the join ping, {@code new Ping("ci")}, to the server. Each loader's client-only join hook calls it on the
     * client's main thread while the client handles the server's login packet: Forge's
     * {@code ClientPlayerNetworkEvent.LoggingIn}, Fabric's {@code ClientPlayConnectionEvents.JOIN}.
     */
    public static void joined() {
        PacketDistributor.sendToServer(new Ping(SeamTestMod.CI_NONCE));
    }

    /**
     * Logs the CI line for a pong the client handled. When the context's player is the client's local player (by
     * identity) it logs at INFO {@code SEAMKIT_PINGPONG_OK nonce=<nonce> serverMain=<b> clientMain=<b>}: whether the
     * server handled the ping (or sent the join pong) on its main thread, and whether this runs on the client's main
     * thread. Otherwise it logs at WARN {@code SEAMKIT_PINGPONG_BAD nonce=<nonce> reason=<reason>}.
     *
     * @param pong the pong
     * @param context the handler's context
     */
    public static void pongReceived(Pong pong, IPayloadContext context) {
        Minecraft minecraft = Minecraft.getInstance();
        Player player = context.player();
        if (player == null) {
            SeamTestMod.LOGGER.warn("SEAMKIT_PINGPONG_BAD nonce={} reason=no_context_player", pong.nonce());
        } else if (player != minecraft.player) {
            SeamTestMod.LOGGER.warn("SEAMKIT_PINGPONG_BAD nonce={} reason=not_local_player", pong.nonce());
        } else {
            SeamTestMod.LOGGER.info("SEAMKIT_PINGPONG_OK nonce={} serverMain={} clientMain={}", pong.nonce(),
                    pong.handledOnMainThread(), minecraft.isSameThread());
        }
    }
}
