package io.github.livingtablectrl.seamkit.network;

import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;

/**
 * The disconnect texts of Seam Kit networking. Internal: shared by the loader backends; not a stable API for other
 * mods.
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
     * The text shown when a received payload cannot be read.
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
     * @return the {@link #unreadablePayload} text with the reason {@code it arrived before the client had finished
     *     logging in (no local player or no registry access yet)} on the client, or {@code it arrived while the
     *     server had no registry access} on the server
     * @throws IllegalArgumentException if the index is negative
     */
    public static String arrivedBeforeReady(String namespace, @Nullable ResourceLocation id, int index,
            PacketFlow arriving) {
        Objects.requireNonNull(arriving, "arriving");
        if (index < 0) {
            throw new IllegalArgumentException("index must not be negative: " + index);
        }
        String reason = arriving == PacketFlow.CLIENTBOUND
                ? "it arrived before the client had finished logging in (no local player or no registry access yet)"
                : "it arrived while the server had no registry access";
        return unreadablePayload(namespace, id, index, reason);
    }

    private static String orMissing(@Nullable String version) {
        return version != null ? version : MISSING;
    }
}
