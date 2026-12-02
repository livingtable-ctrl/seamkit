package io.github.livingtablectrl.seamkit.component.vanilla;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.SeamCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.network.chat.Style;

/**
 * Lore lines shown under an item's name, the 1.20.1 stand-in for 1.21's {@code ItemLore}. On 1.20.1 they are the
 * item tag's {@code display.Lore}, a list of JSON strings.
 *
 * <p>Writing lore through {@code Components} follows vanilla 1.20.1 and has no line limit; only {@link #CODEC}
 * enforces {@link #MAX_LINES}, as 1.21's codec does.
 *
 * @param lines the lines, unstyled; copied on construction and never modified
 */
public record ItemLore(List<Component> lines) {
    /** No lore. Absent lore reads as this value, as 1.21 items always carry it. */
    public static final ItemLore EMPTY = new ItemLore(List.of());

    /** The most lines {@link #CODEC} accepts, as 1.21. */
    public static final int MAX_LINES = 256;

    /** A list of text components as JSON strings, at most {@link #MAX_LINES} long. */
    public static final Codec<ItemLore> CODEC = ValueCodecs.FLAT_TEXT.listOf()
            .flatXmap(ItemLore::checkSize, ItemLore::checkSize)
            .xmap(ItemLore::new, ItemLore::lines);

    /** At most {@link #MAX_LINES} text components, as 1.21. */
    public static final StreamCodec<RegistryFriendlyByteBuf, ItemLore> STREAM_CODEC =
            SeamCodecs.COMPONENT.apply(ByteBufCodecs.list(MAX_LINES)).map(ItemLore::new, ItemLore::lines);

    private static final Style LORE_STYLE = Style.EMPTY.withColor(ChatFormatting.DARK_PURPLE).withItalic(true);

    /**
     * Copies the lines.
     *
     * @param lines the lines; no element may be null
     */
    public ItemLore {
        lines = List.copyOf(lines);
    }

    /**
     * A copy with one more line at the end.
     *
     * @param line the line to add
     * @return the new lore
     */
    public ItemLore withLineAdded(Component line) {
        List<Component> added = new ArrayList<>(lines.size() + 1);
        added.addAll(lines);
        added.add(line);
        return new ItemLore(added);
    }

    /**
     * The lines as the tooltip shows them: each line's own style laid over dark purple italic, as 1.21's lore style.
     *
     * @return new styled copies of the lines
     */
    public List<Component> styledLines() {
        List<Component> styled = new ArrayList<>(lines.size());
        for (Component line : lines) {
            styled.add(ComponentUtils.mergeStyles(line.copy(), LORE_STYLE));
        }
        return List.copyOf(styled);
    }

    private static DataResult<List<Component>> checkSize(List<Component> lines) {
        return lines.size() <= MAX_LINES
                ? DataResult.success(lines)
                : DataResult.error(() -> "Lore has " + lines.size() + " lines; at most " + MAX_LINES + " are allowed");
    }
}
