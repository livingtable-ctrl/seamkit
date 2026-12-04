package io.github.livingtablectrl.seamkit.forge;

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
import io.github.livingtablectrl.seamkit.platform.Services;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.util.AttributeKey;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.network.ConnectionData;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.event.EventNetworkChannel;
import net.minecraftforge.registries.RegisterEvent;
import org.apache.commons.lang3.tuple.Pair;

/**
 * The Forge network backend. Internal: reached through {@code SeamPlatform#network()}; not a stable API for other
 * mods.
 *
 * <p>Each namespace that has payloads gets one Forge event channel, {@code <namespace>:seamkit}. Every packet on it
 * is one unsigned byte, the payload's index in the namespace's registrations sorted by id, then the codec bytes
 * ({@link PayloadWire}). The channel's version predicates accept every version, so Forge's handshake never rejects a
 * peer because of a kit channel; the kit checks versions itself when a player joins ({@link JoinCheck}) and before
 * every send.
 *
 * <p>Registration freezes on the first {@code RegisterEvent} on the kit's mod bus. Only then, and only when some
 * namespace has payloads, are channels created and the join, tracking and server-stopped listeners attached.
 */
public final class ForgeNetworkBackend implements NetworkBackend {
    /** The one instance. */
    public static final ForgeNetworkBackend INSTANCE = new ForgeNetworkBackend();

    private static final boolean DEBUG = Boolean.getBoolean("seamkit.debug");
    private static final String CHANNEL_PATH = "seamkit";

    private volatile boolean frozen;
    /** Every channel by namespace. Filled during the freeze; read from any thread. */
    private final Map<String, NamespaceChannel> channels = new ConcurrentHashMap<>();
    /** Every payload by id. Filled during the freeze; read from any thread. */
    private final Map<ResourceLocation, Target> targets = new ConcurrentHashMap<>();
    /** Guards {@link #tracking}. */
    private final Object trackingLock = new Object();
    /** Per entity (by identity), the players tracking it (by identity). Guarded by {@link #trackingLock}. */
    private final Map<Entity, Set<ServerPlayer>> tracking = new IdentityHashMap<>();

    private ForgeNetworkBackend() {}

    /** One namespace's channel. */
    private record NamespaceChannel(String namespace, ResourceLocation name, String version,
            List<PayloadRegistration<?>> registrations, boolean allOptional) {}

    /** One payload: its channel, its index on it and its registration. */
    private record Target(NamespaceChannel channel, int index, PayloadRegistration<?> registration) {}

    /** The test override's channel attribute, created only when a test uses it. */
    private static final class TestOverride {
        static final AttributeKey<Map<String, String>> KEY = AttributeKey.valueOf("seamkit:test_remote_versions");
    }

    /**
     * Attaches the freeze listener to the kit's mod bus: on the first {@code RegisterEvent} the backend freezes and
     * creates the channels; later events do nothing. With no payloads registered it creates and attaches nothing.
     *
     * @param kitBus the kit's mod event bus
     */
    void watchFreeze(IEventBus kitBus) {
        kitBus.addListener(EventPriority.HIGHEST, false, RegisterEvent.class, event -> freeze());
    }

    private synchronized void freeze() {
        if (frozen) {
            return;
        }
        frozen = true;
        Payloads.freeze(this);
        if (!channels.isEmpty()) {
            attachListeners();
        }
    }

