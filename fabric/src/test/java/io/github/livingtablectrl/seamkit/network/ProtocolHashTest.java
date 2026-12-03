package io.github.livingtablectrl.seamkit.network;

import static io.github.livingtablectrl.seamkit.network.NetworkTestSupport.NOOP;
import static io.github.livingtablectrl.seamkit.network.NetworkTestSupport.codec;
import static io.github.livingtablectrl.seamkit.network.NetworkTestSupport.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.livingtablectrl.seamkit.network.NetworkTestSupport.Sample;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import net.minecraft.network.protocol.PacketFlow;
import org.junit.jupiter.api.Test;

/** The protocol version text and hash (R121). */
class ProtocolHashTest {
    private static final Set<PacketFlow> S = EnumSet.of(PacketFlow.SERVERBOUND);
    private static final Set<PacketFlow> C = EnumSet.of(PacketFlow.CLIENTBOUND);
    private static final Set<PacketFlow> SC = EnumSet.of(PacketFlow.SERVERBOUND, PacketFlow.CLIENTBOUND);

    private static PayloadRegistration<Sample> reg(String id, Set<PacketFlow> flows, HandlerThread thread,
            boolean optional) {
        String[] parts = id.split(":");
        CustomPacketPayload.Type<Sample> type = type(parts[0], parts[1]);
        return new PayloadRegistration<>(type, codec(type), NOOP, flows, thread, optional);
    }

    private static PayloadRegistration<Sample> reg(String id, Set<PacketFlow> flows, boolean optional) {
        return reg(id, flows, HandlerThread.MAIN, optional);
    }

    private static List<PayloadRegistration<?>> base() {
        List<PayloadRegistration<?>> regs = new ArrayList<>();
        regs.add(reg("demo:alpha", S, false));
        regs.add(reg("demo:beta", C, true));
        regs.add(reg("demo:gamma", SC, false));
        return regs;
    }

    @Test
    void sameSetSameVersion() {
        List<PayloadRegistration<?>> forward = base();
        List<PayloadRegistration<?>> reversed = new ArrayList<>(forward);
        Collections.reverse(reversed);
        List<PayloadRegistration<?>> shuffled = List.of(forward.get(1), forward.get(2), forward.get(0));
        String version = ProtocolHash.versionFor("1", forward);
        assertEquals(version, ProtocolHash.versionFor("1", reversed));
        assertEquals(version, ProtocolHash.versionFor("1", shuffled));
    }

    @Test
    void differentPayloadSetsGiveDifferentVersions() {
        String version = ProtocolHash.versionFor("1", base());

        List<PayloadRegistration<?>> added = base();
        added.add(reg("demo:delta", S, false));
        assertNotEquals(version, ProtocolHash.versionFor("1", added), "adding a payload");

        List<PayloadRegistration<?>> flipped = base();
        flipped.set(0, reg("demo:alpha", C, false));
        assertNotEquals(version, ProtocolHash.versionFor("1", flipped), "flipping a direction");

        List<PayloadRegistration<?>> both = base();
        both.set(0, reg("demo:alpha", SC, false));
        assertNotEquals(version, ProtocolHash.versionFor("1", both), "adding the other direction");

        List<PayloadRegistration<?>> optional = base();
        optional.set(0, reg("demo:alpha", S, true));
        assertNotEquals(version, ProtocolHash.versionFor("1", optional), "flipping optional");

        List<PayloadRegistration<?>> renamed = base();
        renamed.set(0, reg("demo:alpha2", S, false));
        assertNotEquals(version, ProtocolHash.versionFor("1", renamed), "renaming an id");

        List<PayloadRegistration<?>> threaded = base();
        threaded.set(0, reg("demo:alpha", S, HandlerThread.NETWORK, false));
        assertEquals(version, ProtocolHash.versionFor("1", threaded), "the handler thread is not hashed");

        assertNotEquals(version, ProtocolHash.versionFor("2", base()), "the mod's protocol version");
    }

    @Test
    void formatIsVersionDashEightHex() {
        String version = ProtocolHash.versionFor("1", base());
        assertTrue(version.matches("^1-[0-9a-f]{8}$"), version);
        assertTrue(ProtocolHash.versionFor("1", List.of()).matches("^1-[0-9a-f]{8}$"));
    }

    @Test
    void hashMatchesSpecifiedLines() throws NoSuchAlgorithmException {
        // Listed out of order on purpose: the text is sorted by id.
        List<PayloadRegistration<?>> regs = List.of(
                reg("demo:gamma", SC, false), reg("demo:alpha", S, false), reg("demo:beta", C, true));
        String text = "seamkit-net:1\n"
                + "demo:alpha|S|false\n"
                + "demo:beta|C|true\n"
                + "demo:gamma|SC|false";
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            hex.append(String.format("%02x", digest[i] & 0xFF));
        }
        assertEquals("7-" + hex, ProtocolHash.versionFor("7", regs));

        byte[] empty = MessageDigest.getInstance("SHA-256")
                .digest("seamkit-net:1".getBytes(StandardCharsets.UTF_8));
        String emptyHex = String.format("%02x%02x%02x%02x", empty[0], empty[1], empty[2], empty[3]);
        assertEquals("7-" + emptyHex, ProtocolHash.versionFor("7", List.of()), "no payloads: only the wire line");
    }

    @Test
    void duplicateIdRejected() {
        List<PayloadRegistration<?>> regs = List.of(reg("demo:alpha", S, false), reg("demo:alpha", C, true));
        IllegalArgumentException e =
                assertThrows(IllegalArgumentException.class, () -> ProtocolHash.versionFor("1", regs));
        assertTrue(e.getMessage().contains("demo:alpha"), e.getMessage());
        assertThrows(NullPointerException.class, () -> ProtocolHash.versionFor(null, base()));
        assertThrows(NullPointerException.class, () -> ProtocolHash.versionFor("1", null));
    }
}
