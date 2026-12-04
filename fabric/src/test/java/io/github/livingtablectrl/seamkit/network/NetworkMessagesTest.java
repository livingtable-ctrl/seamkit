package io.github.livingtablectrl.seamkit.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.livingtablectrl.seamkit.compat.Ids;
import net.minecraft.network.protocol.PacketFlow;
import org.junit.jupiter.api.Test;

/** The exact disconnect texts (R144, R147). */
class NetworkMessagesTest {
    @Test
    void mismatchNamesNamespaceAndBothVersions() {
        assertEquals("Seam Kit channel 'bibliocraft' version mismatch: server 1-aaaaaaaa, client 1-bbbbbbbb. "
                        + "Install matching mod versions.",
                NetworkMessages.versionMismatch("bibliocraft", "1-aaaaaaaa", "1-bbbbbbbb"));
    }

    @Test
    void missingSideSaysMissing() {
        assertEquals("Seam Kit channel 'bibliocraft' version mismatch: server missing, client 1-bbbbbbbb. "
                        + "Install matching mod versions.",
                NetworkMessages.versionMismatch("bibliocraft", null, "1-bbbbbbbb"));
        assertEquals("Seam Kit channel 'bibliocraft' version mismatch: server 1-aaaaaaaa, client missing. "
                        + "Install matching mod versions.",
                NetworkMessages.versionMismatch("bibliocraft", "1-aaaaaaaa", null));
    }

    // R179: on Fabric a payload travels on its own id, so the text names the payload and no channel.
    @Test
    void unreadableByIdNamesPayloadOnly() {
        assertEquals("Seam Kit could not read payload seamkit_testmod:ping: 1 byte left over after decoding",
                NetworkMessages.unreadablePayload(Ids.of("seamkit_testmod", "ping"),
                        "1 byte left over after decoding"));
        assertEquals("Seam Kit could not read payload seamkit_testmod:ping: "
                        + NetworkMessages.arrivedBeforeReadyReason(PacketFlow.CLIENTBOUND),
                NetworkMessages.unreadablePayload(Ids.of("seamkit_testmod", "ping"),
                        NetworkMessages.arrivedBeforeReadyReason(PacketFlow.CLIENTBOUND)));
    }

    // R203: a version check that throws disconnects the login with this text before the login is released.
    @Test
    void versionCheckFailedNamesNamespaceAndException() {
        assertEquals("Seam Kit could not check the channel versions for 'bibliocraft': "
                        + "java.lang.IllegalStateException. Report this to the mod author.",
                NetworkMessages.versionCheckFailed("bibliocraft", new IllegalStateException("broken")));
    }

    @Test
    void unreadableNamesPayloadOrIndex() {
        assertEquals("Seam Kit could not read payload bibliocraft:open on channel 'bibliocraft:seamkit': "
                        + "2 bytes left over after decoding",
                NetworkMessages.unreadablePayload("bibliocraft", Ids.of("bibliocraft", "open"), 3,
                        "2 bytes left over after decoding"));
        assertEquals("Seam Kit could not read payload #200 on channel 'bibliocraft:seamkit': unknown index",
                NetworkMessages.unreadablePayload("bibliocraft", null, 200, "unknown index"));
    }

    // R163: a payload that arrives before the client can read it names its index or id and says why.
    @Test
    void arrivedBeforeLoginSaysSo() {
        String text = NetworkMessages.arrivedBeforeReady("bibliocraft", null, 3, PacketFlow.CLIENTBOUND);
        assertEquals("Seam Kit could not read payload #3 on channel 'bibliocraft:seamkit': it arrived before the "
                + "client had finished logging in (no local player or no registry access yet)", text);
        assertFalse(text.contains("(no index)"), text);
        assertEquals("Seam Kit could not read payload bibliocraft:open on channel 'bibliocraft:seamkit': it arrived "
                        + "before the client had finished logging in (no local player or no registry access yet)",
                NetworkMessages.arrivedBeforeReady("bibliocraft", Ids.of("bibliocraft", "open"), 0,
                        PacketFlow.CLIENTBOUND));
        assertEquals("Seam Kit could not read payload #0 on channel 'bibliocraft:seamkit': it arrived while the "
                        + "server had no registry access",
                NetworkMessages.arrivedBeforeReady("bibliocraft", null, 0, PacketFlow.SERVERBOUND));
        assertThrows(IllegalArgumentException.class,
                () -> NetworkMessages.arrivedBeforeReady("bibliocraft", null, -1, PacketFlow.CLIENTBOUND));
    }

    // R273 / R274: the server's refusal log line names the refused login and ends with the exact disconnect text. The
    // name is used verbatim: Forge passes the profile name, Fabric's login phase the login listener's user name.
    @Test
    void refusalLogLineNamesLoginAndText() {
        String text = NetworkMessages.versionMismatch("bibliocraft", "1-aaaaaaaa", null);
        assertEquals("Seam Kit refused Offline: Seam Kit channel 'bibliocraft' version mismatch: server 1-aaaaaaaa, "
                + "client missing. Install matching mod versions.", NetworkMessages.refusalLogLine("Offline", text));
        String userName = "com.mojang.authlib.GameProfile@1b2c3d[id=<null>,name=Offline,properties={},legacy=false]"
                + " (/127.0.0.1:50000)";
        assertEquals("Seam Kit refused " + userName + ": " + text, NetworkMessages.refusalLogLine(userName, text));
        assertThrows(NullPointerException.class, () -> NetworkMessages.refusalLogLine(null, text));
        assertThrows(NullPointerException.class, () -> NetworkMessages.refusalLogLine("Offline", null));
    }
}