    private void attachListeners() {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, PlayerEvent.PlayerLoggedInEvent.class,
                this::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerEvent.StartTracking.class,
                this::onStartTracking);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerEvent.StopTracking.class,
                this::onStopTracking);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ServerStoppedEvent.class,
                event -> clearTracking());
        if (FMLEnvironment.dist == Dist.CLIENT) {
            ForgeClientNetwork.attachJoinCheck(this);
        }
    }

    /** Creates the namespace's channel, {@code <namespace>:seamkit}, with one listener per direction. */
    @Override
    public void registerNamespace(String namespace, String hashedVersion, List<PayloadRegistration<?>> sortedById) {
        ResourceLocation name = new ResourceLocation(namespace, CHANNEL_PATH);
        boolean allOptional = sortedById.stream().allMatch(PayloadRegistration::optional);
        NamespaceChannel channel = new NamespaceChannel(namespace, name, hashedVersion, List.copyOf(sortedById),
                allOptional);
        // Every version is accepted, so Forge's handshake lets every peer through; the kit's own check decides.
        EventNetworkChannel forgeChannel =
                NetworkRegistry.newEventChannel(name, () -> hashedVersion, version -> true, version -> true);
        // Forge names the events by the sending side: a ClientCustomPayloadEvent was sent by the client and is
        // received on the server; a ServerCustomPayloadEvent is received on the client.
        forgeChannel.addListener((NetworkEvent.ClientCustomPayloadEvent event) -> {
            if (!(event instanceof NetworkEvent.ClientCustomPayloadLoginEvent)) {
                receive(channel, event, PacketFlow.SERVERBOUND);
            }
        });
        forgeChannel.addListener((NetworkEvent.ServerCustomPayloadEvent event) -> {
            if (!(event instanceof NetworkEvent.ServerCustomPayloadLoginEvent)) {
                receive(channel, event, PacketFlow.CLIENTBOUND);
            }
        });
        channels.put(namespace, channel);
        for (int i = 0; i < channel.registrations().size(); i++) {
            PayloadRegistration<?> registration = channel.registrations().get(i);
            targets.put(registration.type().id(), new Target(channel, i, registration));
        }
    }

    /** Volatile read; never waits on a lock. */
    @Override
    public boolean isFrozen() {
        return frozen;
    }

    /**
     * Encodes and size-checks the payload, then sends it if the server has the channel at the same version.
     *
     * @throws IllegalStateException if this is a dedicated server, or the client is not connected to a server
     */
    @Override
    public void sendToServer(CustomPacketPayload payload) {
        Target target = target(payload, PacketFlow.SERVERBOUND);
        ByteBuf bytes = encodeChecked(target, payload, PacketFlow.SERVERBOUND);
        requirePhysicalClient("send payload " + target.registration().type().id() + " to the server");
        Connection connection = ForgeClientNetwork.serverConnection();
        if (connection == null) {
            throw new IllegalStateException("Cannot send payload " + target.registration().type().id()
                    + ": not connected to a server");
        }
        if (canSend(connection, target, "the server")) {
            connection.send(packet(NetworkDirection.PLAY_TO_SERVER, bytes, target));
        }
    }

    @Override
    public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        sendToPlayers(List.of(player), payload);
    }

    /**
     * Encodes and size-checks the payload once, then sends a copy of the bytes to each player whose client has the
     * channel at the same version.
     */
    @Override
    public void sendToPlayers(Collection<ServerPlayer> players, CustomPacketPayload payload) {
        Target target = target(payload, PacketFlow.CLIENTBOUND);
        ByteBuf bytes = encodeChecked(target, payload, PacketFlow.CLIENTBOUND);
        for (ServerPlayer player : players) {
            Objects.requireNonNull(player, "players must not contain null");
            if (canSend(player.connection.connection, target, player.getScoreboardName())) {
                player.connection.send(packet(NetworkDirection.PLAY_TO_CLIENT, bytes.copy(), target));
            }
        }
    }

    /**
     * The players whose clients track the entity, from Forge's start and stop tracking events. Server thread only,
     * as the game's tracking is; the thread is checked against the entity's own server. An entity with no server
     * (one in a client level) is not checked, and nobody tracks it here.
     *
     * @return an unmodifiable copy; empty for an untracked entity
     * @throws IllegalStateException if called off the thread of the entity's server
     */
    @Override
    public Collection<ServerPlayer> playersTracking(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        MinecraftServer server = entity.getServer();
        if (server != null && !server.isSameThread()) {
            throw new IllegalStateException(NetworkMessages.trackingOffServerThread());
        }
        synchronized (trackingLock) {
            Set<ServerPlayer> players = tracking.get(entity);
            return players == null ? List.of() : List.copyOf(players);
        }
    }

    /**
     * The hashed version of every channel this backend created. Internal: for the kit's own tests.
     *
     * @return namespace to version, sorted by namespace; unmodifiable
     */
    Map<String, String> versions() {
        Map<String, String> versions = new TreeMap<>();
        channels.forEach((namespace, channel) -> versions.put(namespace, channel.version()));
        return Collections.unmodifiableMap(versions);
    }

    /**
     * Makes the backend see the given remote channel versions for a connection, instead of Forge's connection data.
     * Internal: for the kit's own GameTests only; not a stable API for other mods. It stores the map in a kit-owned
     * attribute of the connection's netty channel.
     *
     * @param connection a connection with a netty channel
     * @param versions namespace to the remote's hashed version; a namespace not in the map counts as absent
     */
    public static void overrideRemoteVersionsForTest(Connection connection, Map<String, String> versions) {
        Channel channel = Objects.requireNonNull(connection.channel(), "connection has no netty channel");
        channel.attr(TestOverride.KEY).set(Map.copyOf(versions));
    }

    /**
     * The remote's version of a namespace's channel: the test override if the connection has one, else the local
     * version for a memory connection, else Forge's connection data.
     *
     * @return the version, or null when the remote lacks the channel or is vanilla
     */
    @Nullable
    private String remoteVersion(@Nullable Connection connection, NamespaceChannel channel) {
        Channel netty = connection == null ? null : connection.channel();
        if (netty == null) {
            return null;
        }
        if (netty.hasAttr(TestOverride.KEY)) {
            Map<String, String> override = netty.attr(TestOverride.KEY).get();
            if (override != null) {
                return override.get(channel.namespace());
            }
        }
        if (connection.isMemoryConnection()) {
            return channel.version();
        }
        ConnectionData data = NetworkHooks.getConnectionData(connection);
        return data == null ? null : data.getChannels().get(channel.name());
    }

    private boolean canSend(@Nullable Connection connection, Target target, String peer) {
        NamespaceChannel channel = target.channel();
        if (channel.version().equals(remoteVersion(connection, channel))) {
            return true;
        }
        if (!target.registration().optional() && DEBUG) {
            SeamKit.LOGGER.debug("Not sending required payload {} to {}: its channel {} is missing or at another "
                    + "version", target.registration().type().id(), peer, channel.name());
        }
        return false;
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

    private static ByteBuf encodeChecked(Target target, CustomPacketPayload payload, PacketFlow flow) {
        ByteBuf bytes = PayloadWire.encode(target.index(), target.registration(), payload, PayloadWire.currentAccess());
        PayloadLimits.check(target.registration().type().id(), bytes.readableBytes() - PayloadWire.INDEX_BYTES, flow,
                PayloadWire.INDEX_BYTES);
        return bytes;
    }

    private static Packet<?> packet(NetworkDirection direction, ByteBuf bytes, Target target) {
        return direction.buildPacket(Pair.of(new FriendlyByteBuf(bytes), 0), target.channel().name()).getThis();
    }

    /**
     * Handles one packet received on a channel.
     *
     * <p>On the server, and on a client that has its local player and its registries, the packet is decoded at once
     * on the receiving thread. A {@link HandlerThread#NETWORK} handler then runs right there, with the player read on
     * that thread. A {@link HandlerThread#MAIN} handler is queued on the main thread, and its context is made inside
     * the queued task: on the server from the connection listener's current player, on the client from the current
     * local player (with none, no handler runs). On the server a respawn (after death, or on leaving the End) gives
     * the listener a new player, while a portal dimension change keeps the same {@code ServerPlayer}; on the client
     * every respawn packet, a dimension change included, makes a new local player.
     *
     * <p>On a client that has no local player or no registry access yet (a payload the server sent while the player
     * was joining reaches the client's network thread before the client has handled the login), the packet's bytes
     * are copied and queued on the client's main thread, behind the login, and decoded and handled there, NETWORK
     * handlers included.
     *
     * <p>A queued task whose connection has closed by the time it runs runs no handler.
     */
    private void receive(NamespaceChannel channel, NetworkEvent event, PacketFlow flow) {
        NetworkEvent.Context source = event.getSource().get();
        source.setPacketHandled(true);
        Connection connection = source.getNetworkManager();
        ByteBuf data = event.getPayload();
        Optional<RegistryAccess> access = Services.PLATFORM.currentRegistryAccess();
        if (flow == PacketFlow.SERVERBOUND) {
            ServerPlayer sender = source.getSender();
            if (sender == null) {
                if (DEBUG) {
                    SeamKit.LOGGER.debug("Ignoring a packet on {} from a connection with no player", channel.name());
                }
                return;
            }
            ServerGamePacketListenerImpl listener = sender.connection;
            PayloadWire.Decoded decoded = decodeOrDisconnect(channel, data, flow, access, listener::disconnect);
            if (decoded == null) {
                return;
            }
            if (decoded.registration().thread() == HandlerThread.NETWORK) {
                handle(decoded, new ForgePayloadContext(flow, sender, connection));
            } else {
                ForgePayloadContext.queueOnServer(sender.server,
                        () -> handleOnServerMain(decoded, listener, connection));
            }
            return;
        }
        requirePhysicalClient("receive a payload on " + channel.name());
        Player player = ForgeClientNetwork.localPlayer();
        if (PayloadWire.defersToClientMain(flow, player != null, access.isPresent())) {
            // Forge's buffer is not the kit's once this method returns, so the queued task reads its own copy. The
            // task releases the copy when it runs; a task dropped on disconnect leaves it to the garbage collector.
            ByteBuf copy = Unpooled.copiedBuffer(data);
            ForgeClientNetwork.queueOnMain(() -> receiveOnClientMain(channel, copy, connection));
            return;
        }
        PayloadWire.Decoded decoded = decodeOrDisconnect(channel, data, flow, access, connection::disconnect);
        if (decoded == null) {
            return;
        }
        if (decoded.registration().thread() == HandlerThread.NETWORK) {
            handle(decoded, new ForgePayloadContext(flow, player, connection));
        } else {
            ForgeClientNetwork.queueOnMain(() -> handleOnClientMain(decoded, connection));
        }
    }

    /**
     * The server main thread's part of a MAIN payload: runs the handler with the listener's current player, unless
     * the connection has closed.
     */
    private static void handleOnServerMain(PayloadWire.Decoded decoded, ServerGamePacketListenerImpl listener,
            Connection connection) {
        if (closed(decoded, connection)) {
            return;
        }
        handle(decoded, new ForgePayloadContext(PacketFlow.SERVERBOUND, listener.player, connection));
    }

    /**
     * The client main thread's part of a MAIN payload: runs the handler with the current local player, unless the
     * connection has closed or the client has no local player.
     */
    private static void handleOnClientMain(PayloadWire.Decoded decoded, Connection connection) {
        if (closed(decoded, connection)) {
            return;
        }
        Player player = ForgeClientNetwork.localPlayer();
        if (player == null) {
            if (DEBUG) {
                SeamKit.LOGGER.debug("Not running the handler of payload {}: the client has no local player",
                        decoded.registration().type().id());
            }
            return;
        }
        handle(decoded, new ForgePayloadContext(PacketFlow.CLIENTBOUND, player, connection));
    }

    /**
     * Whether the connection has closed, so a queued task must run no handler.
     *
     * @param decoded the payload, for the debug line
     * @param connection the connection it arrived on
     * @return true when the connection is no longer connected
     */
    private static boolean closed(PayloadWire.Decoded decoded, Connection connection) {
        if (connection.isConnected()) {
            return false;
        }
        if (DEBUG) {
            SeamKit.LOGGER.debug("Not running the handler of payload {}: the connection has closed",
                    decoded.registration().type().id());
        }
        return true;
    }

    /**
     * The client main thread's part of a deferred packet: decodes the copied bytes and runs the handler right here,
     * whatever its {@link HandlerThread}, with the current local player. If the connection has closed it decodes
     * nothing and runs no handler. With still no local player or no registry access it disconnects and runs no
     * handler. The copy is released when this task runs, on every path. A task dropped on disconnect
     * ({@code Minecraft#clearLevel} drops every queued task) never runs, and leaves its unpooled heap copy to the
     * garbage collector.
     */
    private void receiveOnClientMain(NamespaceChannel channel, ByteBuf copy, Connection connection) {
        try {
            if (!connection.isConnected()) {
                if (DEBUG) {
                    SeamKit.LOGGER.debug("Not handling a deferred packet on {}: the connection has closed",
                            channel.name());
                }
                return;
            }
            Player player = ForgeClientNetwork.localPlayer();
            Optional<RegistryAccess> access = Services.PLATFORM.currentRegistryAccess();
            if (player == null || access.isEmpty()) {
                connection.disconnect(Component.literal(notReadyText(channel, copy, PacketFlow.CLIENTBOUND)));
                return;
            }
            PayloadWire.Decoded decoded =
                    decodeOrDisconnect(channel, copy, PacketFlow.CLIENTBOUND, access, connection::disconnect);
            if (decoded != null) {
                handle(decoded, new ForgePayloadContext(PacketFlow.CLIENTBOUND, player, connection));
            }
        } finally {
            copy.release();
        }
    }

    /**
     * Decodes a packet. On a decode failure, or with no registry access, it disconnects with the kit's text.
     *
     * @param arriving the direction the packet arrived in
     * @param disconnect closes the connection the packet came on with a reason
     * @return the decoded payload, or null after disconnecting
     */
    @Nullable
    private static PayloadWire.Decoded decodeOrDisconnect(NamespaceChannel channel, ByteBuf data, PacketFlow arriving,
            Optional<RegistryAccess> access, Consumer<Component> disconnect) {
        if (access.isEmpty()) {
            // An exception here would reach netty through the event bus (which rethrows after its handler) and close
            // the connection with Minecraft's generic "Internal Exception" text, so the kit disconnects with its own
            // message.
            disconnect.accept(Component.literal(notReadyText(channel, data, arriving)));
            return null;
        }
        try {
            return PayloadWire.decode(data, channel.registrations(), arriving, access.get());
        } catch (PayloadWire.UnreadablePayloadException e) {
            disconnect.accept(Component.literal(
                    NetworkMessages.unreadablePayload(channel.namespace(), e.id(), e.index(), e.reason())));
            return null;
        }
    }

    /** The disconnect text for a packet that arrived before this side could read payloads. */
    private static String notReadyText(NamespaceChannel channel, ByteBuf data, PacketFlow arriving) {
        int index = PayloadWire.peekIndex(data);
        if (index < 0) {
            return NetworkMessages.unreadablePayload(channel.namespace(), null, index, PayloadWire.EMPTY_REASON);
        }
        List<PayloadRegistration<?>> registrations = channel.registrations();
        ResourceLocation id = index < registrations.size() ? registrations.get(index).type().id() : null;
        return NetworkMessages.arrivedBeforeReady(channel.namespace(), id, index, arriving);
    }

    /**
     * Runs a handler. An {@link Exception} it throws is logged at ERROR with the payload id and goes no further; an
     * {@link Error} is logged the same way and then rethrown.
     */
    private static void handle(PayloadWire.Decoded decoded, ForgePayloadContext context) {
        ResourceLocation id = decoded.registration().type().id();
        try {
            callHandler(decoded.registration(), decoded.payload(), context);
        } catch (Exception e) {
            SeamKit.LOGGER.error("The handler of Seam Kit payload {} threw", id, e);
        } catch (Error e) {
            SeamKit.LOGGER.error("The handler of Seam Kit payload {} threw an error; rethrowing it", id, e);
            throw e;
        }
    }

    /**
     * Throws unless this is a physical client.
     *
     * @param action what needs the client, for the message
     * @throws IllegalStateException on a dedicated server
     */
    private static void requirePhysicalClient(String action) {
        if (FMLEnvironment.dist != Dist.CLIENT) {
            throw new IllegalStateException("Seam Kit cannot " + action + ": this is a dedicated server, which has no "
                    + "client side");
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends CustomPacketPayload> void callHandler(PayloadRegistration<T> registration,
            CustomPacketPayload payload, ForgePayloadContext context) {
        // The payload came from this registration's own codec, so it is a T.
        IPayloadHandler<T> handler = registration.handler();
        handler.handle((T) payload, context);
    }

    /**
     * The server side of the join check: on a failure it logs {@link NetworkMessages#refusalLogLine} at INFO with the
     * player's profile name, then disconnects the player with the {@link JoinCheck} text. The line is the server log's
     * record of why: vanilla may log the disconnect without its reason. The client side of the check does not log.
     * The listener runs at {@code HIGHEST} priority and the disconnect is handled at once on the server thread, so the
     * player's {@code PlayerLoggedOutEvent} fires inside this {@code PlayerLoggedInEvent}, before the event's
     * lower-priority listeners run.
     */
    private void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        Connection connection = player.connection.connection;
        String failure = JoinCheck.firstFailure(localChannels(), namespace -> remoteVersion(connection,
                channels.get(namespace)), JoinCheck.Side.SERVER);
        if (failure != null) {
            SeamKit.LOGGER.info("{}", NetworkMessages.refusalLogLine(player.getGameProfile().getName(), failure));
            player.connection.disconnect(Component.literal(failure));
        }
    }

    /**
     * The client side of the join check.
     *
     * @param connection the connection to the server
     * @return the disconnect text, or empty when every channel passes
     */
    Optional<String> clientJoinFailure(Connection connection) {
        return Optional.ofNullable(JoinCheck.firstFailure(localChannels(), namespace -> remoteVersion(connection,
                channels.get(namespace)), JoinCheck.Side.CLIENT));
    }

    private List<JoinCheck.LocalChannel> localChannels() {
        List<JoinCheck.LocalChannel> local = new ArrayList<>();
        for (NamespaceChannel channel : channels.values()) {
            local.add(new JoinCheck.LocalChannel(channel.namespace(), channel.version(), channel.allOptional()));
        }
        return local;
    }

    private void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            synchronized (trackingLock) {
                tracking.computeIfAbsent(event.getTarget(),
                        entity -> Collections.newSetFromMap(new IdentityHashMap<>())).add(player);
            }
        }
    }

    private void onStopTracking(PlayerEvent.StopTracking event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            synchronized (trackingLock) {
                Set<ServerPlayer> players = tracking.get(event.getTarget());
                if (players != null) {
                    players.remove(player);
                    if (players.isEmpty()) {
                        tracking.remove(event.getTarget());
                    }
                }
            }
        }
    }

    private void clearTracking() {
        synchronized (trackingLock) {
            tracking.clear();
        }
    }
}
