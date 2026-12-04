package io.github.livingtablectrl.seamkit.testmod;

import io.github.livingtablectrl.seamkit.network.IPayloadContext;
import io.github.livingtablectrl.seamkit.network.PacketDistributor;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractStringWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.player.Player;

/**
 * The client side of CI's runtime round trip and of its network compatibility cases. Client-only: it uses
 * {@link Minecraft} and sends to the server, so it is called only from the pong handler and from each loader's
 * client-only hooks, which run only on a physical client.
 *
 * <p>The lines it logs are the contract {@code .github/scripts/check-runtime-log.sh} and
 * {@code .github/scripts/check-compat-log.sh} check.
 */
public final class SeamTestModClient {
    /** The system property that lets the client quit by itself once its CI case is decided (R256). */
    public static final String QUIT_PROPERTY = "seamkit.testmod.quitWhenDone";
    /**
     * The {@code screen=} label of a {@link DisconnectedScreen} in the {@code SEAMKIT_DISCONNECT} line: a fixed name,
     * as the class's runtime name is intermediary on a production Fabric client.
     */
    public static final String DISCONNECTED_SCREEN = "DisconnectedScreen";
    /** The client ticks between deciding to quit and quitting, so the last lines reach the log first. */
    private static final int QUIT_DELAY_TICKS = 10;
    /** The nonces whose pong lines end a CI run: the join ping's and the one after the oversize ping. */
    private static final Set<String> FINAL_NONCES = Set.of(SeamTestMod.CI_NONCE, SeamTestMod.AFTER_NONCE);

    /** The nonces of {@link #FINAL_NONCES} a pong line was logged for. */
    private static final Set<String> LOGGED_NONCES = ConcurrentHashMap.newKeySet();
    /** Why the client will quit, once decided; read and written on the client thread only. */
    @Nullable
    private static String quitReason;
    /** Client ticks left until the client quits; read and written on the client thread only. */
    private static int quitTicksLeft;
    /** Whether the client has asked the game to stop; read and written on the client thread only. */
    private static boolean quitting;

    private SeamTestModClient() {}

    /**
     * Sends the join pings to the server, in this order: {@code new Ping("ci")}, {@code new Ping("oversize")} (the
     * server answers it with an oversized blob, which the kit refuses to send) and {@code new Ping("after")} (its
     * pong shows the connection outlived the refused reply). Each loader's client-only join hook calls it on the
     * client's main thread while the client handles the server's login packet: Forge's
     * {@code ClientPlayerNetworkEvent.LoggingIn}, Fabric's {@code ClientPlayConnectionEvents.JOIN}.
     */
    public static void joined() {
        PacketDistributor.sendToServer(new Ping(SeamTestMod.CI_NONCE));
        PacketDistributor.sendToServer(new Ping(SeamTestMod.OVERSIZE_NONCE));
        PacketDistributor.sendToServer(new Ping(SeamTestMod.AFTER_NONCE));
    }

    /**
     * Logs the CI line for a pong the client handled. When the context's player is the client's local player (by
     * identity) it logs at INFO {@code SEAMKIT_PINGPONG_OK nonce=<nonce> serverMain=<b> clientMain=<b>}: whether the
     * server handled the ping (or sent the join pong) on its main thread, and whether this runs on the client's main
     * thread. Otherwise it logs at WARN {@code SEAMKIT_PINGPONG_BAD nonce=<nonce> reason=<reason>}. Once a line was
     * logged for both {@code ci} and {@code after}, a client run with {@link #QUIT_PROPERTY} quits ({@code done}).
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
        if (FINAL_NONCES.contains(pong.nonce())) {
            LOGGED_NONCES.add(pong.nonce());
            if (LOGGED_NONCES.containsAll(FINAL_NONCES)) {
                // The pong handler runs on the client thread (HandlerThread.MAIN); execute keeps the quit state
                // on that thread even so.
                minecraft.execute(() -> requestQuit("done"));
            }
        }
    }

    /**
     * Logs the reason a disconnect screen shows: at INFO, {@code SEAMKIT_DISCONNECT screen=<label> reason=<text>},
     * where the text is the message of every text widget among the screen's children (buttons are not text widgets),
     * joined with {@code " | "}, line breaks written as {@code \n}. The label is a fixed name the caller gives for the
     * screen's type ({@link #DISCONNECTED_SCREEN} for a {@link DisconnectedScreen}), never the runtime class name: a
     * production Fabric client runs with intermediary class names ({@code class_419}). Each loader calls it after a
     * screen's init, for a {@link DisconnectedScreen} (and on Forge its mod mismatch screen too); the text is read
     * through the widgets' public {@code getMessage()}, never by reflection. A client run with {@link #QUIT_PROPERTY}
     * then quits ({@code disconnect}).
     *
     * @param screen the disconnect screen, initialized
     * @param label the fixed name of the screen's type, for the log line
     */
    public static void disconnectScreenShown(Screen screen, String label) {
        List<String> texts = new ArrayList<>();
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractStringWidget text) {
                texts.add(text.getMessage().getString().replace("\r", "").replace("\n", "\\n"));
            }
        }
        SeamTestMod.LOGGER.info("SEAMKIT_DISCONNECT screen={} reason={}", label, String.join(" | ", texts));
        requestQuit("disconnect");
    }

    /**
     * Whether a screen is the vanilla disconnect screen.
     *
     * @param screen the screen
     * @return true for a {@link DisconnectedScreen}
     */
    public static boolean isDisconnectScreen(Screen screen) {
        return screen instanceof DisconnectedScreen;
    }

    /**
     * Counts down a decided quit; each loader calls it at the end of every client tick. When the count reaches zero
     * it logs {@code SEAMKIT_QUIT reason=<reason>} and stops the game.
     */
    public static void clientTick() {
        if (quitReason == null || quitting) {
            return;
        }
        if (--quitTicksLeft > 0) {
            return;
        }
        quitting = true;
        SeamTestMod.LOGGER.info("SEAMKIT_QUIT reason={}", quitReason);
        Minecraft.getInstance().stop();
    }

    /** Decides to quit a few ticks from now, if {@link #QUIT_PROPERTY} is {@code true}; the first reason wins. */
    private static void requestQuit(String reason) {
        if (!Boolean.getBoolean(QUIT_PROPERTY) || quitReason != null) {
            return;
        }
        quitReason = reason;
        quitTicksLeft = QUIT_DELAY_TICKS;
    }
}
