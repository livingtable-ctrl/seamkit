package io.github.livingtablectrl.seamkit.component;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The opt-in state logic ({@link LootFunctionOptIn}) with a fake registrar. */
class SeamLootTest {
    private static final ResourceLocation ID = CopyComponentsFunction.ID;
    private static final LootItemFunctionType TYPE = CopyComponentsFunction.COPY_COMPONENTS_TYPE;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** Records registrations; refuses them (window closed) while {@link #closed} is set. */
    static final class FakeRegistrar implements LootFunctionOptIn.Registrar {
        final List<ResourceLocation> registered = new CopyOnWriteArrayList<>();
        final List<ResourceLocation> attempts = new CopyOnWriteArrayList<>();
        final AtomicBoolean closed = new AtomicBoolean();

        @Override
        public boolean register(ResourceLocation id, LootItemFunctionType type) {
            attempts.add(id);
            if (closed.get()) {
                return false;
            }
            assertEquals(TYPE, type);
            // Widen the race window, so a missing "already registered" check shows up under threads.
            Thread.yield();
            registered.add(id);
            return true;
        }
    }

    private static LootFunctionOptIn optIn() {
        return new LootFunctionOptIn("SeamLoot.enableCopyComponents()", ID, TYPE);
    }

    @Test
    void enableRegistersOnce() {
        LootFunctionOptIn optIn = optIn();
        FakeRegistrar registrar = new FakeRegistrar();
        assertFalse(optIn.isEnabled());

        optIn.enable(registrar);

        assertEquals(List.of(ID), registrar.registered);
        assertTrue(optIn.isEnabled());
    }

    @Test
    void enableIsIdempotent() throws Exception {
        LootFunctionOptIn optIn = optIn();
        FakeRegistrar registrar = new FakeRegistrar();
        optIn.enable(registrar);
        optIn.enable(registrar);
        optIn.enable(registrar);
        assertEquals(List.of(ID), registrar.registered, "sequential calls register once");
        assertEquals(1, registrar.attempts.size(), "later calls never reach the registrar");

        // Forge constructs mods in parallel: many threads at once still register exactly once.
        LootFunctionOptIn parallel = optIn();
        FakeRegistrar shared = new FakeRegistrar();
        int threads = 16;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> calls = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                calls.add(pool.submit(() -> {
                    start.await();
                    parallel.enable(shared);
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> call : calls) {
                call.get(10, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(List.of(ID), shared.registered, "parallel calls register once");
        assertTrue(parallel.isEnabled());
    }

    @Test
    void enableTooLateThrowsClearly() {
        LootFunctionOptIn optIn = optIn();
        FakeRegistrar registrar = new FakeRegistrar();
        registrar.closed.set(true);

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> optIn.enable(registrar));
        String message = e.getMessage();
        assertTrue(message.contains("seamkit:copy_components"), message);
        assertTrue(message.contains("too late"), message);
        assertTrue(message.startsWith("SeamLoot.enableCopyComponents() was called too late"), message);
        assertTrue(message.contains("during mod construction (Forge) or onInitialize (Fabric)"), message);
        assertTrue(registrar.registered.isEmpty(), "nothing is registered");
        assertFalse(optIn.isEnabled(), "nothing is half-enabled");

        assertThrows(IllegalStateException.class, () -> optIn.enable(registrar), "a later call still throws");
        assertTrue(registrar.registered.isEmpty());
        assertFalse(optIn.isEnabled());
    }

    @Test
    void enableAfterRegistrationNeverThrows() {
        LootFunctionOptIn optIn = optIn();
        FakeRegistrar registrar = new FakeRegistrar();
        optIn.enable(registrar);
        registrar.closed.set(true);

        assertDoesNotThrow(() -> optIn.enable(registrar), "a late second opt-in is a silent no-op");
        assertDoesNotThrow(() -> optIn.enable(registrar));
        assertEquals(List.of(ID), registrar.registered);
        assertEquals(1, registrar.attempts.size(), "the closed window is never even asked");
        assertTrue(optIn.isEnabled());
    }
}
