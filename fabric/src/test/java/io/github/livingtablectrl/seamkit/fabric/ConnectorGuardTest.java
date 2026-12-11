package io.github.livingtablectrl.seamkit.fabric;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Set;
import org.junit.jupiter.api.Test;

/** The Fabric build's refusal to run under Sinytra Connector (R311). */
class ConnectorGuardTest {
    private static final String TEXT = "seamkit-fabric is running under Sinytra Connector next to Forge; "
            + "install only the Forge build of Seam Kit (seamkit-forge).";

    @Test
    void refusesUnderConnectorModId() {
        // Connector's Forge mod id, as its jar-in-jar mods.toml declares it.
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> SeamKitFabric.refuseUnderConnector(Set.of("forge", "connectormod", "fabric_api")::contains));
        assertEquals(TEXT, e.getMessage());
    }

    @Test
    void refusesUnderLegacyConnectorId() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> SeamKitFabric.refuseUnderConnector(Set.of("connector")::contains));
        assertEquals(TEXT, e.getMessage());
    }

    @Test
    void allowsPlainFabric() {
        assertDoesNotThrow(() -> SeamKitFabric.refuseUnderConnector(
                Set.of("fabricloader", "fabric-api", "minecraft", "java", "seamkit")::contains));
    }
}
