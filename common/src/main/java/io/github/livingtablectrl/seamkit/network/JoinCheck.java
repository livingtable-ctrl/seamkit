package io.github.livingtablectrl.seamkit.network;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import javax.annotation.Nullable;

/**
 * The join-time rule for Seam Kit channels. Internal: shared by the loader backends; not a stable API for other mods.
 *
 * <p>For each local namespace, in namespace order: equal versions pass; a remote without the channel passes only
 * when every payload of the namespace is optional; anything else fails, including a different version of an
 * all-optional namespace. The first failure gives the disconnect text.
 */
public final class JoinCheck {
    private JoinCheck() {}

    /** The side that runs the check: its versions are the local ones. */
    public enum Side {
        /** The server checks a joining client. */
        SERVER,
        /** The client checks the server it joins. */
        CLIENT
    }

    /**
     * One local channel.
     *
     * @param namespace the namespace
     * @param version the hashed channel version
     * @param allOptional whether every payload of the namespace is optional
     */
    public record LocalChannel(String namespace, String version, boolean allOptional) {
        /**
         * Creates a local channel.
         *
         * @param namespace the namespace
         * @param version the hashed channel version
         * @param allOptional whether every payload of the namespace is optional
         * @throws NullPointerException if the namespace or version is null
         */
        public LocalChannel {
            Objects.requireNonNull(namespace, "namespace");
            Objects.requireNonNull(version, "version");
        }
    }

    /**
     * Runs the check.
     *
     * @param local the local channels, in any order; they are checked in namespace order
     * @param remoteVersion the remote's version of a namespace's channel, or null when the remote lacks it
     * @param localSide the side running the check, which decides which version is the server's in the text
     * @return the {@link NetworkMessages#versionMismatch} text of the first failing namespace, or null when all pass
     */
    @Nullable
    public static String firstFailure(List<LocalChannel> local, Function<String, String> remoteVersion,
            Side localSide) {
        Objects.requireNonNull(remoteVersion, "remoteVersion");
        Objects.requireNonNull(localSide, "localSide");
        List<LocalChannel> sorted = new ArrayList<>(local);
        sorted.sort(Comparator.comparing(LocalChannel::namespace));
        for (LocalChannel channel : sorted) {
            String remote = remoteVersion.apply(channel.namespace());
            boolean passes = channel.version().equals(remote) || (remote == null && channel.allOptional());
            if (!passes) {
                return localSide == Side.SERVER
                        ? NetworkMessages.versionMismatch(channel.namespace(), channel.version(), remote)
                        : NetworkMessages.versionMismatch(channel.namespace(), remote, channel.version());
            }
        }
        return null;
    }
}
