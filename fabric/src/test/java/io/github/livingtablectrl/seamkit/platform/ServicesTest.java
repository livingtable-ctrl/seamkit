package io.github.livingtablectrl.seamkit.platform;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.ServiceLoader;
import org.junit.jupiter.api.Test;

class ServicesTest {
    private interface Thing {}

    private static final class A implements Thing {}

    private static final class B implements Thing {}

    private record Fake<T>(Class<? extends T> type, T value) implements ServiceLoader.Provider<T> {
        @Override
        public T get() {
            return value;
        }
    }

    @Test
    void noProviderThrows() {
        IllegalStateException e =
                assertThrows(IllegalStateException.class, () -> Services.select(Thing.class, List.of()));
        assertTrue(e.getMessage().contains(Thing.class.getName()), e.getMessage());
    }

    @Test
    void twoProvidersThrowAndNameBoth() {
        A a = new A();
        B b = new B();
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> Services.select(Thing.class, List.of(new Fake<Thing>(A.class, a), new Fake<Thing>(B.class, b))));
        assertTrue(e.getMessage().contains(A.class.getName()), e.getMessage());
        assertTrue(e.getMessage().contains(B.class.getName()), e.getMessage());
    }

    @Test
    void oneProviderIsReturned() {
        A a = new A();
        assertSame(a, Services.select(Thing.class, List.of(new Fake<Thing>(A.class, a))));
    }
}
