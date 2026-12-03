package io.github.livingtablectrl.seamkit.network;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.compat.Ids;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.protocol.PacketFlow;
import org.junit.jupiter.api.Test;

/** The one-byte index framing, the unframed body, and the full decoding checks (R143, R146, R147, R179). */
class PayloadWireTest {
    private static final RegistryAccess ACCESS = RegistryAccess.EMPTY;
    private static final Set<PacketFlow> S = EnumSet.of(PacketFlow.SERVERBOUND);
    private static final Set<PacketFlow> C = EnumSet.of(PacketFlow.CLIENTBOUND);
    private static final Set<PacketFlow> SC = EnumSet.of(PacketFlow.SERVERBOUND, PacketFlow.CLIENTBOUND);

    /** A payload holding one int, for any id. */
    record Num(CustomPacketPayload.Type<Num> type, int value) implements CustomPacketPayload {}

    /** A payload holding one string, for any id. */
    record Text(CustomPacketPayload.Type<Text> type, String value) implements CustomPacketPayload {}

    private static final CustomPacketPayload.Type<Num> ALPHA = new CustomPacketPayload.Type<>(Ids.of("demo", "alpha"));
    private static final CustomPacketPayload.Type<Text> BETA = new CustomPacketPayload.Type<>(Ids.of("demo", "beta"));
    private static final CustomPacketPayload.Type<Num> GAMMA = new CustomPacketPayload.Type<>(Ids.of("demo", "gamma"));

    private static StreamCodec<ByteBuf, Num> numCodec(CustomPacketPayload.Type<Num> type) {
        return ByteBufCodecs.VAR_INT.map(value -> new Num(type, value), Num::value);
    }

    private static final PayloadRegistration<Num> ALPHA_REG = new PayloadRegistration<>(ALPHA, numCodec(ALPHA),
            (payload, context) -> {}, S, HandlerThread.MAIN, false);
    private static final PayloadRegistration<Text> BETA_REG = new PayloadRegistration<>(BETA,
            ByteBufCodecs.STRING_UTF8.map(value -> new Text(BETA, value), Text::value),
            (payload, context) -> {}, C, HandlerThread.MAIN, false);
    private static final PayloadRegistration<Num> GAMMA_REG = new PayloadRegistration<>(GAMMA, numCodec(GAMMA),
            (payload, context) -> {}, SC, HandlerThread.NETWORK, true);
    private static final List<PayloadRegistration<?>> SORTED = List.of(ALPHA_REG, BETA_REG, GAMMA_REG);

