package io.github.livingtablectrl.seamkit.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.livingtablectrl.seamkit.network.JoinCheck.LocalChannel;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The join-time version rule (R144). */
class JoinCheckTest {
    private static final String MISMATCH = "Seam Kit channel '%s' version mismatch: server %s, client %s. "
            + "Install matching mod versions.";

    @Test
    void matchingVersionsPass() {
        List<LocalChannel> local = List.of(new LocalChannel("alpha", "1-aaaaaaaa", false),
                new LocalChannel("beta", "2-bbbbbbbb", true));
        Map<String, String> remote = Map.of("alpha", "1-aaaaaaaa", "beta", "2-bbbbbbbb");
        assertNull(JoinCheck.firstFailure(local, remote::get, JoinCheck.Side.SERVER));
        assertNull(JoinCheck.firstFailure(local, remote::get, JoinCheck.Side.CLIENT));
    }

    @Test
    void differentVersionFailsEvenWhenOptional() {
        List<LocalChannel> local = List.of(new LocalChannel("alpha", "1-aaaaaaaa", true));
        Map<String, String> remote = Map.of("alpha", "1-cccccccc");
        assertEquals(MISMATCH.formatted("alpha", "1-aaaaaaaa", "1-cccccccc"),
                JoinCheck.firstFailure(local, remote::get, JoinCheck.Side.SERVER));
        assertEquals(MISMATCH.formatted("alpha", "1-cccccccc", "1-aaaaaaaa"),
                JoinCheck.firstFailure(local, remote::get, JoinCheck.Side.CLIENT));
    }

    @Test
    void absentRequiredFails() {
        List<LocalChannel> local = List.of(new LocalChannel("alpha", "1-aaaaaaaa", false));
        Map<String, String> remote = Map.of();
        assertEquals(MISMATCH.formatted("alpha", "1-aaaaaaaa", "missing"),
                JoinCheck.firstFailure(local, remote::get, JoinCheck.Side.SERVER));
        assertEquals(MISMATCH.formatted("alpha", "missing", "1-aaaaaaaa"),
                JoinCheck.firstFailure(local, remote::get, JoinCheck.Side.CLIENT));
    }

    @Test
    void absentOptionalOnlyPasses() {
        List<LocalChannel> local = List.of(new LocalChannel("alpha", "1-aaaaaaaa", true));
        Map<String, String> remote = Map.of();
        assertNull(JoinCheck.firstFailure(local, remote::get, JoinCheck.Side.SERVER));
        assertNull(JoinCheck.firstFailure(local, remote::get, JoinCheck.Side.CLIENT));
    }

    @Test
    void firstFailureInNamespaceOrder() {
        // Given out of order on purpose: the check goes by namespace order, so "alpha" fails first.
        List<LocalChannel> local = List.of(new LocalChannel("gamma", "1-cccccccc", false),
                new LocalChannel("beta", "1-bbbbbbbb", false), new LocalChannel("alpha", "1-aaaaaaaa", false));
        Map<String, String> remote = Map.of("beta", "1-bbbbbbbb", "gamma", "9-99999999");
        assertEquals(MISMATCH.formatted("alpha", "1-aaaaaaaa", "missing"),
                JoinCheck.firstFailure(local, remote::get, JoinCheck.Side.SERVER));
    }
}
