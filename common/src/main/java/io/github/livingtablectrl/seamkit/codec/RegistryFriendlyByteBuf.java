package io.github.livingtablectrl.seamkit.codec;

import io.netty.buffer.ByteBuf;
import java.util.function.Function;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;

/**
 * A {@link FriendlyByteBuf} that also carries the {@link RegistryAccess} needed by registry-aware codecs. Mirrors
 * the 1.21 class of the same name; in a backport only the import changes.
 */
public class RegistryFriendlyByteBuf extends FriendlyByteBuf {
    private final RegistryAccess registryAccess;

    /**
     * Wraps a buffer. Reads and writes go straight through to the source buffer.
     *
     * @param source the buffer to wrap
     * @param access the registries available to codecs using this buffer
     */
    public RegistryFriendlyByteBuf(ByteBuf source, RegistryAccess access) {
        super(source);
        this.registryAccess = access;
    }

    /**
     * Returns the registries available to codecs using this buffer.
     *
     * @return the registry access
     */
    public RegistryAccess registryAccess() {
        return this.registryAccess;
    }

    /**
     * Creates a function that wraps any buffer in a {@link RegistryFriendlyByteBuf} over the given access.
     *
     * @param access the registries the wrapped buffers carry
     * @return the wrapping function
     */
    public static Function<ByteBuf, RegistryFriendlyByteBuf> decorator(RegistryAccess access) {
        return buf -> new RegistryFriendlyByteBuf(buf, access);
    }
}
