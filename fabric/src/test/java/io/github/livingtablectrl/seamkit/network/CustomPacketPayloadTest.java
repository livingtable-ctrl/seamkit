package io.github.livingtablectrl.seamkit.network;

import static io.github.livingtablectrl.seamkit.codec.CodecAssertions.assertRoundTrip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.compat.Ids;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.world.entity.player.Player;
import org.junit.jupiter.api.Test;

/** The payload interface's codec helper and the directional handler (R119). */
class CustomPacketPayloadTest {
    /** Written the way 1.21 mods write payloads: a member writer and a reading constructor. */
    record Ping(int id, String text) implements CustomPacketPayload {
        static final CustomPacketPayload.Type<Ping> TYPE = new CustomPacketPayload.Type<>(Ids.of("demo", "ping"));
        static final StreamCodec<FriendlyByteBuf, Ping> STREAM_CODEC =
                CustomPacketPayload.codec(Ping::write, Ping::new);

        Ping(FriendlyByteBuf buf) {
            this(buf.readVarInt(), buf.readUtf());
        }

        void write(FriendlyByteBuf buf) {
            buf.writeVarInt(id);
            buf.writeUtf(text);
        }

        @Override
        public CustomPacketPayload.Type<Ping> type() {
            return TYPE;
        }
    }

    /** A payload with a plain {@link ByteBuf} codec, which 1.21's {@code codec} also accepts. */
    record Raw(long value) implements CustomPacketPayload {
        static final CustomPacketPayload.Type<Raw> TYPE = new CustomPacketPayload.Type<>(Ids.of("demo", "raw"));
        static final StreamCodec<ByteBuf, Raw> STREAM_CODEC =
                CustomPacketPayload.codec((raw, buf) -> buf.writeLong(raw.value()), buf -> new Raw(buf.readLong()));

        @Override
        public CustomPacketPayload.Type<Raw> type() {
            return TYPE;
        }
    }

    /** A context that reports a fixed flow; the other members are unused here. */
    private record FlowContext(PacketFlow flow) implements IPayloadContext {
        @Override
        public Player player() {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletableFuture<Void> enqueueWork(Runnable task) {
            task.run();
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public <T> CompletableFuture<T> enqueueWork(Supplier<T> task) {
            return CompletableFuture.completedFuture(task.get());
        }

        @Override
        public void disconnect(Component reason) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void reply(CustomPacketPayload payload) {
            throw new UnsupportedOperationException();
        }
    }

    @Test
    void codecRoundTripsPayload() {
        assertRoundTrip(Ping.STREAM_CODEC, new Ping(42, "hello"), RegistryAccess.EMPTY);
        assertRoundTrip(Ping.STREAM_CODEC, new Ping(0, ""), RegistryAccess.EMPTY);
        assertRoundTrip(Ping.STREAM_CODEC, new Ping(Integer.MIN_VALUE, "x".repeat(32767)), RegistryAccess.EMPTY);
        assertRoundTrip(Raw.STREAM_CODEC, new Raw(Long.MAX_VALUE));

        CustomPacketPayload.TypeAndCodec<FriendlyByteBuf, Ping> pair =
                new CustomPacketPayload.TypeAndCodec<>(Ping.TYPE, Ping.STREAM_CODEC);
        assertSame(Ping.TYPE, pair.type());
        assertSame(Ping.STREAM_CODEC, pair.codec());
        assertEquals(Ids.of("demo", "ping"), new Ping(1, "a").type().id());
        assertEquals(Ping.TYPE, new CustomPacketPayload.Type<Ping>(Ids.of("demo", "ping")), "types compare by id");
    }

    @Test
    void directionalHandlerDispatchesOnFlow() {
        List<String> calls = new ArrayList<>();
        DirectionalPayloadHandler<Ping> handler = new DirectionalPayloadHandler<>(
                (payload, context) -> calls.add("client " + payload.id()),
                (payload, context) -> calls.add("server " + payload.id()));

        handler.handle(new Ping(1, "a"), new FlowContext(PacketFlow.CLIENTBOUND));
        assertEquals(List.of("client 1"), calls, "a payload received on the client");
        handler.handle(new Ping(2, "b"), new FlowContext(PacketFlow.SERVERBOUND));
        assertEquals(List.of("client 1", "server 2"), calls, "a payload received on the server");

        IPayloadHandler<Ping> noop = (payload, context) -> {};
        assertThrows(NullPointerException.class, () -> new DirectionalPayloadHandler<>(null, noop));
        assertThrows(NullPointerException.class, () -> new DirectionalPayloadHandler<>(noop, null));
    }

    @Test
    void codecRejectsTruncatedInput() {
        ByteBuf full = Unpooled.buffer();
        Ping.STREAM_CODEC.encode(new FriendlyByteBuf(full), new Ping(300, "hello"));
        byte[] bytes = new byte[full.readableBytes()];
        full.readBytes(bytes);
        full.release();
        for (int length = 0; length < bytes.length; length++) {
            FriendlyByteBuf truncated = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes, 0, length));
            int cut = length;
            assertThrows(IndexOutOfBoundsException.class, () -> Ping.STREAM_CODEC.decode(truncated),
                    "decoding the first " + cut + " of " + bytes.length + " bytes");
        }
        assertThrows(IndexOutOfBoundsException.class,
                () -> Raw.STREAM_CODEC.decode(Unpooled.wrappedBuffer(new byte[7])), "a long needs 8 bytes");
    }
}
