package io.github.livingtablectrl.seamkit.fabric;

import io.github.livingtablectrl.seamkit.SeamKit;
import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import io.github.livingtablectrl.seamkit.network.HandlerThread;
import io.github.livingtablectrl.seamkit.network.IPayloadHandler;
import io.github.livingtablectrl.seamkit.network.JoinCheck;
import io.github.livingtablectrl.seamkit.network.NetworkMessages;
import io.github.livingtablectrl.seamkit.network.PayloadLimits;
import io.github.livingtablectrl.seamkit.network.PayloadRegistration;
import io.github.livingtablectrl.seamkit.network.PayloadWire;
import io.github.livingtablectrl.seamkit.network.Payloads;
import io.github.livingtablectrl.seamkit.platform.NetworkBackend;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerLoginConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerLoginNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.world.entity.Entity;

/**
 * The Fabric network backend. Internal: reached through {@code SeamPlatform#network()}; not a stable API for other
 * mods.
 *
 * <p>Each payload travels on its own id, as in 1.21, and the packet's data is the payload's codec bytes alone
 * ({@link PayloadWire#encodeBody}). A payload that can travel to the server gets a Fabric server play receiver on its
 * id; one that can travel to the client gets a client play receiver, on a physical client only.
 *
 * <p>Fabric has no channel versions, so the kit checks them in the login phase: for each namespace that has payloads
 * the server sends one login query on {@code <namespace>:seamkit} carrying its hashed version, and the client answers
 * with its own. When every namespace has answered, the server runs {@link JoinCheck} and disconnects a failing login
 * with its text, after logging the refusal ({@link NetworkMessages#refusalLogLine}). A client without the namespace
 * (a vanilla client, for one) does not understand the query, which counts as the namespace being absent. The client
 * keeps the server's versions and runs the same check when it joins.
 *
 * <p>Registration freezes when {@link #freeze} is first called, from the kit's {@code client} or {@code server}
 * entrypoint, which Fabric Loader runs after every mod's {@code main} entrypoint. Only then, and only for namespaces
 * that have payloads, are receivers registered and the login and join listeners attached.
 */
public final class FabricNetworkBackend implements NetworkBackend {
    /** The one instance. */
    public static final FabricNetworkBackend INSTANCE = new FabricNetworkBackend();

    static final boolean DEBUG = Boolean.getBoolean("seamkit.debug");
    private static final String CHANNEL_PATH = "seamkit";

    private volatile boolean frozen;
    /** Every namespace by name. Filled during the freeze; read from any thread. */
    private final Map<String, Namespace> namespaces = new ConcurrentHashMap<>();
    /** Every payload by id. Filled during the freeze; read from any thread. */
    private final Map<ResourceLocation, Target> targets = new ConcurrentHashMap<>();
    /** The replies collected so far, per login still waiting for its decision. */
    private final Map<ServerLoginPacketListenerImpl, VersionHandshake.Replies> logins = new ConcurrentHashMap<>();

    private FabricNetworkBackend() {}

    /**
     * One namespace.
     *
     * @param namespace the namespace
     * @param channel its login query channel, {@code <namespace>:seamkit}
     * @param version its hashed version
     * @param registrations its payloads, sorted by id
     * @param allOptional whether every payload is optional
     */
    record Namespace(String namespace, ResourceLocation channel, String version,
            List<PayloadRegistration<?>> registrations, boolean allOptional) {}

    /**
     * One payload and its namespace.
     *
     * @param namespace the payload's namespace
     * @param registration the payload's registration
     */
    record Target(Namespace namespace, PayloadRegistration<?> registration) {
        ResourceLocation id() {
            return registration.type().id();
        }
    }

    /**
     * Freezes registration: the first call marks the backend frozen and hands it every namespace through
     * {@link Payloads#freeze}; then, if any namespace has payloads, it attaches the login listeners (and, on a
     * physical client, the client's login and join listeners). Later calls do nothing. With no payloads nothing is
     * registered or attached. Internal: called by the kit's {@code client} and {@code server} entrypoints.
     */
    public synchronized void freeze() {
        if (frozen) {
            return;
        }
        frozen = true;
        Payloads.freeze(this);
        if (!namespaces.isEmpty()) {
            attachListeners();
        }
    }

