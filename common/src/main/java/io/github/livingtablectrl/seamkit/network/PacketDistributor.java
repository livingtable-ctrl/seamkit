package io.github.livingtablectrl.seamkit.network;

import io.github.livingtablectrl.seamkit.platform.NetworkBackend;
import io.github.livingtablectrl.seamkit.platform.RunningServer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;

/**
 * Sends payloads. Mirrors NeoForge 21.1's {@code PacketDistributor} static methods.
 *
 * <p>Every payload passed is checked before anything is sent: it must be registered, for the direction it is sent
 * in, or an {@link IllegalArgumentException} is thrown. Each payload is handed to the backend separately, in argument
 * order, for each recipient; both loader backends send each as its own packet (see
 * {@code NOTES/api-differences.md}). No recipients means nothing is handed over. The backends also skip a payload
 * for a peer that cannot read it, and size-check and encode every payload.
 */
public final class PacketDistributor {
    private PacketDistributor() {}

    /**
     * Sends payloads from the client to the server.
     *
     * @param payload the first payload
     * @param payloads more payloads
     * @throws IllegalArgumentException if a payload is not registered for serverbound sending
     */
    public static void sendToServer(CustomPacketPayload payload, CustomPacketPayload... payloads) {
        List<CustomPacketPayload> all = checked(PacketFlow.SERVERBOUND, payload, payloads);
        NetworkBackend backend = Payloads.backend();
        for (CustomPacketPayload each : all) {
            backend.sendToServer(each);
        }
    }

    /**
     * Sends payloads from the server to one player.
     *
     * @param player the player
     * @param payload the first payload
     * @param payloads more payloads
     * @throws IllegalArgumentException if a payload is not registered for clientbound sending
     */
    public static void sendToPlayer(ServerPlayer player, CustomPacketPayload payload, CustomPacketPayload... payloads) {
        Objects.requireNonNull(player, "player");
        List<CustomPacketPayload> all = checked(PacketFlow.CLIENTBOUND, payload, payloads);
        NetworkBackend backend = Payloads.backend();
        for (CustomPacketPayload each : all) {
            backend.sendToPlayer(player, each);
        }
    }

    /**
     * Sends payloads to every player in a level.
     *
     * @param level the level
     * @param payload the first payload
     * @param payloads more payloads
     * @throws IllegalArgumentException if a payload is not registered for clientbound sending
     */
    public static void sendToPlayersInDimension(ServerLevel level, CustomPacketPayload payload,
            CustomPacketPayload... payloads) {
        Objects.requireNonNull(level, "level");
        List<CustomPacketPayload> all = checked(PacketFlow.CLIENTBOUND, payload, payloads);
        dispatch(PayloadRecipients.inDimension(level), all);
    }

    /**
     * Sends payloads to the players of a level closer to a point than a radius (strictly).
     *
     * @param level the level
     * @param excluded a player to leave out, or null
     * @param x the point's x
     * @param y the point's y
     * @param z the point's z
     * @param radius the radius
     * @param payload the first payload
     * @param payloads more payloads
     * @throws IllegalArgumentException if a payload is not registered for clientbound sending
     */
    public static void sendToPlayersNear(ServerLevel level, @Nullable ServerPlayer excluded, double x, double y,
            double z, double radius, CustomPacketPayload payload, CustomPacketPayload... payloads) {
        Objects.requireNonNull(level, "level");
        List<CustomPacketPayload> all = checked(PacketFlow.CLIENTBOUND, payload, payloads);
        dispatch(PayloadRecipients.near(level, excluded, x, y, z, radius), all);
    }

    /**
     * Sends payloads to every player on the running server.
     *
     * @param payload the first payload
     * @param payloads more payloads
     * @throws IllegalArgumentException if a payload is not registered for clientbound sending
     * @throws IllegalStateException if no server is running
     */
    public static void sendToAllPlayers(CustomPacketPayload payload, CustomPacketPayload... payloads) {
        List<CustomPacketPayload> all = checked(PacketFlow.CLIENTBOUND, payload, payloads);
        MinecraftServer server = RunningServer.current().orElseThrow(() -> new IllegalStateException(
                "No server is running; clientbound payloads can only be sent from the server"));
        dispatch(PayloadRecipients.all(server), all);
    }

