package io.github.livingtablectrl.seamkit.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.RegistryAccess;
import org.junit.jupiter.api.Test;

/** A MinecraftServer cannot be built in JUnit, so the tracking and branch logic is tested on plain objects. */
class RunningServerTest {
    @Test
    void clearIfKeepsNewerServer() {
        Tracker<Object> tracker = new Tracker<>();
        Object first = new Object();
        Object second = new Object();
        tracker.set(first);
        tracker.set(second);
        tracker.clearIf(first);
        assertSame(second, tracker.get());
    }

    @Test
    void clearIfEmptiesSameServer() {
        Tracker<Object> tracker = new Tracker<>();
        Object server = new Object();
        tracker.set(server);
        tracker.clearIf(server);
        assertNull(tracker.get());
    }

    @Test
    void serverRegistriesWin() {
        AtomicInteger calls = new AtomicInteger();
        Optional<RegistryAccess> result = RunningServer.select(Optional.of(RegistryAccess.EMPTY), true, () -> {
            calls.incrementAndGet();
            return Optional.empty();
        });
        assertSame(RegistryAccess.EMPTY, result.orElseThrow());
        assertEquals(0, calls.get(), "client source must not be consulted when a server runs");
    }

    @Test
    void noServerOffClientIsEmptyWithoutCallingSupplier() {
        AtomicInteger calls = new AtomicInteger();
        Optional<RegistryAccess> result = RunningServer.select(Optional.empty(), false, () -> {
            calls.incrementAndGet();
            return Optional.of(RegistryAccess.EMPTY);
        });
        assertTrue(result.isEmpty());
        assertEquals(0, calls.get());
    }

    @Test
    void noServerOnClientUsesSupplier() {
        Optional<RegistryAccess> result =
                RunningServer.select(Optional.empty(), true, () -> Optional.of(RegistryAccess.EMPTY));
        assertSame(RegistryAccess.EMPTY, result.orElseThrow());
    }
}