    private void attachListeners() {
        ServerLoginConnectionEvents.QUERY_START.register(
                (handler, server, sender, synchronizer) -> sendVersionQueries(handler, sender, synchronizer));
        ServerLoginConnectionEvents.DISCONNECT.register((handler, server) -> forget(handler));
        if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
            FabricClientNetwork.attachListeners(this);
        }
    }

    /**
     * Registers the namespace's receivers: a server play receiver on the id of each payload that can travel to the
     * server, the server's login receiver on {@code <namespace>:seamkit}, and on a physical client a client play
     * receiver on the id of each payload that can travel to the client and the client's login receiver.
     *
     * @throws IllegalStateException if another mod already registered a receiver on one of those ids
     */
    @Override
    public void registerNamespace(String namespace, String hashedVersion, List<PayloadRegistration<?>> sortedById) {
        boolean allOptional = sortedById.stream().allMatch(PayloadRegistration::optional);
        Namespace state = new Namespace(namespace, new ResourceLocation(namespace, CHANNEL_PATH), hashedVersion,
                List.copyOf(sortedById), allOptional);
        for (PayloadRegistration<?> registration : state.registrations()) {
            Target target = new Target(state, registration);
            if (registration.flows().contains(PacketFlow.SERVERBOUND)) {
                boolean added = ServerPlayNetworking.registerGlobalReceiver(target.id(),
                        (server, player, listener, buf, sender) -> receiveOnServer(target, server, listener, buf));
                requireAdded(added, target.id(), "server play");
            }
            if (registration.flows().contains(PacketFlow.CLIENTBOUND)
                    && FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
                requireAdded(FabricClientNetwork.registerPlayReceiver(target), target.id(), "client play");
            }
            targets.put(target.id(), target);
        }
        boolean added = ServerLoginNetworking.registerGlobalReceiver(state.channel(),
                (server, handler, understood, buf, synchronizer, sender) ->
                        receiveVersionReply(state, handler, understood, buf));
        requireAdded(added, state.channel(), "server login");
        if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
            requireAdded(FabricClientNetwork.registerLoginReceiver(state), state.channel(), "client login");
        }
        namespaces.put(namespace, state);
    }

    private static void requireAdded(boolean added, ResourceLocation id, String kind) {
        if (!added) {
            throw new IllegalStateException("Seam Kit cannot register its " + kind + " receiver on " + id
                    + ": another mod already registered one there");
        }
    }

    /** Volatile read; never waits on a lock. */
    @Override
    public boolean isFrozen() {
        return frozen;
    }

    /**
     * Encodes and size-checks the payload, then sends it if the server has the payload's namespace at the same
     * version, as the server's login query gave it.
     *
     * @throws IllegalStateException if this is a dedicated server, or the client is not connected to a server
     */
    @Override
    public void sendToServer(CustomPacketPayload payload) {
        Target target = target(payload, PacketFlow.SERVERBOUND);
        ByteBuf bytes = encodeChecked(target, payload, PacketFlow.SERVERBOUND);
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) {
            throw new IllegalStateException("Seam Kit cannot send payload " + target.id() + " to the server: this is "
                    + "a dedicated server, which has no client side");
        }
        FabricClientNetwork.sendToServer(target, bytes);
    }

    @Override
    public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        sendToPlayers(List.of(player), payload);
    }

    /**
     * Encodes and size-checks the payload once, then sends a copy of the bytes to each player whose client receives
     * on the payload's id. Fabric fills that set at login from the client's own receivers, and the login check has
     * already disconnected every client with another version of the namespace.
     */
    @Override
    public void sendToPlayers(Collection<ServerPlayer> players, CustomPacketPayload payload) {
        Target target = target(payload, PacketFlow.CLIENTBOUND);
        ByteBuf bytes = encodeChecked(target, payload, PacketFlow.CLIENTBOUND);
        for (ServerPlayer player : players) {
            Objects.requireNonNull(player, "players must not contain null");
            if (ServerPlayNetworking.canSend(player, target.id())) {
                player.connection.send(ServerPlayNetworking.createS2CPacket(target.id(),
                        new FriendlyByteBuf(bytes.copy())));
            } else {
                skipped(target, player.getScoreboardName());
            }
        }
    }

    /**
     * Notes a payload not sent to a peer: nothing for an optional payload; a DEBUG line behind {@code seamkit.debug}
     * for a required one.
     *
     * @param target the payload
     * @param peer the peer, for the line
     */
    static void skipped(Target target, String peer) {
        if (!target.registration().optional() && DEBUG) {
            SeamKit.LOGGER.debug("Not sending required payload {} to {}: it does not have namespace {} at the same "
                    + "version", target.id(), peer, target.namespace().namespace());
        }
    }

    /**
     * The players whose clients track the entity, from Fabric's {@link PlayerLookup#tracking(Entity)}, which reads
     * the server's chunk tracking and is only safe on the server thread. The thread is checked against the entity's
     * own server.
     *
     * @return an unmodifiable copy; never the entity itself
     * @throws IllegalStateException if called off the thread of the entity's server
     * @throws IllegalArgumentException if the entity is not in a server level
     */
    @Override
    public Collection<ServerPlayer> playersTracking(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        MinecraftServer server = entity.getServer();
        if (server != null && !server.isSameThread()) {
            throw new IllegalStateException(NetworkMessages.trackingOffServerThread());
        }
        return List.copyOf(PlayerLookup.tracking(entity));
    }

    /**
     * The hashed version of every namespace this backend registered. Internal: for the kit's own tests.
     *
     * @return namespace to version, sorted by namespace; unmodifiable
     */
    Map<String, String> versions() {
        Map<String, String> versions = new TreeMap<>();
        namespaces.forEach((namespace, state) -> versions.put(namespace, state.version()));
        return Collections.unmodifiableMap(versions);
    }

    /**
     * The local namespaces, for {@link JoinCheck}.
     *
     * @return one entry per namespace
     */
    List<JoinCheck.LocalChannel> localChannels() {
        List<JoinCheck.LocalChannel> local = new ArrayList<>();
        for (Namespace state : namespaces.values()) {
            local.add(new JoinCheck.LocalChannel(state.namespace(), state.version(), state.allOptional()));
        }
        return local;
    }

    /**
     * The number of logins waiting for their version decision. Internal: for the kit's own GameTests only; not a
     * stable API for other mods.
     *
     * @return the count
     */
    public int debugPendingLogins() {
        return logins.size();
    }

    /**
     * The server's part of the version exchange, run on the server thread when Fabric starts a login's queries: it
     * starts collecting the login's replies and holds the login until they are decided (Fabric's login
     * synchronizer), then sends one query per namespace, in namespace order, each carrying the server's version.
     * A login whose connection already closed is forgotten at once, since its disconnect event may have run before.
     */
    private void sendVersionQueries(ServerLoginPacketListenerImpl handler, PacketSender sender,
            ServerLoginNetworking.LoginSynchronizer synchronizer) {
        logins.put(handler, VersionHandshake.Replies.start(localChannels(), synchronizer::waitFor));
        if (!handler.isAcceptingMessages()) {
            forget(handler);
            return;
        }
        for (Namespace state : new TreeMap<>(namespaces).values()) {
            sender.sendPacket(state.channel(), VersionHandshake.write(state.version()));
        }
    }

    /** Drops a login's record and releases its wait, if it still has one. */
    private void forget(ServerLoginPacketListenerImpl handler) {
        VersionHandshake.Replies replies = logins.remove(handler);
        if (replies != null) {
            replies.release();
        }
    }

    /**
     * Records a client's reply to one namespace's query (on a network thread). When it was the last reply missing,
     * the login is decided: a failure is logged at INFO as {@link NetworkMessages#refusalLogLine}, with the login's
     * {@code getUserName()} as the name (the login's game profile is not reachable otherwise), and then disconnects the
     * login with the {@link JoinCheck} text. Then the login's wait is released, so Fabric may accept a login that
     * passed. Only that refusal is logged: a login closed with {@link NetworkMessages#versionCheckFailed} (the check
     * itself threw) is not, and neither is the client side of the exchange.
     */
    private void receiveVersionReply(Namespace state, ServerLoginPacketListenerImpl handler, boolean understood,
            FriendlyByteBuf buf) {
        VersionHandshake.Replies replies = logins.get(handler);
        if (replies == null) {
            return;
        }
        try {
            replies.receive(state.namespace(), understood, buf,
                    failure -> SeamKit.LOGGER.info("{}",
                            NetworkMessages.refusalLogLine(handler.getUserName(), failure)),
                    failure -> handler.disconnect(Component.literal(failure)));
        } finally {
            if (replies.released().isDone()) {
                logins.remove(handler, replies);
            }
        }
    }

    /**
     * Handles one payload received on the server, on the network thread that received it. The payload is decoded at
     * once. A {@link HandlerThread#NETWORK} handler runs right there, with the listener's player as it is then. A
     * {@link HandlerThread#MAIN} handler is queued on the server thread, and runs there with the listener's player as
     * it is when it runs (a respawn gives the listener a new player), unless the connection has closed by then.
     */
    private void receiveOnServer(Target target, MinecraftServer server, ServerGamePacketListenerImpl listener,
            FriendlyByteBuf buf) {
        CustomPacketPayload payload = decodeOrDisconnect(target, buf, server.registryAccess(), listener::disconnect);
        if (payload == null) {
            return;
        }
        if (target.registration().thread() == HandlerThread.NETWORK) {
            handle(target, payload, FabricPayloadContext.server(server, listener.player, listener));
            return;
        }
        queueOnServer(server, () -> {
            if (!listener.isAcceptingMessages()) {
                closed(target);
                return;
            }
            handle(target, payload, FabricPayloadContext.server(server, listener.player, listener));
        });
    }

    /**
     * Queues a task on the server thread, behind the tasks already queued; never runs it inline.
     *
     * @param server the server
     * @param task the task
     */
    static void queueOnServer(MinecraftServer server, Runnable task) {
        // tell() only adds to the queue; execute() and submit() would run the task at once on the server thread.
        server.tell(new TickTask(server.getTickCount(), task));
    }

    /**
     * Notes a queued handler that is not run because its connection has closed: a DEBUG line behind
     * {@code seamkit.debug}.
     *
     * @param target the payload
     */
    static void closed(Target target) {
        if (DEBUG) {
            SeamKit.LOGGER.debug("Not running the handler of payload {}: the connection has closed", target.id());
        }
    }

    /**
     * Decodes a received payload's body. On a decode failure it disconnects the connection the payload came on with
     * the kit's text, and returns null.
     *
     * @param target the payload
     * @param data the body
     * @param access the registries to decode with
     * @param disconnect closes the connection the payload came on with a reason
     * @return the payload, or null after disconnecting
     */
    @Nullable
    static CustomPacketPayload decodeOrDisconnect(Target target, ByteBuf data, RegistryAccess access,
            Consumer<Component> disconnect) {
        try {
            return PayloadWire.decodeBody(data, target.registration(), access);
        } catch (PayloadWire.UnreadablePayloadException e) {
            disconnect.accept(Component.literal(NetworkMessages.unreadablePayload(target.id(), e.reason())));
            return null;
        }
    }

    /**
     * Runs a handler. An {@link Exception} it throws is logged at ERROR with the payload id and goes no further; an
     * {@link Error} is logged the same way and then rethrown.
     *
     * @param target the payload
     * @param payload the decoded payload
     * @param context the handler's context
     */
    static void handle(Target target, CustomPacketPayload payload, FabricPayloadContext context) {
        try {
            callHandler(target.registration(), payload, context);
        } catch (Exception e) {
            SeamKit.LOGGER.error("The handler of Seam Kit payload {} threw", target.id(), e);
        } catch (Error e) {
            SeamKit.LOGGER.error("The handler of Seam Kit payload {} threw an error; rethrowing it", target.id(), e);
            throw e;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends CustomPacketPayload> void callHandler(PayloadRegistration<T> registration,
            CustomPacketPayload payload, FabricPayloadContext context) {
        // The payload came from this registration's own codec, so it is a T.
        IPayloadHandler<T> handler = registration.handler();
        handler.handle((T) payload, context);
    }

    private Target target(CustomPacketPayload payload, PacketFlow flow) {
        Objects.requireNonNull(payload, "payload");
        ResourceLocation id = payload.type().id();
        Target target = targets.get(id);
        if (target == null && !frozen) {
            throw new IllegalStateException("Cannot send payload " + id + ": Seam Kit networking has not started");
        }
        if (target == null || !target.registration().flows().contains(flow)) {
            String direction = flow == PacketFlow.CLIENTBOUND ? "clientbound" : "serverbound";
            throw new IllegalArgumentException("Payload " + id + " is not registered for " + direction + " sending");
        }
        return target;
    }

    /** Encodes the body, then checks its size before anything else happens; Fabric adds no bytes of its own. */
    private static ByteBuf encodeChecked(Target target, CustomPacketPayload payload, PacketFlow flow) {
        ByteBuf bytes = PayloadWire.encodeBody(target.registration(), payload, PayloadWire.currentAccess());
        PayloadLimits.check(target.id(), bytes.readableBytes(), flow, 0);
        return bytes;
    }
}
