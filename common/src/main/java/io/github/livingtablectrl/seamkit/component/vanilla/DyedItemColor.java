package io.github.livingtablectrl.seamkit.component.vanilla;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Decoder;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.component.Components;
import io.github.livingtablectrl.seamkit.component.DataComponents;
import io.netty.buffer.ByteBuf;
import java.util.Optional;
import net.minecraft.world.item.ItemStack;

/**
 * A dye colour, the 1.20.1 stand-in for 1.21's {@code DyedItemColor}. On 1.20.1 it is the item tag's
 * {@code display.color}, and a hidden tooltip line is {@code HideFlags} bit 64.
 *
 * <p>1.21's {@code applyDyes} is not mirrored; on 1.20.1 use {@code DyeableLeatherItem.dyeArmor}.
 *
 * @param rgb the colour as {@code 0xRRGGBB}
 * @param showInTooltip whether the "Dyed" tooltip line is shown
 */
public record DyedItemColor(int rgb, boolean showInTooltip) {
    /** The default colour of undyed leather armour, as 1.21's {@code DyedItemColor.LEATHER_COLOR}. */
    public static final int LEATHER_COLOR = -6265536;

    private static final Codec<DyedItemColor> FULL_CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.INT.fieldOf("rgb").forGetter(DyedItemColor::rgb),
                    ValueCodecs.SHOW_IN_TOOLTIP.forGetter(DyedItemColor::showInTooltip))
            .apply(instance, DyedItemColor::new));

    /**
     * {@code {rgb: int, show_in_tooltip: bool}}, the flag defaulting to true and left out when true; a bare int
     * also decodes, with the tooltip shown. The same shapes as 1.21.
     */
    public static final Codec<DyedItemColor> CODEC = Codec.of(FULL_CODEC, new Decoder<>() {
        @Override
        public <T> DataResult<Pair<DyedItemColor, T>> decode(DynamicOps<T> ops, T input) {
            Optional<Number> bare = ops.getNumberValue(input).result();
            if (bare.isPresent()) {
                return DataResult.success(Pair.of(new DyedItemColor(bare.get().intValue(), true), ops.empty()));
            }
            return FULL_CODEC.decode(ops, input);
        }
    });

    /** The colour as an int, then the tooltip flag, as 1.21. */
    public static final StreamCodec<ByteBuf, DyedItemColor> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.INT, DyedItemColor::rgb,
            ByteBufCodecs.BOOL, DyedItemColor::showInTooltip,
            DyedItemColor::new);

    /**
     * The stack's dye colour with full alpha, or the given default when it has none. Mirrors 1.21's
     * {@code DyedItemColor.getOrDefault}.
     *
     * @param stack the stack
     * @param defaultColor returned when the stack has no dye colour
     * @return {@code rgb | 0xFF000000}, or the default
     */
    public static int getOrDefault(ItemStack stack, int defaultColor) {
        DyedItemColor dyed = Components.get(stack, DataComponents.DYED_COLOR);
        return dyed != null ? dyed.rgb() | 0xFF000000 : defaultColor;
    }

    /**
     * A copy with a different tooltip setting.
     *
     * @param showInTooltip whether the tooltip line is shown
     * @return the copy
     */
    public DyedItemColor withTooltip(boolean showInTooltip) {
        return new DyedItemColor(rgb, showInTooltip);
    }
}
