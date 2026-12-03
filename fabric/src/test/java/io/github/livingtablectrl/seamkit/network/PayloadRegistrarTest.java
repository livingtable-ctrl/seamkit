package io.github.livingtablectrl.seamkit.network;

import static io.github.livingtablectrl.seamkit.network.NetworkTestSupport.NOOP;
import static io.github.livingtablectrl.seamkit.network.NetworkTestSupport.codec;
import static io.github.livingtablectrl.seamkit.network.NetworkTestSupport.type;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.livingtablectrl.seamkit.network.NetworkTestSupport.Delivered;
import io.github.livingtablectrl.seamkit.network.NetworkTestSupport.RecordingBackend;
import io.github.livingtablectrl.seamkit.network.NetworkTestSupport.Sample;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The registrar's checks, the shared registration state and the freeze (R122 to R124). */
class PayloadRegistrarTest {
    private static final String FROZEN = "registered after Seam Kit froze networking";

    private RecordingBackend backend;

    @BeforeEach
    void setUp() {
        Payloads.resetForTest();
        backend = new RecordingBackend();
        Payloads.setBackendForTest(backend);
    }

    @AfterEach
    void tearDown() {
        Payloads.resetForTest();
    }

    /** Registers a serverbound sample payload with the given id through the registrar. */
    private static void toServer(PayloadRegistrar registrar, String namespace, String path) {
        CustomPacketPayload.Type<Sample> type = type(namespace, path);
        registrar.playToServer(type, codec(type), NOOP);
    }

    /** Freezes, and returns the single namespace delivered. */
    private Delivered freezeOne() {
        Payloads.freeze(backend);
        assertEquals(1, backend.delivered.size(), "namespaces delivered: " + backend.delivered);
        return backend.delivered.get(0);
    }

    private static PayloadRegistration<?> only(Delivered delivered) {
        assertEquals(1, delivered.registrations().size());
        return delivered.registrations().get(0);
    }

    @Test
    void wrongNamespaceThrows() {
        PayloadRegistrar registrar = Payloads.registrar("alpha", "1");
        IllegalArgumentException e =
                assertThrows(IllegalArgumentException.class, () -> toServer(registrar, "beta", "ping"));
        assertTrue(e.getMessage().contains("beta:ping") && e.getMessage().contains("alpha"), e.getMessage());
        assertNull(Payloads.registration(new ResourceLocation("beta", "ping")), "nothing was recorded");
        Payloads.freeze(backend);
        assertTrue(backend.delivered.isEmpty(), "nothing was recorded: " + backend.delivered);
    }

    @Test
    void duplicateIdThrows() {
        PayloadRegistrar registrar = Payloads.registrar("alpha", "1");
        toServer(registrar, "alpha", "ping");
        IllegalStateException same =
                assertThrows(IllegalStateException.class, () -> toServer(registrar, "alpha", "ping"));
        assertTrue(same.getMessage().contains("alpha:ping"), same.getMessage());

        PayloadRegistrar again = Payloads.registrar("alpha", "1");
        IllegalStateException second =
                assertThrows(IllegalStateException.class, () -> toServer(again, "alpha", "ping"));
        assertTrue(second.getMessage().contains("alpha:ping"), second.getMessage());

        CustomPacketPayload.Type<Sample> ping = type("alpha", "ping");
        PayloadRegistrar copy = registrar.optional().executesOn(HandlerThread.NETWORK);
        IllegalStateException third = assertThrows(IllegalStateException.class,
                () -> copy.playToClient(ping, codec(ping), NOOP));
        assertTrue(third.getMessage().contains("alpha:ping"), third.getMessage());

        PayloadRegistration<?> kept = only(freezeOne());
        assertEquals(EnumSet.of(PacketFlow.SERVERBOUND), kept.flows(), "the first registration is kept unchanged");
        assertFalse(kept.optional());
    }

