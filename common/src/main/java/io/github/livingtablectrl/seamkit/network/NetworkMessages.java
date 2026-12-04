package io.github.livingtablectrl.seamkit.network;

import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;

/**
 * The disconnect and error texts of Seam Kit networking. Internal: shared by the loader backends; not a stable API
 * for other mods.
 */
public final class NetworkMessages {
    /** Stands for the version of a side that does not have the channel. */
    private static final String MISSING = "missing";

    private NetworkMessages() {}

    /**
     * The text shown when the two sides' channel versions differ, or one side lacks the channel.
     *
     * @param namespace the channel's namespace
     * @param serverVersion the server's channel version, or null when the server lacks the channel
     * @param clientVersion the client's channel version, or null when the client lacks the channel
     * @return {@code Seam Kit channel '<namespace>' version mismatch: server <version>, client <version>. Install
     *     matching mod versions.}, where a missing side's version is the word {@code missing}
     */
    public static String versionMismatch(String namespace, @Nullable String serverVersion,
            @Nullable String clientVersion) {
        Objects.requireNonNull(namespace, "namespace");
        return "Seam Kit channel '" + namespace + "' version mismatch: server " + orMissing(serverVersion)
                + ", client " + orMissing(clientVersion) + ". Install matching mod versions.";
    }

    /**
     * The text shown when a received payload on a namespace channel (the Forge backend) cannot be read.
     *
     * @param namespace the channel's namespace
     * @param id the payload id, or null when the index names no payload
     * @param index the payload index read from the packet, or a negative number when the packet held none
     * @param reason why it cannot be read
     * @return {@code Seam Kit could not read payload <id> on channel '<namespace>:seamkit': <reason>}, with
     *     {@code #<index>} in place of the id when the id is null, or {@code (no index)} when the index is negative
     */
    public static String unreadablePayload(String namespace, @Nullable ResourceLocation id, int index,
            String reason) {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(reason, "reason");
        String payload = id != null ? id.toString() : index >= 0 ? "#" + index : "(no index)";
        return "Seam Kit could not read payload " + payload + " on channel '" + namespace + ":seamkit': " + reason;
    }

    /**
     * The text shown when a payload arrives before the receiving side can read payloads: on the client before it has
     * finished logging in (no local player or no registry access yet), on the server while it has no registry access.
     *
     * @param namespace the channel's namespace
     * @param id the payload id, or null when the index names no payload
     * @param index the payload index read from the packet, 0 to 255
     * @param arriving the direction the payload arrived in: {@link PacketFlow#CLIENTBOUND} on the client
     * @return the {@link #unreadablePayload(String, ResourceLocation, int, String)} text with the
     *     {@link #arrivedBeforeReadyReason} reason
     * @throws IllegalArgumentException if the index is negative
     */
    public static String arrivedBeforeReady(String namespace, @Nullable ResourceLocation id, int index,
            PacketFlow arriving) {
        Objects.requireNonNull(arriving, "arriving");
        if (index < 0) {
            throw new IllegalArgumentException("index must not be negative: " + index);
        }
        return unreadablePayload(namespace, id, index, arrivedBeforeReadyReason(arriving));
    }

    /**
     * Why a payload that arrived before the receiving side could read payloads was not read.
     *
     * @param arriving the direction the payload arrived in: {@link PacketFlow#CLIENTBOUND} on the client
     * @return {@code it arrived before the client had finished logging in (no local player or no registry access
     *     yet)} on the client, or {@code it arrived while the server had no registry access} on the server
     */
    public static String arrivedBeforeReadyReason(PacketFlow arriving) {
        Objects.requireNonNull(arriving, "arriving");
        return arriving == PacketFlow.CLIENTBOUND
                ? "it arrived before the client had finished logging in (no local player or no registry access yet)"
                : "it arrived while the server had no registry access";
    }

    /**
     * The text shown when a received payload that travels on its own id (the Fabric backend) cannot be read.
     *
     * @param id the payload id
     * @param reason why it cannot be read
     * @return {@code Seam Kit could not read payload <id>: <reason>}
     */
    public static String unreadablePayload(ResourceLocation id, String reason) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(reason, "reason");
        return "Seam Kit could not read payload " + id + ": " + reason;
    }

    /**
     * The text shown when the login-phase version check (the Fabric backend) throws while deciding a login.
     *
     * @param namespace the namespace whose reply was being recorded
     * @param cause what was thrown
     * @return {@code Seam Kit could not check the channel versions for '<namespace>': <class of cause>. Report this
     *     to the mod author.}
     */
    public static String versionCheckFailed(String namespace, Throwable cause) {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(cause, "cause");
        return "Seam Kit could not check the channel versions for '" + namespace + "': " + cause.getClass().getName()
                + ". Report this to the mod author.";
    }

    /**
     * The line the server logs at INFO, right before its join check disconnects a connection: the same text for both
     * loaders, so a server log shows why a player was refused even when vanilla logs the disconnect without its
     * reason.
     *
     * @param name who was refused, used verbatim: on Forge the player's profile name; on Fabric's login phase the
     *     login's user name ({@code ServerLoginPacketListenerImpl#getUserName}: the game profile and the address, or
     *     the address alone)
     * @param text the disconnect text the connection is refused with
     * @return {@code Seam Kit refused <name>: <text>}
     */
    public static String refusalLogLine(String name, String text) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(text, "text");
        return "Seam Kit refused " + name + ": " + text;
    }

    /**
     * The error text when a backend is asked for the players tracking an entity off the server thread.
     *
     * @return {@code Seam Kit reads the players tracking an entity from the server's chunk tracking, which only the
     *     server thread may use: call it on the server thread, for example from a MAIN handler or enqueueWork}
     */
    public static String trackingOffServerThread() {
        return "Seam Kit reads the players tracking an entity from the server's chunk tracking, which only the server "
                + "thread may use: call it on the server thread, for example from a MAIN handler or enqueueWork";
    }

    private static String orMissing(@Nullable String version) {
        return version != null ? version : MISSING;
    }
}
