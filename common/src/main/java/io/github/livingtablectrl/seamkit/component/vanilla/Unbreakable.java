package io.github.livingtablectrl.seamkit.component.vanilla;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.netty.buffer.ByteBuf;

/**
 * Marks an item as unbreakable, the 1.20.1 stand-in for 1.21's {@code Unbreakable}. On 1.20.1 it is the item tag's
 * {@code Unbreakable:1b}, and a hidden tooltip line is {@code HideFlags} bit 4.
 *
 * @param showInTooltip whether the "Unbreakable" tooltip line is shown
 */
public record Unbreakable(boolean showInTooltip) {
    /** {@code {show_in_tooltip: bool}}, the field defaulting to true and left out when true, as in 1.21. */
    public static final Codec<Unbreakable> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    ValueCodecs.SHOW_IN_TOOLTIP.forGetter(Unbreakable::showInTooltip))
            .apply(instance, Unbreakable::new));

    /** The tooltip flag as a boolean, as 1.21. */
    public static final StreamCodec<ByteBuf, Unbreakable> STREAM_CODEC =
            ByteBufCodecs.BOOL.map(Unbreakable::new, Unbreakable::showInTooltip);

    /**
     * A copy with a different tooltip setting.
     *
     * @param showInTooltip whether the tooltip line is shown
     * @return the copy
     */
    public Unbreakable withTooltip(boolean showInTooltip) {
        return new Unbreakable(showInTooltip);
    }
}
