package io.github.livingtablectrl.seamkit.fabric;

import io.github.livingtablectrl.seamkit.network.JoinCheck;
import io.github.livingtablectrl.seamkit.network.NetworkMessages;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.network.FriendlyByteBuf;

/**
 * The version exchange of the Fabric login phase. Internal: used by the Fabric network backend; not a stable API for
 * other mods.
 *
 * <p>Each side sends its hashed version of a namespace as one string: a var-int byte length, then the UTF-8 bytes
 * (vanilla's {@code FriendlyByteBuf#writeUtf}), at most {@value #MAX_LENGTH} characters. Data that cannot be read
 * that way, or that has bytes left over, reads as the version {@value #UNREADABLE}. No namespace has that version
 * (every hashed version holds a {@code -}), so it never matches, and the mismatch text names it.
 */
public final class VersionHandshake {
    /** The longest version read, in characters. */
    public static final int MAX_LENGTH = 256;
    /** The version that data which cannot be read stands for. */
    public static final String UNREADABLE = "unreadable";

    private VersionHandshake() {}

    /**
     * Writes a version into a fresh heap buffer.
     *
     * @param version the version, at most {@value #MAX_LENGTH} characters
     * @return the buffer, its reader index at 0
     * @throws io.netty.handler.codec.EncoderException if the version is longer than {@value #MAX_LENGTH} characters
     */
    public static FriendlyByteBuf write(String version) {
        Objects.requireNonNull(version, "version");
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeUtf(version, MAX_LENGTH);
        return buf;
    }

    /**
     * Reads a version, consuming the data's readable bytes.
     *
     * @param data the data of a reply or query
     * @return the version; {@value #UNREADABLE} when the data does not hold exactly one string of at most
     *     {@value #MAX_LENGTH} characters
     */
    public static String read(ByteBuf data) {
        Objects.requireNonNull(data, "data");
        FriendlyByteBuf buf = new FriendlyByteBuf(data);
        String version;
        try {
            version = buf.readUtf(MAX_LENGTH);
        } catch (RuntimeException e) {
            return UNREADABLE;
        }
        return buf.isReadable() ? UNREADABLE : version;
    }

    /**
     * The outcome of the version check of one login.
     *
     * @param failure the {@link JoinCheck} disconnect text, or null when every namespace passed
     */
    public record Decision(@Nullable String failure) {}

    /**
     * Collects one login's replies, one per local namespace, and decides once every namespace has answered. Thread
     * safe: replies arrive on network threads.
     *
     * <p>Each instance holds one future, the login's wait: it completes once the login is decided (or released
     * without a decision, when the login closes first). Fabric does not accept a login while a future handed to the
     * login's synchronizer is not done, so a login is never accepted between its last reply and the kit's decision.
     */
    public static final class Replies {
        private final List<JoinCheck.LocalChannel> local;
        private final Set<String> expected = new HashSet<>();
        /** Per answered namespace, the remote's version; null for a reply that was not understood. */
        private final Map<String, String> versions = new HashMap<>();
        private final CompletableFuture<Void> released = new CompletableFuture<>();
        private boolean decided;

        /**
         * Starts collecting. The login's wait is not handed to anything: use {@link #start} for a real login.
         *
         * @param local the server's namespaces; each must answer once
         */
        public Replies(List<JoinCheck.LocalChannel> local) {
            this.local = List.copyOf(local);
            for (JoinCheck.LocalChannel channel : this.local) {
                expected.add(channel.namespace());
            }
        }

        /**
         * Starts collecting one login's replies, and hands the login's wait to {@code waitFor} (Fabric's login
         * synchronizer), so the login is held until it is decided.
         *
         * @param local the server's namespaces; each must answer once
         * @param waitFor receives the login's wait, which is not done yet
         * @return the replies
         */
        public static Replies start(List<JoinCheck.LocalChannel> local, Consumer<? super Future<?>> waitFor) {
            Replies replies = new Replies(local);
            waitFor.accept(replies.released);
            return replies;
        }

        /**
         * The login's wait: done once the login has been decided or released.
         *
         * @return the future; it only ever completes normally
         */
        public Future<?> released() {
            return released;
        }

        /** Releases the login without a decision (it closed first). Does nothing once released. */
        public void release() {
            released.complete(null);
        }

        /**
         * Records one namespace's reply, as {@link #answer} does. When the reply decides the login, a failure text is
         * handed first to {@code refused} and then to {@code disconnect}, and then the login is released. If
         * recording the reply, deciding, {@code refused} or disconnecting throws, the login is first handed to
         * {@code disconnect} with {@link NetworkMessages#versionCheckFailed}, then released, and then the exception
         * goes on; so an undecided login is closed before it is released. {@code refused} sees only the refusals the
         * check decided, never the {@code versionCheckFailed} text.
         *
         * @param namespace the namespace whose query was answered
         * @param understood whether the remote understood the query
         * @param data the reply's data, read only when understood
         * @param refused told the failure text of a refused login, right before the login is disconnected with it (the
         *     backend logs {@link NetworkMessages#refusalLogLine} there)
         * @param disconnect closes the login with a text
         * @return the decision when this reply decided the login; null otherwise
         */
        @Nullable
        public Decision receive(String namespace, boolean understood, ByteBuf data, Consumer<String> refused,
                Consumer<String> disconnect) {
            Decision decision;
            try {
                decision = answer(namespace, understood, data);
                if (decision != null && decision.failure() != null) {
                    refused.accept(decision.failure());
                    disconnect.accept(decision.failure());
                }
            } catch (RuntimeException | Error e) {
                try {
                    disconnect.accept(NetworkMessages.versionCheckFailed(namespace, e));
                } catch (RuntimeException | Error again) {
                    e.addSuppressed(again);
                } finally {
                    release();
                }
                throw e;
            }
            if (decision != null) {
                release();
            }
            return decision;
        }

        /**
         * Records one namespace's reply. A reply for a namespace that is not local, or that has already answered, and
         * any reply after the decision, are ignored.
         *
         * @param namespace the namespace whose query was answered
         * @param understood whether the remote understood the query; a reply that was not understood (a vanilla
         *     client, or one without the namespace) reads as the namespace being absent
         * @param data the reply's data, read only when understood
         * @return the decision when this reply was the last one missing, as {@link JoinCheck#firstFailure} on the
         *     server's side gives it; null otherwise
         */
        @Nullable
        public synchronized Decision answer(String namespace, boolean understood, ByteBuf data) {
            Objects.requireNonNull(namespace, "namespace");
            if (decided || !expected.contains(namespace) || versions.containsKey(namespace)) {
                return null;
            }
            versions.put(namespace, understood ? read(data) : null);
            if (versions.size() < expected.size()) {
                return null;
            }
            decided = true;
            return new Decision(JoinCheck.firstFailure(local, versions::get, JoinCheck.Side.SERVER));
        }
    }
}