    /**
     * Sends payloads to the players whose clients track an entity, not the entity itself. Call it on the thread of
     * the entity's server: the tracking players are read from the server's chunk tracking, as vanilla does.
     *
     * @param entity a server-side entity
     * @param payload the first payload
     * @param payloads more payloads
     * @throws IllegalArgumentException if a payload is not registered for clientbound sending, or the entity is not
     *     server-side
     * @throws IllegalStateException if called off the thread of the entity's server
     */
    public static void sendToPlayersTrackingEntity(Entity entity, CustomPacketPayload payload,
            CustomPacketPayload... payloads) {
        Objects.requireNonNull(entity, "entity");
        List<CustomPacketPayload> all = checked(PacketFlow.CLIENTBOUND, payload, payloads);
        dispatch(PayloadRecipients.trackingEntity(entity, false), all);
    }

    /**
     * Sends payloads to the players whose clients track an entity, and to the entity itself if it is a player. Call
     * it on the thread of the entity's server: the tracking players are read from the server's chunk tracking, as
     * vanilla does.
     *
     * @param entity a server-side entity
     * @param payload the first payload
     * @param payloads more payloads
     * @throws IllegalArgumentException if a payload is not registered for clientbound sending, or the entity is not
     *     server-side
     * @throws IllegalStateException if called off the thread of the entity's server
     */
    public static void sendToPlayersTrackingEntityAndSelf(Entity entity, CustomPacketPayload payload,
            CustomPacketPayload... payloads) {
        Objects.requireNonNull(entity, "entity");
        List<CustomPacketPayload> all = checked(PacketFlow.CLIENTBOUND, payload, payloads);
        dispatch(PayloadRecipients.trackingEntity(entity, true), all);
    }

    /**
     * Sends payloads to the players whose clients have a chunk loaded.
     *
     * @param level the chunk's level
     * @param chunkPos the chunk
     * @param payload the first payload
     * @param payloads more payloads
     * @throws IllegalArgumentException if a payload is not registered for clientbound sending
     */
    public static void sendToPlayersTrackingChunk(ServerLevel level, ChunkPos chunkPos, CustomPacketPayload payload,
            CustomPacketPayload... payloads) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(chunkPos, "chunkPos");
        List<CustomPacketPayload> all = checked(PacketFlow.CLIENTBOUND, payload, payloads);
        dispatch(PayloadRecipients.trackingChunk(level, chunkPos), all);
    }

    /**
     * The one path every clientbound send to a group takes: each payload, in order, through the backend's
     * {@link NetworkBackend#sendToPlayers}. With no players nothing is called, not even the backend lookup.
     *
     * @param players the recipients
     * @param payloads the checked payloads, in argument order
     */
    static void dispatch(Collection<ServerPlayer> players, List<CustomPacketPayload> payloads) {
        dispatch(players, payloads, (recipients, payload) -> Payloads.backend().sendToPlayers(recipients, payload));
    }

    /**
     * Calls {@code send} once per payload, in order, with all recipients; never when there are no recipients.
     * Generic so the ordering can be tested without real players.
     *
     * @param recipients the recipients
     * @param payloads the payloads, in order
     * @param send sends one payload to all recipients
     * @param <P> the recipient type
     */
    static <P> void dispatch(Collection<P> recipients, List<CustomPacketPayload> payloads,
            BiConsumer<Collection<P>, CustomPacketPayload> send) {
        if (recipients.isEmpty()) {
            return;
        }
        for (CustomPacketPayload each : payloads) {
            send.accept(recipients, each);
        }
    }

    /** Collects the payloads in argument order, after checking that every one is registered for the direction. */
    private static List<CustomPacketPayload> checked(PacketFlow flow, CustomPacketPayload first,
            CustomPacketPayload[] rest) {
        Objects.requireNonNull(first, "payload");
        Objects.requireNonNull(rest, "payloads");
        List<CustomPacketPayload> all = new ArrayList<>(1 + rest.length);
        all.add(first);
        for (CustomPacketPayload each : rest) {
            all.add(Objects.requireNonNull(each, "payloads must not contain null"));
        }
        for (CustomPacketPayload each : all) {
            ResourceLocation id = each.type().id();
            PayloadRegistration<?> registration = Payloads.registration(id);
            if (registration == null || !registration.flows().contains(flow)) {
                throw new IllegalArgumentException("Payload " + id + " is not registered for "
                        + PayloadLimits.directionName(flow) + " sending");
            }
        }
        return all;
    }
}
