package io.github.livingtablectrl.seamkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.livingtablectrl.seamkit.compat.Ids;
import net.minecraft.ResourceLocationException;
import org.junit.jupiter.api.Test;

class IdsTest {
    @Test
    void ofBuildsNamespacedString() {
        assertEquals("a:b", Ids.of("a", "b").toString());
    }

    @Test
    void parseMatchesOf() {
        assertEquals(Ids.of("a", "b"), Ids.parse("a:b"));
    }

    @Test
    void defaultNamespaceIsMinecraft() {
        assertEquals("minecraft", Ids.withDefaultNamespace("x").getNamespace());
    }

    @Test
    void invalidNamespaceThrows() {
        assertThrows(ResourceLocationException.class, () -> Ids.of("A", "b"));
    }

    @Test
    void invalidParseThrows() {
        assertThrows(ResourceLocationException.class, () -> Ids.parse("a:B"));
    }
}
