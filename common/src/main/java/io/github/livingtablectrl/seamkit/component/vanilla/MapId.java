package io.github.livingtablectrl.seamkit.component.vanilla;

import com.mojang.serialization.Codec;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.netty.buffer.ByteBuf;

/**
 * The id of a map's saved data, the 1.20.1 stand-in for 1.21's {@code MapId}. On 1.20.1 it is the item tag's int
 * {@code map}.
 *
 * @param id the map number
 */
public record MapId(int id) {
    /** Stores the id as a bare int, as 1.21 does. */
    public static final Codec<MapId> CODEC = Codec.INT.xmap(MapId::new, MapId::id);

    /** The id as a var-int, as 1.21. */
    public static final StreamCodec<ByteBuf, MapId> STREAM_CODEC = ByteBufCodecs.VAR_INT.map(MapId::new, MapId::id);

    /**
     * The saved-data name of this map, as 1.21's {@code MapId#key()}.
     *
     * @return {@code "map_"} followed by the id
     */
    public String key() {
        return "map_" + id;
    }
}