    private static byte[] bytes(ByteBuf buf) {
        byte[] out = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), out);
        return out;
    }

    private static ByteBuf wire(int... values) {
        ByteBuf buf = Unpooled.buffer();
        for (int value : values) {
            buf.writeByte(value);
        }
        return buf;
    }

    @Test
    void framingRoundTripsEachIndex() {
        Num alpha = new Num(ALPHA, 300);
        ByteBuf alphaWire = PayloadWire.encode(0, ALPHA_REG, alpha, ACCESS);
        // Index 0, then 300 as a var-int: 0xAC 0x02.
        assertArrayEquals(new byte[] {0, (byte) 0xAC, 0x02}, bytes(alphaWire));
        PayloadWire.Decoded decoded = PayloadWire.decode(alphaWire, SORTED, PacketFlow.SERVERBOUND, ACCESS);
        assertSame(ALPHA_REG, decoded.registration());
        assertEquals(alpha, decoded.payload());

        Text beta = new Text(BETA, "hi");
        ByteBuf betaWire = PayloadWire.encode(1, BETA_REG, beta, ACCESS);
        byte[] hi = "hi".getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(new byte[] {1, 2, hi[0], hi[1]}, bytes(betaWire));
        decoded = PayloadWire.decode(betaWire, SORTED, PacketFlow.CLIENTBOUND, ACCESS);
        assertSame(BETA_REG, decoded.registration());
        assertEquals(beta, decoded.payload());

        Num gamma = new Num(GAMMA, 7);
        ByteBuf gammaWire = PayloadWire.encode(2, GAMMA_REG, gamma, ACCESS);
        assertArrayEquals(new byte[] {2, 7}, bytes(gammaWire));
        for (PacketFlow flow : PacketFlow.values()) {
            decoded = PayloadWire.decode(gammaWire.copy(), SORTED, flow, ACCESS);
            assertSame(GAMMA_REG, decoded.registration());
            assertEquals(gamma, decoded.payload());
        }
    }

    @Test
    void unknownIndexIsRejected() {
        PayloadWire.UnreadablePayloadException e = assertThrows(PayloadWire.UnreadablePayloadException.class,
                () -> PayloadWire.decode(wire(200, 1), SORTED, PacketFlow.SERVERBOUND, ACCESS));
        assertNull(e.id());
        assertEquals(200, e.index());
        assertTrue(e.reason().contains("200"), e.reason());

        e = assertThrows(PayloadWire.UnreadablePayloadException.class,
                () -> PayloadWire.decode(wire(3, 1), SORTED, PacketFlow.SERVERBOUND, ACCESS));
        assertEquals(3, e.index());
        assertNull(e.id());
    }

    @Test
    void wrongDirectionIsRejected() {
        // alpha is serverbound only, beta clientbound only.
        PayloadWire.UnreadablePayloadException e = assertThrows(PayloadWire.UnreadablePayloadException.class,
                () -> PayloadWire.decode(wire(0, 5), SORTED, PacketFlow.CLIENTBOUND, ACCESS));
        assertEquals(ALPHA.id(), e.id());
        assertTrue(e.reason().contains("clientbound"), e.reason());

        e = assertThrows(PayloadWire.UnreadablePayloadException.class,
                () -> PayloadWire.decode(wire(1, 0), SORTED, PacketFlow.SERVERBOUND, ACCESS));
        assertEquals(BETA.id(), e.id());
        assertTrue(e.reason().contains("serverbound"), e.reason());
    }

    @Test
    void trailingBytesAreRejected() {
        PayloadWire.UnreadablePayloadException e = assertThrows(PayloadWire.UnreadablePayloadException.class,
                () -> PayloadWire.decode(wire(0, 5, 9, 9), SORTED, PacketFlow.SERVERBOUND, ACCESS));
        assertEquals(ALPHA.id(), e.id());
        assertEquals(0, e.index());
        assertTrue(e.reason().contains("2 bytes left over"), e.reason());
    }

    @Test
    void decoderErrorNamesPayload() {
        // A var-int whose continuation bit is set on its last byte: the decoder runs out of bytes.
        PayloadWire.UnreadablePayloadException e = assertThrows(PayloadWire.UnreadablePayloadException.class,
                () -> PayloadWire.decode(wire(2, 0x80), SORTED, PacketFlow.SERVERBOUND, ACCESS));
        assertEquals(GAMMA.id(), e.id());
        assertEquals(2, e.index());
        assertTrue(e.getCause() != null, "the decoder's exception is kept as the cause");
        String message = NetworkMessages.unreadablePayload("demo", e.id(), e.index(), e.reason());
        assertTrue(message.startsWith("Seam Kit could not read payload demo:gamma on channel 'demo:seamkit': "),
                message);
    }

    // R158: only a clientbound packet that reaches a client without its local player or registries waits for the
    // client main thread; everything else is decoded at once.
    @Test
    void clientboundBeforeLoginIsDeferred() {
        assertTrue(PayloadWire.defersToClientMain(PacketFlow.CLIENTBOUND, false, false));
        assertTrue(PayloadWire.defersToClientMain(PacketFlow.CLIENTBOUND, false, true));
        assertTrue(PayloadWire.defersToClientMain(PacketFlow.CLIENTBOUND, true, false));
        assertFalse(PayloadWire.defersToClientMain(PacketFlow.CLIENTBOUND, true, true));
        for (boolean player : new boolean[] {false, true}) {
            for (boolean access : new boolean[] {false, true}) {
                assertFalse(PayloadWire.defersToClientMain(PacketFlow.SERVERBOUND, player, access),
                        "a serverbound packet is never deferred (player " + player + ", access " + access + ")");
            }
        }
        assertThrows(NullPointerException.class, () -> PayloadWire.defersToClientMain(null, true, true));
    }

    @Test
    void peekIndexLeavesReaderIndex() {
        ByteBuf buf = wire(200, 1);
        assertEquals(200, PayloadWire.peekIndex(buf));
        assertEquals(0, buf.readerIndex());
        assertEquals(2, buf.readableBytes());
        assertEquals(-1, PayloadWire.peekIndex(Unpooled.buffer()));
    }

    // R179: a body is the codec bytes alone, with no index, and decodes back equal.
    @Test
    void bodyRoundTripsWithoutIndex() {
        Num alpha = new Num(ALPHA, 300);
        ByteBuf body = PayloadWire.encodeBody(ALPHA_REG, alpha, ACCESS);
        // 300 as a var-int: 0xAC 0x02, and nothing in front of it.
        assertArrayEquals(new byte[] {(byte) 0xAC, 0x02}, bytes(body));
        assertEquals(alpha, PayloadWire.decodeBody(body, ALPHA_REG, ACCESS));
        assertEquals(0, body.readableBytes(), "decoding reads the whole body");

        Text beta = new Text(BETA, "hi");
        byte[] hi = "hi".getBytes(StandardCharsets.UTF_8);
        ByteBuf betaBody = PayloadWire.encodeBody(BETA_REG, beta, ACCESS);
        assertArrayEquals(new byte[] {2, hi[0], hi[1]}, bytes(betaBody));
        assertEquals(beta, PayloadWire.decodeBody(betaBody, BETA_REG, ACCESS));

        // A payload whose codec writes nothing has an empty body, which is not an error by itself.
        CustomPacketPayload.Type<Num> unitType = new CustomPacketPayload.Type<>(Ids.of("demo", "unit"));
        Num unit = new Num(unitType, 0);
        PayloadRegistration<Num> unitReg = new PayloadRegistration<>(unitType, StreamCodec.unit(unit),
                (payload, context) -> {}, S, HandlerThread.MAIN, false);
        ByteBuf empty = PayloadWire.encodeBody(unitReg, unit, ACCESS);
        assertEquals(0, empty.readableBytes());
        assertSame(unit, PayloadWire.decodeBody(empty, unitReg, ACCESS));
    }

    @Test
    void bodyTrailingBytesAreRejected() {
        ByteBuf body = PayloadWire.encodeBody(ALPHA_REG, new Num(ALPHA, 5), ACCESS);
        body.writeByte(9);
        PayloadWire.UnreadablePayloadException e = assertThrows(PayloadWire.UnreadablePayloadException.class,
                () -> PayloadWire.decodeBody(body, ALPHA_REG, ACCESS));
        assertEquals(ALPHA.id(), e.id());
        assertEquals(-1, e.index());
        assertEquals("1 byte left over after decoding", e.reason());
        assertEquals("Seam Kit could not read payload demo:alpha: 1 byte left over after decoding",
                NetworkMessages.unreadablePayload(e.id(), e.reason()));
    }

    @Test
    void bodyDecoderErrorNamesPayload() {
        // A var-int whose continuation bit is set on its last byte, and an empty body: the decoder runs out of bytes.
        for (ByteBuf bad : List.of(wire(0x80), Unpooled.buffer())) {
            PayloadWire.UnreadablePayloadException e = assertThrows(PayloadWire.UnreadablePayloadException.class,
                    () -> PayloadWire.decodeBody(bad, GAMMA_REG, ACCESS));
            assertEquals(GAMMA.id(), e.id());
            assertEquals(-1, e.index());
            assertTrue(e.reason().startsWith("the decoder failed: "), e.reason());
            assertTrue(e.getCause() != null, "the decoder's exception is kept as the cause");
            String message = NetworkMessages.unreadablePayload(e.id(), e.reason());
            assertTrue(message.startsWith("Seam Kit could not read payload demo:gamma: the decoder failed: "),
                    message);
        }
    }

    // R179: the Forge framing is the index byte followed by exactly the body.
    @Test
    void indexFramingStillMatchesBody() {
        List<Object[]> cases = List.of(new Object[] {0, ALPHA_REG, new Num(ALPHA, 300)},
                new Object[] {1, BETA_REG, new Text(BETA, "hello")},
                new Object[] {2, GAMMA_REG, new Num(GAMMA, -1)});
        for (Object[] each : cases) {
            int index = (Integer) each[0];
            PayloadRegistration<?> registration = (PayloadRegistration<?>) each[1];
            CustomPacketPayload payload = (CustomPacketPayload) each[2];
            byte[] body = bytes(PayloadWire.encodeBody(registration, payload, ACCESS));
            byte[] framed = bytes(PayloadWire.encode(index, registration, payload, ACCESS));
            byte[] expected = new byte[body.length + 1];
            expected[0] = (byte) index;
            System.arraycopy(body, 0, expected, 1, body.length);
            assertArrayEquals(expected, framed, "framing of " + registration.type().id());
        }
    }

    @Test
    void emptyPacketIsRejected() {
        PayloadWire.UnreadablePayloadException e = assertThrows(PayloadWire.UnreadablePayloadException.class,
                () -> PayloadWire.decode(Unpooled.buffer(), SORTED, PacketFlow.SERVERBOUND, ACCESS));
        assertNull(e.id());
        assertEquals(-1, e.index());
        assertEquals(PayloadWire.EMPTY_REASON, e.reason());
    }
}
