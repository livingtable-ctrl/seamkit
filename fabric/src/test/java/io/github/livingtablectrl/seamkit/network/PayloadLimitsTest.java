package io.github.livingtablectrl.seamkit.network;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.livingtablectrl.seamkit.compat.Ids;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/** The 1.20.1 custom payload size limits (R125). */
class PayloadLimitsTest {
    private static final ResourceLocation ID = Ids.of("demo", "big");

    @Test
    void serverboundExactLimitPasses() {
        assertEquals(32767, PayloadLimits.SERVERBOUND_MAX);
        assertDoesNotThrow(() -> PayloadLimits.check(ID, 32767, PacketFlow.SERVERBOUND, 0));
        assertDoesNotThrow(() -> PayloadLimits.check(ID, 32760, PacketFlow.SERVERBOUND, 7));
        assertDoesNotThrow(() -> PayloadLimits.check(ID, 0, PacketFlow.SERVERBOUND, 0));
    }

    @Test
    void serverboundOverheadThrowsNamingIdAndLimit() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> PayloadLimits.check(ID, 32767, PacketFlow.SERVERBOUND, 1));
        assertEquals("Payload demo:big is 32768 bytes; the 1.20.1 serverbound limit is 32767", e.getMessage());
    }

    @Test
    void clientboundExactLimitPassesOneMoreThrows() {
        assertEquals(1048576, PayloadLimits.CLIENTBOUND_MAX);
        assertDoesNotThrow(() -> PayloadLimits.check(ID, 1048576, PacketFlow.CLIENTBOUND, 0));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> PayloadLimits.check(ID, 1048577, PacketFlow.CLIENTBOUND, 0));
        assertEquals("Payload demo:big is 1048577 bytes; the 1.20.1 clientbound limit is 1048576", e.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> PayloadLimits.check(ID, 1048576, PacketFlow.CLIENTBOUND, 1));
    }

    @Test
    void negativeInputRejected() {
        assertThrows(IllegalArgumentException.class, () -> PayloadLimits.check(ID, -1, PacketFlow.SERVERBOUND, 0));
        assertThrows(IllegalArgumentException.class, () -> PayloadLimits.check(ID, 0, PacketFlow.CLIENTBOUND, -1));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> PayloadLimits.check(ID, Integer.MAX_VALUE, PacketFlow.SERVERBOUND, 1));
        assertTrue(e.getMessage().contains("is 2147483648 bytes; the 1.20.1 serverbound limit is 32767"),
                e.getMessage());
        e = assertThrows(IllegalArgumentException.class,
                () -> PayloadLimits.check(ID, Integer.MAX_VALUE, PacketFlow.CLIENTBOUND, Integer.MAX_VALUE));
        assertTrue(e.getMessage().contains("is 4294967294 bytes"), e.getMessage());
        assertThrows(NullPointerException.class, () -> PayloadLimits.check(null, 1, PacketFlow.SERVERBOUND, 0));
        assertThrows(NullPointerException.class, () -> PayloadLimits.check(ID, 1, null, 0));
    }
}
