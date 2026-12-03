package io.github.livingtablectrl.seamkit.network;

import static io.github.livingtablectrl.seamkit.network.NetworkTestSupport.NOOP;
import static io.github.livingtablectrl.seamkit.network.NetworkTestSupport.codec;
import static io.github.livingtablectrl.seamkit.network.NetworkTestSupport.sample;
import static io.github.livingtablectrl.seamkit.network.NetworkTestSupport.type;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.livingtablectrl.seamkit.network.NetworkTestSupport.RecordingBackend;
import io.github.livingtablectrl.seamkit.network.NetworkTestSupport.Sample;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The distributor's checks and its delegation to the backend (R126). A {@code ServerPlayer} or {@code ServerLevel}
 * cannot be built in JUnit; the recipient rules are covered by the {@code distributorResolvesRecipients} GameTest.
 */
class PacketDistributorTest {
    private RecordingBackend backend;

    @BeforeEach
    void setUp() {
        Payloads.resetForTest();
        backend = new RecordingBackend();
        Payloads.setBackendForTest(backend);
        PayloadRegistrar registrar = Payloads.registrar("demo", "1");
        for (String path : new String[] {"up1", "up2", "up3"}) {
            CustomPacketPayload.Type<Sample> type = type("demo", path);
            registrar.playToServer(type, codec(type), NOOP);
        }
        CustomPacketPayload.Type<Sample> down = type("demo", "down");
        registrar.playToClient(down, codec(down), NOOP);
        CustomPacketPayload.Type<Sample> both = type("demo", "both");
        registrar.playBidirectional(both, codec(both), NOOP);
    }

    @AfterEach
    void tearDown() {
        Payloads.resetForTest();
    }

    /** Asserts the backend was handed nothing to send, in any direction. */
    private void assertNothingSent() {
        assertTrue(backend.groupSends.isEmpty(), "nothing is sent to a group: " + backend.groupSends);
        assertTrue(backend.toPlayers.isEmpty(), "nothing is sent to a player: " + backend.toPlayers);
        assertTrue(backend.toServer.isEmpty(), "nothing is sent to the server: " + backend.toServer);
    }

    @Test
    void sendToServerDelegatesInOrder() {
        Sample first = sample("demo", "up2");
        Sample second = sample("demo", "both");
        Sample third = sample("demo", "up1");
        Sample fourth = sample("demo", "up3");
        PacketDistributor.sendToServer(first, second, third, fourth);
        assertEquals(List.of(first, second, third, fourth), backend.toServer);

        PacketDistributor.sendToServer(third);
        assertEquals(5, backend.toServer.size());
        assertEquals(third, backend.toServer.get(4));
        assertTrue(backend.toPlayers.isEmpty() && backend.groupSends.isEmpty(), "nothing goes to players");
    }

