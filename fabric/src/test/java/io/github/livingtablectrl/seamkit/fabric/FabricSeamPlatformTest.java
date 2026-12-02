package io.github.livingtablectrl.seamkit.fabric;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Lifecycle;
import io.github.livingtablectrl.seamkit.compat.Ids;
import net.minecraft.SharedConstants;
import net.minecraft.core.MappedRegistry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The Fabric registration path on a private registry. The unit-test JVM never freezes the built-in registries
 * (Fabric freezes them at server start), so a call on the real loot function registry would register for real.
 */
class FabricSeamPlatformTest {
    private static final ResourceLocation ID = Ids.of("seamkit_fabrictest", "thing");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static MappedRegistry<String> registry() {
        return new MappedRegistry<>(ResourceKey.createRegistryKey(Ids.of("seamkit_fabrictest", "strings")),
                Lifecycle.stable());
    }

    @Test
    void registersWhileOpen() {
        MappedRegistry<String> open = registry();
        assertTrue(FabricSeamPlatform.registerUnlessFrozen(open, ID, "value"));
        assertEquals("value", open.get(ID));
    }

    @Test
    void frozenRegistryReportsTooLateAndChangesNothing() {
        MappedRegistry<String> frozen = registry();
        frozen.freeze();
        assertFalse(FabricSeamPlatform.registerUnlessFrozen(frozen, ID, "value"),
                "a frozen registry is reported as too late, never vanilla's bare exception");
        assertFalse(frozen.containsKey(ID), "nothing is half-registered");
    }

    @Test
    void otherFailuresPassThrough() {
        MappedRegistry<String> open = registry();
        FabricSeamPlatform.registerUnlessFrozen(open, ID, "value");
        // A duplicate id is not "too late": the registry's own error (a RuntimeException under Fabric) is kept.
        assertThrows(RuntimeException.class, () -> FabricSeamPlatform.registerUnlessFrozen(open, ID, "other"));
    }
}