    @Test
    void moreThan256PayloadsThrows() {
        PayloadRegistrar registrar = Payloads.registrar("alpha", "1");
        for (int i = 0; i < 256; i++) {
            toServer(registrar, "alpha", "p" + i);
        }
        IllegalStateException e =
                assertThrows(IllegalStateException.class, () -> toServer(registrar, "alpha", "p256"));
        assertEquals("Namespace alpha exceeds 256 payloads (Forge discriminator is one byte)", e.getMessage());
        assertNull(Payloads.registration(new ResourceLocation("alpha", "p256")), "nothing was recorded");

        PayloadRegistrar other = Payloads.registrar("beta", "1");
        assertDoesNotThrow(() -> toServer(other, "beta", "p0"), "the cap is per namespace");

        Payloads.freeze(backend);
        assertEquals(256, backend.delivered.get(0).registrations().size());
        assertEquals(1, backend.delivered.get(1).registrations().size());
    }

    @Test
    void registeringAfterFreezeThrows() {
        PayloadRegistrar registrar = Payloads.registrar("alpha", "1");
        backend.frozen = true;
        IllegalStateException e =
                assertThrows(IllegalStateException.class, () -> toServer(registrar, "alpha", "ping"));
        assertEquals("Payload alpha:ping " + FROZEN
                + "; register during mod construction (Forge) or onInitialize (Fabric)", e.getMessage());
        assertNull(Payloads.registration(new ResourceLocation("alpha", "ping")), "nothing was recorded");

        backend.frozen = false;
        Payloads.freeze(backend);
        assertTrue(backend.delivered.isEmpty(), "nothing was recorded: " + backend.delivered);
    }

    @Test
    void executesOnAndOptionalAreRecorded() {
        PayloadRegistrar plain = Payloads.registrar("alpha", "1");
        toServer(plain, "alpha", "a");
        toServer(plain.executesOn(HandlerThread.NETWORK), "alpha", "b");
        toServer(plain.optional(), "alpha", "c");
        toServer(plain.executesOn(HandlerThread.NETWORK).optional(), "alpha", "d");

        List<PayloadRegistration<?>> regs = freezeOne().registrations();
        assertEquals(4, regs.size());
        assertEquals(HandlerThread.MAIN, regs.get(0).thread());
        assertFalse(regs.get(0).optional());
        assertEquals(HandlerThread.NETWORK, regs.get(1).thread());
        assertFalse(regs.get(1).optional());
        assertEquals(HandlerThread.MAIN, regs.get(2).thread());
        assertTrue(regs.get(2).optional());
        assertEquals(HandlerThread.NETWORK, regs.get(3).thread());
        assertTrue(regs.get(3).optional());
    }

    @Test
    void copiesLeaveOriginalUnchanged() {
        PayloadRegistrar registrar = Payloads.registrar("alpha", "1");
        PayloadRegistrar network = registrar.executesOn(HandlerThread.NETWORK);
        PayloadRegistrar optional = registrar.optional();
        assertNotSame(registrar, network);
        assertNotSame(registrar, optional);
        assertSame(registrar, registrar.playToServer(type("alpha", "a"), codec(type("alpha", "a")), NOOP),
                "the register methods return the registrar they were called on");

        PayloadRegistration<?> reg = only(freezeOne());
        assertEquals(HandlerThread.MAIN, reg.thread());
        assertFalse(reg.optional());
    }

    @Test
    void bidirectionalRecordsBothFlows() {
        PayloadRegistrar registrar = Payloads.registrar("alpha", "1");
        CustomPacketPayload.Type<Sample> both = type("alpha", "both");
        CustomPacketPayload.Type<Sample> client = type("alpha", "client");
        CustomPacketPayload.Type<Sample> server = type("alpha", "server");
        registrar.playBidirectional(both, codec(both), NOOP)
                .playToClient(client, codec(client), NOOP)
                .playToServer(server, codec(server), NOOP);

        List<PayloadRegistration<?>> regs = freezeOne().registrations();
        assertEquals(EnumSet.of(PacketFlow.SERVERBOUND, PacketFlow.CLIENTBOUND), regs.get(0).flows());
        assertEquals(EnumSet.of(PacketFlow.CLIENTBOUND), regs.get(1).flows());
        assertEquals(EnumSet.of(PacketFlow.SERVERBOUND), regs.get(2).flows());
        assertThrows(UnsupportedOperationException.class, () -> regs.get(0).flows().clear());
    }

