package io.github.livingtablectrl.seamkit.testmod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.netty.buffer.ByteBuf;

/**
 * The test mod's component value: a note held by the note test block and its item.
 *
 * @param text the text
 * @param count the count
 */
public record Note(String text, int count) {
    /** The default note, never written to an item. */
    public static final Note EMPTY = new Note("", 0);

    /** The persistent codec. */
    public static final Codec<Note> CODEC = RecordCodecBuilder.create(i -> i.group(
                    Codec.STRING.fieldOf("text").forGetter(Note::text),
                    Codec.INT.fieldOf("count").forGetter(Note::count))
            .apply(i, Note::new));

    /** The network codec. */
    public static final StreamCodec<ByteBuf, Note> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, Note::text,
            ByteBufCodecs.VAR_INT, Note::count,
            Note::new);
}