    @Test
    void unregisteredPayloadThrows() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> PacketDistributor.sendToServer(sample("demo", "missing")));
        assertEquals("Payload demo:missing is not registered for serverbound sending", e.getMessage());

        e = assertThrows(IllegalArgumentException.class, () -> PacketDistributor.sendToServer(
                sample("demo", "up1"), sample("demo", "up2"), sample("other", "missing")));
        assertEquals("Payload other:missing is not registered for serverbound sending", e.getMessage());

        e = assertThrows(IllegalArgumentException.class,
                () -> PacketDistributor.sendToAllPlayers(sample("demo", "down"), sample("demo", "missing")));
        assertEquals("Payload demo:missing is not registered for clientbound sending", e.getMessage());

        assertThrows(NullPointerException.class, () -> PacketDistributor.sendToServer(null));
        assertThrows(NullPointerException.class,
                () -> PacketDistributor.sendToServer(sample("demo", "up1"), (CustomPacketPayload) null));
        assertNothingSent();
    }

    @Test
    void wrongDirectionThrows() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> PacketDistributor.sendToServer(sample("demo", "down")));
        assertEquals("Payload demo:down is not registered for serverbound sending", e.getMessage());

        e = assertThrows(IllegalArgumentException.class,
                () -> PacketDistributor.sendToServer(sample("demo", "up1"), sample("demo", "down")));
        assertEquals("Payload demo:down is not registered for serverbound sending", e.getMessage());

        e = assertThrows(IllegalArgumentException.class,
                () -> PacketDistributor.sendToAllPlayers(sample("demo", "up1")));
        assertEquals("Payload demo:up1 is not registered for clientbound sending", e.getMessage());
        assertNothingSent();
    }

    @Test
    void sendToAllPlayersWithoutServerThrows() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> PacketDistributor.sendToAllPlayers(sample("demo", "down"), sample("demo", "both")));
        assertEquals("No server is running; clientbound payloads can only be sent from the server", e.getMessage());
        assertNothingSent();
    }

    @Test
    void emptyRecipientsSendNothing() {
        // The stub's sendToPlayers throws on an empty call, so any backend call fails this test.
        List<CustomPacketPayload> payloads = List.of(sample("demo", "down"), sample("demo", "both"));
        assertDoesNotThrow(() -> PacketDistributor.dispatch(List.of(), payloads));
        assertNothingSent();
        List<String> calls = new ArrayList<>();
        PacketDistributor.dispatch(List.<String>of(), payloads, (recipients, payload) -> calls.add("called"));
        assertTrue(calls.isEmpty(), "no send call at all");
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void eachRecipientGetsPayloadsInOrder() {
        // A ServerPlayer cannot be built in a unit test, so the real dispatch overload gets placeholder strings through
        // a raw cast, and the stub records each sendToPlayers call. The NetworkBackend#sendToPlayers default (one
        // sendToPlayer per recipient) is still not covered by a real backend, because ForgeNetworkBackend overrides
        // it; Task 11 must cover it, or the Fabric backend must use it under test.
        Collection<ServerPlayer> recipients = (Collection) List.of("alice", "bob");
        Sample first = sample("demo", "down");
        Sample second = sample("demo", "both");
        PacketDistributor.dispatch(recipients, List.of(first, second));
        assertEquals(2, backend.groupSends.size(), "one backend call per payload: " + backend.groupSends);
        assertEquals(List.of("alice", "bob"), backend.groupSends.get(0).getKey());
        assertSame(first, backend.groupSends.get(0).getValue());
        assertEquals(List.of("alice", "bob"), backend.groupSends.get(1).getKey());
        assertSame(second, backend.groupSends.get(1).getValue());
        assertTrue(backend.toPlayers.isEmpty() && backend.toServer.isEmpty());
    }

    @Test
    void trackingEntityNeedsServerLevel() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> PayloadRecipients.requireServerLevel(null, "Pig['Pig'/7]"));
        assertEquals("Sending to the players tracking Pig['Pig'/7] needs a server-side entity, but its level is null",
                e.getMessage());
        e = assertThrows(IllegalArgumentException.class,
                () -> PayloadRecipients.requireServerLevel("not a level", "Pig['Pig'/7]"));
        assertEquals("Sending to the players tracking Pig['Pig'/7] needs a server-side entity, but its level is "
                + "java.lang.String", e.getMessage());

        // The wiring: an entity with no level (the constructor does not read it) is refused before the backend is
        // asked for its trackers, through PayloadRecipients and through both distributor methods.
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ItemEntity entity = new ItemEntity(EntityType.ITEM, null);
        for (boolean includeSelf : new boolean[] {false, true}) {
            e = assertThrows(IllegalArgumentException.class,
                    () -> PayloadRecipients.trackingEntity(entity, includeSelf));
            assertTrue(e.getMessage().endsWith("needs a server-side entity, but its level is null"), e.getMessage());
        }
        e = assertThrows(IllegalArgumentException.class,
                () -> PacketDistributor.sendToPlayersTrackingEntity(entity, sample("demo", "down")));
        assertTrue(e.getMessage().endsWith("its level is null"), e.getMessage());
        e = assertThrows(IllegalArgumentException.class,
                () -> PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, sample("demo", "down")));
        assertTrue(e.getMessage().endsWith("its level is null"), e.getMessage());
        assertTrue(backend.trackingQueries.isEmpty(), "the backend was asked: " + backend.trackingQueries);
        assertNothingSent();
    }
}