    @Test
    void namespaceVersionConflictThrows() {
        Payloads.registrar("alpha", "1");
        assertDoesNotThrow(() -> Payloads.registrar("alpha", "1"));
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> Payloads.registrar("alpha", "2"));
        assertTrue(e.getMessage().contains("alpha") && e.getMessage().contains("1")
                && e.getMessage().contains("2"), e.getMessage());
        assertDoesNotThrow(() -> Payloads.registrar("beta", "2"), "another namespace may use another version");
    }

    @Test
    void invalidNamespaceOrVersionThrows() {
        for (String namespace : new String[] {"Alpha", "al pha", "al:pha", "al/pha", "", "minecraft"}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> Payloads.registrar(namespace, "1"), "namespace '" + namespace + "'");
            assertTrue(e.getMessage().contains("'" + namespace + "'"), e.getMessage());
        }
        String longest = "v".repeat(64);
        for (String version : new String[] {"", longest + "x", "1 0", "1\t", "\n1", "1\u0001", "1\u007F", "1\u00a0",
                "1\uD800", "1\u200B", "\uFEFF1", "v\u00E9"}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> Payloads.registrar("alpha", version), "version '" + version + "'");
            assertTrue(e.getMessage().contains("'" + version + "'"), e.getMessage());
        }
        assertDoesNotThrow(() -> Payloads.registrar("alpha", longest));
        assertDoesNotThrow(() -> Payloads.registrar("my-mod_2.x", "1.0.0+build-7"));
        assertDoesNotThrow(() -> Payloads.registrar("edges", "!~"), "the first and last printable characters");
        assertThrows(NullPointerException.class, () -> Payloads.registrar(null, "1"));
        assertThrows(NullPointerException.class, () -> Payloads.registrar("alpha", null));
    }

    @Test
    void freezeDeliversSortedNamespacesWithHashedVersion() {
        PayloadRegistrar zeta = Payloads.registrar("zeta", "3");
        PayloadRegistrar alpha = Payloads.registrar("alpha", "1");
        toServer(zeta, "zeta", "b");
        toServer(alpha, "alpha", "c");
        toServer(zeta, "zeta", "a");
        toServer(alpha, "alpha", "a");
        toServer(alpha, "alpha", "b");

        Payloads.freeze(backend);
        assertEquals(2, backend.delivered.size());
        Delivered first = backend.delivered.get(0);
        Delivered second = backend.delivered.get(1);
        assertEquals("alpha", first.namespace());
        assertEquals("zeta", second.namespace());
        assertEquals(List.of("alpha:a", "alpha:b", "alpha:c"), ids(first));
        assertEquals(List.of("zeta:a", "zeta:b"), ids(second));
        assertEquals(ProtocolHash.versionFor("1", first.registrations()), first.hashedVersion());
        assertEquals(ProtocolHash.versionFor("3", second.registrations()), second.hashedVersion());
        assertThrows(UnsupportedOperationException.class, () -> first.registrations().clear());
        assertThrows(UnsupportedOperationException.class, () -> second.registrations().remove(0));
    }

    @Test
    void freezeIsOnceAndBlocksLaterRegistration() {
        PayloadRegistrar registrar = Payloads.registrar("alpha", "1");
        toServer(registrar, "alpha", "a");
        Payloads.freeze(backend);
        assertEquals(1, backend.delivered.size());

        IllegalStateException e =
                assertThrows(IllegalStateException.class, () -> toServer(registrar, "alpha", "b"));
        assertTrue(e.getMessage().contains(FROZEN), e.getMessage());
        assertFalse(backend.isFrozen(), "the stub itself does not report frozen");
        PayloadRegistrar late = Payloads.registrar("beta", "1");
        assertThrows(IllegalStateException.class, () -> toServer(late, "beta", "a"));

        RecordingBackend another = new RecordingBackend();
        Payloads.freeze(backend);
        Payloads.freeze(another);
        assertEquals(1, backend.delivered.size(), "a second freeze delivers nothing");
        assertTrue(another.delivered.isEmpty(), "a second freeze delivers nothing");
        assertNull(Payloads.registration(new ResourceLocation("alpha", "b")));
    }

    @Test
    void freezeWithNoRegistrationsCallsNothing() {
        Payloads.registrar("alpha", "1");
        Payloads.freeze(backend);
        assertTrue(backend.delivered.isEmpty(), "a namespace with no payloads gets no channel");
        assertTrue(backend.toServer.isEmpty() && backend.toPlayers.isEmpty());
    }

    @Test
    void concurrentRegistrationIsSafe() throws Exception {
        int threads = 8;
        int perThread = 30;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                int thread = t;
                futures.add(pool.submit(() -> {
                    start.await();
                    PayloadRegistrar registrar = Payloads.registrar("alpha", "1");
                    for (int i = 0; i < perThread; i++) {
                        toServer(registrar, "alpha", "t" + thread + "_" + i);
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        List<String> ids = ids(freezeOne());
        assertEquals(threads * perThread, ids.size());
        Set<String> expected = new HashSet<>();
        for (int t = 0; t < threads; t++) {
            for (int i = 0; i < perThread; i++) {
                expected.add("alpha:t" + t + "_" + i);
            }
        }
        assertEquals(expected, new HashSet<>(ids), "every id landed exactly once");
        for (String id : ids) {
            assertNotNull(Payloads.registration(new ResourceLocation(id)));
        }
    }

    @Test
    void commonAliasesRegisterPlay() {
        PayloadRegistrar common = Payloads.registrar("alpha", "1");
        CustomPacketPayload.Type<Sample> both = type("alpha", "both");
        CustomPacketPayload.Type<Sample> client = type("alpha", "client");
        CustomPacketPayload.Type<Sample> server = type("alpha", "server");
        assertSame(common, common.commonBidirectional(both, codec(both), NOOP)
                .commonToClient(client, codec(client), NOOP)
                .commonToServer(server, codec(server), NOOP));
        Delivered viaCommon = freezeOne();

        Payloads.resetForTest();
        RecordingBackend playBackend = new RecordingBackend();
        Payloads.setBackendForTest(playBackend);
        Payloads.registrar("alpha", "1")
                .playBidirectional(both, codec(both), NOOP)
                .playToClient(client, codec(client), NOOP)
                .playToServer(server, codec(server), NOOP);
        Payloads.freeze(playBackend);
        Delivered viaPlay = playBackend.delivered.get(0);

        assertEquals(List.of("alpha:both", "alpha:client", "alpha:server"), ids(viaCommon));
        for (int i = 0; i < 3; i++) {
            assertEquals(viaPlay.registrations().get(i).flows(), viaCommon.registrations().get(i).flows(),
                    ids(viaCommon).get(i) + " flows");
        }
        assertEquals(EnumSet.of(PacketFlow.SERVERBOUND, PacketFlow.CLIENTBOUND),
                viaCommon.registrations().get(0).flows());
        assertEquals(EnumSet.of(PacketFlow.CLIENTBOUND), viaCommon.registrations().get(1).flows());
        assertEquals(EnumSet.of(PacketFlow.SERVERBOUND), viaCommon.registrations().get(2).flows());
        assertEquals(viaPlay.hashedVersion(), viaCommon.hashedVersion(), "the same protocol hash as playTo*");
    }

    @Test
    void checkOrderAndNulls() {
        PayloadRegistrar alpha = Payloads.registrar("alpha", "1");
        PayloadRegistrar beta = Payloads.registrar("beta", "1");
        toServer(alpha, "alpha", "a");
        toServer(beta, "beta", "a");
        CustomPacketPayload.Type<Sample> fresh = type("alpha", "fresh");
        CustomPacketPayload.Type<Sample> foreign = type("beta", "a");

        assertNullsRejected(alpha, fresh);
        backend.frozen = true;
        assertNullsRejected(alpha, fresh);
        IllegalStateException wrongNamespace = assertThrows(IllegalStateException.class,
                () -> alpha.playToServer(foreign, codec(foreign), NOOP));
        assertTrue(wrongNamespace.getMessage().contains(FROZEN), "frozen comes before namespace: "
                + wrongNamespace.getMessage());
        IllegalStateException duplicate =
                assertThrows(IllegalStateException.class, () -> toServer(alpha, "alpha", "a"));
        assertTrue(duplicate.getMessage().contains(FROZEN), "frozen comes before duplicate: " + duplicate.getMessage());

        backend.frozen = false;
        IllegalArgumentException namespace = assertThrows(IllegalArgumentException.class,
                () -> alpha.playToClient(foreign, codec(foreign), NOOP));
        assertTrue(namespace.getMessage().contains("beta:a") && namespace.getMessage().contains("namespace alpha"),
                "namespace comes before duplicate: " + namespace.getMessage());

        Payloads.freeze(backend);
        assertEquals(2, backend.delivered.size());
        assertEquals(List.of("alpha:a"), ids(backend.delivered.get(0)), "nothing else was recorded");
        assertEquals(List.of("beta:a"), ids(backend.delivered.get(1)), "nothing else was recorded");
        assertEquals(EnumSet.of(PacketFlow.SERVERBOUND), backend.delivered.get(1).registrations().get(0).flows());
    }

    /** Each register method throws NullPointerException for each null argument. */
    private static void assertNullsRejected(PayloadRegistrar registrar, CustomPacketPayload.Type<Sample> type) {
        assertThrows(NullPointerException.class, () -> registrar.playToServer(null, codec(type), NOOP));
        assertThrows(NullPointerException.class, () -> registrar.playToClient(type, null, NOOP));
        assertThrows(NullPointerException.class, () -> registrar.playBidirectional(type, codec(type), null));
        assertThrows(NullPointerException.class, () -> registrar.commonToServer(null, codec(type), NOOP));
        assertThrows(NullPointerException.class, () -> registrar.commonToClient(type, null, NOOP));
        assertThrows(NullPointerException.class, () -> registrar.commonBidirectional(type, codec(type), null));
        assertNull(Payloads.registration(type.id()), "nothing was recorded");
    }

    @Test
    void registrationRejectsEmptyFlowsAndCopies() {
        CustomPacketPayload.Type<Sample> type = type("alpha", "a");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> new PayloadRegistration<>(type, codec(type), NOOP, Set.of(), HandlerThread.MAIN, false));
        assertTrue(e.getMessage().contains("alpha:a"), e.getMessage());

        Set<PacketFlow> input = EnumSet.of(PacketFlow.SERVERBOUND);
        PayloadRegistration<Sample> reg =
                new PayloadRegistration<>(type, codec(type), NOOP, input, HandlerThread.MAIN, false);
        input.add(PacketFlow.CLIENTBOUND);
        assertEquals(EnumSet.of(PacketFlow.SERVERBOUND), reg.flows(), "adding to the input set changes nothing");
        input.clear();
        assertEquals(EnumSet.of(PacketFlow.SERVERBOUND), reg.flows(), "clearing the input set changes nothing");
        assertThrows(UnsupportedOperationException.class, () -> reg.flows().add(PacketFlow.CLIENTBOUND));
    }

    private static List<String> ids(Delivered delivered) {
        return delivered.registrations().stream().map(r -> r.type().id().toString()).toList();
    }
}
