package io.github.livingtablectrl.seamkit.network;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;

/**
 * How {@link PacketDistributor} picks the players a payload goes to. Internal: not a stable API for other mods. Each
 * method returns a new list the caller may keep.
 */
public final class PayloadRecipients {
    private PayloadRecipients() {}

    /**
     * Every player in a level.
     *
     * @param level the level
     * @return its players
     */
    public static List<ServerPlayer> inDimension(ServerLevel level) {
        return new ArrayList<>(level.players());
    }

    /**
     * The players of a level within a radius of a point, by vanilla's rule for nearby sounds and effects: the squared
     * distance must be strictly less than the squared radius, so a player exactly at the radius is left out.
     *
     * @param level the level
     * @param excluded a player to leave out, or null
     * @param x the point's x
     * @param y the point's y
     * @param z the point's z
     * @param radius the radius
     * @return the players near the point
     */
    public static List<ServerPlayer> near(ServerLevel level, @Nullable ServerPlayer excluded, double x, double y,
            double z, double radius) {
        double radiusSquared = radius * radius;
        List<ServerPlayer> result = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (player != excluded && player.distanceToSqr(x, y, z) < radiusSquared) {
                result.add(player);
            }
        }
        return result;
    }

    /**
     * Every player on the server.
     *
     * @param server the server
     * @return its players
     */
    public static List<ServerPlayer> all(MinecraftServer server) {
        return new ArrayList<>(server.getPlayerList().getPlayers());
    }

    /**
     * The players whose clients have a chunk loaded (within their view distance).
     *
     * @param level the chunk's level
     * @param pos the chunk
     * @return the tracking players
     */
    public static List<ServerPlayer> trackingChunk(ServerLevel level, ChunkPos pos) {
        return new ArrayList<>(level.getChunkSource().chunkMap.getPlayers(pos, false));
    }

    /**
     * The players whose clients track an entity, from the loader's network backend, plus the entity itself when asked
     * and it is a player. No player appears twice.
     *
     * @param entity a server-side entity
     * @param includeSelf whether to add the entity when it is a player
     * @return the players
     * @throws IllegalArgumentException if the entity is not in a server level
     */
    public static List<ServerPlayer> trackingEntity(Entity entity, boolean includeSelf) {
        Objects.requireNonNull(entity, "entity");
        requireServerLevel(entity.level(), entity);
        Set<ServerPlayer> players = new LinkedHashSet<>(Payloads.backend().playersTracking(entity));
        if (includeSelf && entity instanceof ServerPlayer self) {
            players.add(self);
        }
        return new ArrayList<>(players);
    }

    /**
     * The guard both entity-tracking sends use: the entity must be in a server level.
     *
     * @param level the entity's level; typed {@code Object} so the guard can be tested with any value
     * @param entity the entity, for the message
     * @return the level as a server level
     * @throws IllegalArgumentException if the level is null or not a server level, naming its class
     */
    static ServerLevel requireServerLevel(@Nullable Object level, Object entity) {
        if (level instanceof ServerLevel server) {
            return server;
        }
        throw new IllegalArgumentException("Sending to the players tracking " + entity
                + " needs a server-side entity, but its level is "
                + (level == null ? "null" : level.getClass().getName()));
    }
}
