package io.github.livingtablectrl.seamkit.codec;

import static io.github.livingtablectrl.seamkit.codec.CodecAssertions.assertRoundTrip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.List;
import org.junit.jupiter.api.Test;

class StreamCodecTest {
    record R1(int a) {}

    record R2(int a, String b) {}

    record R3(int a, String b, boolean c) {}

    record R4(int a, String b, boolean c, long d) {}

    record R5(int a, String b, boolean c, long d, double e) {}

    record R6(int a, String b, boolean c, long d, double e, short f) {}

    @Test
    void compositeArity1RoundTrip() {
        StreamCodec<ByteBuf, R1> c = StreamCodec.composite(ByteBufCodecs.INT, R1::a, R1::new);
        assertRoundTrip(c, new R1(7));
    }

    @Test
    void compositeArity2RoundTrip() {
        StreamCodec<ByteBuf, R2> c =
                StreamCodec.composite(ByteBufCodecs.INT, R2::a, ByteBufCodecs.STRING_UTF8, R2::b, R2::new);
        assertRoundTrip(c, new R2(7, "x"));
        assertRoundTrip(c, new R2(0, ""));
    }

    @Test
    void compositeArity3RoundTrip() {
        StreamCodec<ByteBuf, R3> c = StreamCodec.composite(
                ByteBufCodecs.INT, R3::a, ByteBufCodecs.STRING_UTF8, R3::b, ByteBufCodecs.BOOL, R3::c, R3::new);
        assertRoundTrip(c, new R3(-7, "xy", true));
    }

    @Test
    void compositeArity4RoundTrip() {
        StreamCodec<ByteBuf, R4> c = StreamCodec.composite(
                ByteBufCodecs.INT, R4::a, ByteBufCodecs.STRING_UTF8, R4::b, ByteBufCodecs.BOOL, R4::c,
                ByteBufCodecs.VAR_LONG, R4::d, R4::new);
        assertRoundTrip(c, new R4(1, "b", false, Long.MIN_VALUE));
    }

    @Test
    void compositeArity5RoundTrip() {
        StreamCodec<ByteBuf, R5> c = StreamCodec.composite(
                ByteBufCodecs.INT, R5::a, ByteBufCodecs.STRING_UTF8, R5::b, ByteBufCodecs.BOOL, R5::c,
                ByteBufCodecs.VAR_LONG, R5::d, ByteBufCodecs.DOUBLE, R5::e, R5::new);
        assertRoundTrip(c, new R5(1, "b", true, 99L, 2.5));
    }

    @Test
    void compositeArity6RoundTrip() {
        StreamCodec<ByteBuf, R6> c = StreamCodec.composite(
                ByteBufCodecs.INT, R6::a, ByteBufCodecs.STRING_UTF8, R6::b, ByteBufCodecs.BOOL, R6::c,
                ByteBufCodecs.VAR_LONG, R6::d, ByteBufCodecs.DOUBLE, R6::e, ByteBufCodecs.SHORT, R6::f, R6::new);
        assertRoundTrip(c, new R6(1, "b", true, 99L, -0.5, Short.MIN_VALUE));
    }

    @Test
    void mapAndUnit() {
        StreamCodec<ByteBuf, String> asString = ByteBufCodecs.INT.map(String::valueOf, Integer::parseInt);
        assertRoundTrip(asString, "1234");

        Object marker = new Object();
        StreamCodec<ByteBuf, Object> unit = StreamCodec.unit(marker);
        ByteBuf buf = Unpooled.buffer();
        unit.encode(buf, marker);
        assertEquals(0, buf.readableBytes());
        assertSame(marker, unit.decode(buf));
        assertThrows(IllegalStateException.class, () -> unit.encode(buf, new Object()));
        buf.release();
    }

    @Test
    void mapStreamAndCast() {
        StreamCodec<ByteBuf, Integer> base = ByteBufCodecs.VAR_INT;
        StreamCodec<io.netty.buffer.ByteBuf, Integer> viaStream = base.mapStream(b -> b);
        assertRoundTrip(viaStream, 300);
        StreamCodec<ByteBuf, Integer> casted = base.<ByteBuf>cast();
        assertRoundTrip(casted, -1);
    }

    @Test
    void applyListOperation() {
        StreamCodec<ByteBuf, List<Integer>> list = ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list());
        assertRoundTrip(list, List.of(1, 2, 3));
        assertRoundTrip(list, List.of());
    }

    sealed interface Shape permits Circle, Square {}

    record Circle(int radius) implements Shape {}

    record Square(String label) implements Shape {}

    @Test
    void dispatchByType() {
        StreamCodec<ByteBuf, Shape> codec = ByteBufCodecs.STRING_UTF8.<Shape>dispatch(
                s -> s instanceof Circle ? "circle" : "square",
                key -> key.equals("circle")
                        ? ByteBufCodecs.INT.map(Circle::new, (Shape s) -> ((Circle) s).radius())
                        : ByteBufCodecs.STRING_UTF8.map(Square::new, (Shape s) -> ((Square) s).label()));
        assertRoundTrip(codec, new Circle(5));
        assertRoundTrip(codec, new Square("sq"));
    }

    // Planted faults: a composite-style codec that loses or reorders a field must be caught by the helper.
    record Pair(int first, String second) {}

    record Ints(int x, int y) {}

    @Test
    void roundTripHelperCatchesDroppedField() {
        StreamCodec<ByteBuf, Pair> broken = StreamCodec.of(
                (buf, v) -> buf.writeInt(v.first()), // second is never written
                buf -> new Pair(buf.readInt(), "default"));
        CodecAssertions.assertFailsAssertion(
                () -> assertRoundTrip(broken, new Pair(1, "kept")), "expected:");
    }

    @Test
    void roundTripHelperCatchesReorderedFields() {
        StreamCodec<ByteBuf, Ints> broken = StreamCodec.of(
                (buf, v) -> {
                    buf.writeInt(v.x());
                    buf.writeInt(v.y());
                },
                buf -> {
                    int first = buf.readInt();
                    int second = buf.readInt();
                    return new Ints(second, first);
                });
        CodecAssertions.assertFailsAssertion(
                () -> assertRoundTrip(broken, new Ints(1, 2)), "expected:");
    }

    @Test
    void roundTripHelperCatchesLeftoverBytes() {
        StreamCodec<ByteBuf, Integer> broken = StreamCodec.of(
                (buf, v) -> {
                    buf.writeInt(v);
                    buf.writeInt(0);
                },
                ByteBuf::readInt);
        CodecAssertions.assertFailsAssertion(
                () -> assertRoundTrip(broken, 5), "bytes left unread after decode");
    }

    @Test
    void assertFailsAssertionChecksMessage() {
        // The right failure with the right message satisfies the expectation.
        CodecAssertions.assertFailsAssertion(() -> assertEquals(1, 2), "expected:");
        // A failure with a different message does not.
        assertThrows(AssertionError.class,
                () -> CodecAssertions.assertFailsAssertion(() -> assertEquals(1, 2), "bytes left unread after decode"));
    }

    @Test
    void ofMemberRoundTrip() {
        StreamCodec<ByteBuf, Pair> codec = StreamCodec.ofMember(
                (Pair v, ByteBuf buf) -> {
                    buf.writeInt(v.first());
                    ByteBufCodecs.STRING_UTF8.encode(buf, v.second());
                },
                buf -> new Pair(buf.readInt(), ByteBufCodecs.STRING_UTF8.decode(buf)));
        assertRoundTrip(codec, new Pair(-9, "member"));
        assertRoundTrip(codec, new Pair(0, ""));
    }
}
