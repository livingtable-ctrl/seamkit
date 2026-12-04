package io.github.livingtablectrl.seamkit.fabric;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.livingtablectrl.seamkit.network.JoinCheck;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

/** The Fabric login-phase version exchange: its encoding, its decision rule (R180) and the login's wait (R194). */
class VersionHandshakeTest {
    private static final String SERVER_A = "1-aaaaaaaa";
    private static final String SERVER_B = "2-bbbbbbbb";
    private static final List<JoinCheck.LocalChannel> LOCAL = List.of(
            new JoinCheck.LocalChannel("alpha", SERVER_A, false),
            new JoinCheck.LocalChannel("beta", SERVER_B, true));

    /** A version written the way the other side writes it: a var-int length, then the UTF-8 bytes. */
    private static ByteBuf utf(String text) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        buf.writeVarInt(bytes.length);
        buf.writeBytes(bytes);
        return buf;
    }

    @Test
    void versionRoundTrips() {
        FriendlyByteBuf written = VersionHandshake.write(SERVER_A);
        byte[] expected = new byte[1 + SERVER_A.length()];
        expected[0] = (byte) SERVER_A.length();
        System.arraycopy(SERVER_A.getBytes(StandardCharsets.US_ASCII), 0, expected, 1, SERVER_A.length());
        byte[] actual = new byte[written.readableBytes()];
        written.getBytes(written.readerIndex(), actual);
        assertArrayEquals(expected, actual, "a var-int length, then the bytes");
        assertEquals(SERVER_A, VersionHandshake.read(written));
        assertEquals(0, written.readableBytes(), "the whole reply is read");

        String longest = "v".repeat(VersionHandshake.MAX_LENGTH);
        assertEquals(longest, VersionHandshake.read(VersionHandshake.write(longest)));
        assertEquals(longest, VersionHandshake.read(utf(longest)));
    }

    @Test
    void malformedReplyReadsAsUnreadable() {
        assertEquals(VersionHandshake.UNREADABLE, VersionHandshake.read(Unpooled.buffer()), "an empty reply");
        ByteBuf truncated = utf(SERVER_A);
        truncated.writerIndex(truncated.writerIndex() - 3);
        assertEquals(VersionHandshake.UNREADABLE, VersionHandshake.read(truncated), "a truncated string");
        String tooLong = "v".repeat(VersionHandshake.MAX_LENGTH + 1);
        assertEquals(VersionHandshake.UNREADABLE, VersionHandshake.read(utf(tooLong)),
                "a string longer than " + VersionHandshake.MAX_LENGTH);
    }

    @Test
    void trailingBytesReadAsUnreadable() {
        ByteBuf reply = utf(SERVER_A);
        reply.writeByte(0);
        assertEquals(VersionHandshake.UNREADABLE, VersionHandshake.read(reply));
    }

    @Test
    void decidesOnlyWhenEveryNamespaceAnswered() {
        // Both answer with the server's versions: the login passes, but only after the second reply.
        VersionHandshake.Replies matching = new VersionHandshake.Replies(LOCAL);
        assertNull(matching.answer("alpha", true, utf(SERVER_A)), "no decision after the first reply");
        VersionHandshake.Decision passed = matching.answer("beta", true, utf(SERVER_B));
        assertNotNull(passed, "a decision after the last reply");
        assertNull(passed.failure());
        assertNull(matching.answer("beta", true, utf(SERVER_B)), "nothing after the decision");

        // A wrong version of alpha fails with both versions named, whatever order the replies come in.
        VersionHandshake.Replies wrong = new VersionHandshake.Replies(LOCAL);
        assertNull(wrong.answer("beta", true, utf(SERVER_B)));
        assertNull(wrong.answer("gamma", true, utf("9-99999999")), "a namespace that is not local is ignored");
        assertNull(wrong.answer("beta", false, Unpooled.buffer()), "a second reply for a namespace is ignored");
        VersionHandshake.Decision failed = wrong.answer("alpha", true, utf("1-00000000"));
        assertNotNull(failed);
        assertEquals("Seam Kit channel 'alpha' version mismatch: server 1-aaaaaaaa, client 1-00000000. "
                + "Install matching mod versions.", failed.failure());

        // Not understood reads as absent: fatal for alpha (required), allowed for beta (all optional).
        VersionHandshake.Replies missingRequired = new VersionHandshake.Replies(LOCAL);
        assertNull(missingRequired.answer("alpha", false, Unpooled.buffer()));
        VersionHandshake.Decision missing = missingRequired.answer("beta", true, utf(SERVER_B));
        assertNotNull(missing);
        assertEquals("Seam Kit channel 'alpha' version mismatch: server 1-aaaaaaaa, client missing. "
                + "Install matching mod versions.", missing.failure());

        VersionHandshake.Replies missingOptional = new VersionHandshake.Replies(LOCAL);
        assertNull(missingOptional.answer("alpha", true, utf(SERVER_A)));
        VersionHandshake.Decision allowed = missingOptional.answer("beta", false, Unpooled.buffer());
        assertNotNull(allowed);
        assertNull(allowed.failure(), "a missing all-optional namespace is allowed");

        // A malformed reply reads as the version "unreadable", which the text names.
        VersionHandshake.Replies malformed = new VersionHandshake.Replies(LOCAL);
        assertNull(malformed.answer("alpha", true, Unpooled.buffer()));
        VersionHandshake.Decision unreadable = malformed.answer("beta", true, utf(SERVER_B));
        assertNotNull(unreadable);
        assertEquals("Seam Kit channel 'alpha' version mismatch: server 1-aaaaaaaa, client unreadable. "
                + "Install matching mod versions.", unreadable.failure());
    }

    @Test
    void futureCompletesOnlyAfterDecision() {
        // A login that passes: held until the second reply, then released with no disconnect.
        List<Future<?>> waits = new ArrayList<>();
        List<String> disconnects = new ArrayList<>();
        List<String> refusals = new ArrayList<>();
        VersionHandshake.Replies passing = VersionHandshake.Replies.start(LOCAL, waits::add);
        assertEquals(1, waits.size(), "the login's wait is handed to the synchronizer");
        Future<?> wait = waits.get(0);
        assertSame(passing.released(), wait);
        assertFalse(wait.isDone(), "the login is held from the start");
        assertNull(passing.receive("alpha", true, utf(SERVER_A), refusals::add, disconnects::add));
        assertFalse(wait.isDone(), "the login is still held after the first of two replies");
        assertNotNull(passing.receive("beta", true, utf(SERVER_B), refusals::add, disconnects::add));
        assertTrue(wait.isDone(), "the login is released after the decision");
        assertTrue(disconnects.isEmpty(), "a passing login is not disconnected");
        assertTrue(refusals.isEmpty(), "a passing login is not reported as refused");

        // A login that fails: disconnected with the text, and released only after that.
        List<Future<?>> failingWaits = new ArrayList<>();
        VersionHandshake.Replies failing = VersionHandshake.Replies.start(LOCAL, failingWaits::add);
        assertNull(failing.receive("beta", true, utf(SERVER_B), refusals::add, disconnects::add));
        assertFalse(failingWaits.get(0).isDone(), "still held after the first of two replies");
        assertNotNull(failing.receive("alpha", true, utf("1-00000000"), refusals::add, text -> {
            assertFalse(failingWaits.get(0).isDone(), "the login is disconnected before it is released");
            assertEquals(List.of(text), refusals, "the refusal is reported, once, before the disconnect");
            disconnects.add(text);
        }));
        assertTrue(failingWaits.get(0).isDone(), "the login is released after a failing decision");
        assertEquals(List.of("Seam Kit channel 'alpha' version mismatch: server 1-aaaaaaaa, client 1-00000000. "
                + "Install matching mod versions."), disconnects);
        assertEquals(disconnects, refusals, "the refusal is reported with the disconnect text");

        // A disconnect that throws still releases the login.
        List<Future<?>> throwingWaits = new ArrayList<>();
        VersionHandshake.Replies throwing = VersionHandshake.Replies.start(LOCAL, throwingWaits::add);
        assertNull(throwing.receive("alpha", false, Unpooled.buffer(), refusals::add, disconnects::add));
        assertThrows(IllegalStateException.class,
                () -> throwing.receive("beta", true, utf(SERVER_B), refusals::add, text -> {
                    throw new IllegalStateException("disconnect failed");
                }));
        assertTrue(throwingWaits.get(0).isDone(), "a throwing decision still releases the login");

        // A login that closes before it is decided is released by release().
        List<Future<?>> closedWaits = new ArrayList<>();
        VersionHandshake.Replies closed = VersionHandshake.Replies.start(LOCAL, closedWaits::add);
        assertFalse(closedWaits.get(0).isDone());
        closed.release();
        assertTrue(closedWaits.get(0).isDone(), "a closed login's wait is released");
    }

    // R203: when recording the deciding reply throws, the login is disconnected with the kit's text first, then
    // released, then the exception goes on; it is never released undecided while still open.
    @Test
    void decisionThrowsDisconnectsBeforeRelease() {
        List<Future<?>> waits = new ArrayList<>();
        List<String> disconnects = new ArrayList<>();
        List<String> refusals = new ArrayList<>();
        VersionHandshake.Replies replies = VersionHandshake.Replies.start(LOCAL, waits::add);
        assertNull(replies.receive("alpha", true, utf(SERVER_A), refusals::add, disconnects::add));
        IllegalStateException broken = new IllegalStateException("broken buffer");
        // A reply whose buffer fails when asked whether bytes are left, after its string was read.
        FriendlyByteBuf data = new FriendlyByteBuf(utf(SERVER_B)) {
            @Override
            public boolean isReadable() {
                throw broken;
            }
        };
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> replies.receive("beta", true, data, refusals::add, text -> {
                    assertFalse(waits.get(0).isDone(), "the login is disconnected before it is released");
                    disconnects.add(text);
                }));
        assertSame(broken, thrown, "the exception goes on unchanged");
        assertEquals(List.of("Seam Kit could not check the channel versions for 'beta': "
                + "java.lang.IllegalStateException. Report this to the mod author."), disconnects);
        assertTrue(waits.get(0).isDone(), "the login is released after the disconnect");
        assertTrue(refusals.isEmpty(), "a check that threw is not reported as a refusal: " + refusals);
    }

    // R203 / R210: when recording the deciding reply throws and the disconnect then throws too, the login is still
    // released, and the decision's exception reaches the caller with the disconnect's failure suppressed in it.
    @Test
    void decisionAndDisconnectThrowStillReleases() {
        List<Future<?>> waits = new ArrayList<>();
        List<String> disconnects = new ArrayList<>();
        List<String> refusals = new ArrayList<>();
        VersionHandshake.Replies replies = VersionHandshake.Replies.start(LOCAL, waits::add);
        assertNull(replies.receive("alpha", true, utf(SERVER_A), refusals::add, disconnects::add));
        IllegalStateException broken = new IllegalStateException("broken buffer");
        FriendlyByteBuf data = new FriendlyByteBuf(utf(SERVER_B)) {
            @Override
            public boolean isReadable() {
                throw broken;
            }
        };
        IllegalStateException refused = new IllegalStateException("disconnect failed");
        List<String> calls = new ArrayList<>();
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> replies.receive("beta", true, data, refusals::add, text -> {
                    calls.add(text);
                    if (calls.size() == 1) {
                        throw refused;
                    }
                }));
        assertSame(broken, thrown, "the decision's exception reaches the caller");
        assertEquals(List.of(refused), List.of(thrown.getSuppressed()), "the disconnect's failure is suppressed in it");
        assertEquals(List.of("Seam Kit could not check the channel versions for 'beta': "
                + "java.lang.IllegalStateException. Report this to the mod author."), calls,
                "the disconnect is tried once, with the kit's text");
        assertTrue(waits.get(0).isDone(), "the login is released even though the disconnect threw");
        assertTrue(refusals.isEmpty(), "a check that threw is not reported as a refusal: " + refusals);
    }

    // R273 / R275: the refusal callback (the backend logs the refusal line there) runs once, with the disconnect text,
    // right before the disconnect, and only for a refusal; never for a passing login, and never on the
    // versionCheckFailed path, where the check itself threw.
    @Test
    void refusalIsReportedOnlyForARefusal() {
        List<String> events = new ArrayList<>();
        VersionHandshake.Replies refused = VersionHandshake.Replies.start(LOCAL, wait -> {});
        assertNull(refused.receive("beta", true, utf(SERVER_B), text -> events.add("refused " + text),
                text -> events.add("disconnect " + text)));
        assertNotNull(refused.receive("alpha", false, Unpooled.buffer(), text -> events.add("refused " + text),
                text -> events.add("disconnect " + text)));
        String missing = "Seam Kit channel 'alpha' version mismatch: server 1-aaaaaaaa, client missing. "
                + "Install matching mod versions.";
        assertEquals(List.of("refused " + missing, "disconnect " + missing), events);

        events.clear();
        VersionHandshake.Replies passing = VersionHandshake.Replies.start(LOCAL, wait -> {});
        assertNull(passing.receive("alpha", true, utf(SERVER_A), text -> events.add("refused " + text),
                text -> events.add("disconnect " + text)));
        assertNotNull(passing.receive("beta", false, Unpooled.buffer(), text -> events.add("refused " + text),
                text -> events.add("disconnect " + text)));
        assertEquals(List.of(), events, "a passing login is neither refused nor disconnected");

        VersionHandshake.Replies throwing = VersionHandshake.Replies.start(LOCAL, wait -> {});
        assertNull(throwing.receive("alpha", true, utf(SERVER_A), text -> events.add("refused " + text),
                text -> events.add("disconnect " + text)));
        FriendlyByteBuf data = new FriendlyByteBuf(utf(SERVER_B)) {
            @Override
            public boolean isReadable() {
                throw new IllegalStateException("broken buffer");
            }
        };
        assertThrows(IllegalStateException.class, () -> throwing.receive("beta", true, data,
                text -> events.add("refused " + text), text -> events.add("disconnect " + text)));
        assertEquals(List.of("disconnect Seam Kit could not check the channel versions for 'beta': "
                + "java.lang.IllegalStateException. Report this to the mod author."), events,
                "a check that threw disconnects with its own text and is not reported as a refusal");
    }
}
