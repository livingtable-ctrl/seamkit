package io.github.livingtablectrl.seamkit.testmod;

import io.github.livingtablectrl.seamkit.component.DataComponents;
import io.github.livingtablectrl.seamkit.component.SeamImplicitComponents;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemContainerContents;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Holds a {@link Note}, some contents and a custom name; moves them to and from its item as the
 * {@code seamkit_testmod:note}, {@code minecraft:container} and {@code minecraft:custom_name} components, the way a
 * ported container collects a kit component next to vanilla ones. Its own NBT keeps the contents under
 * {@code contents}, not {@code Items}, so only the components (never vanilla's {@code BlockEntityTag} merge) can
 * restore them from a dropped item.
 */
public class NoteTestBlockEntity extends BlockEntity implements SeamImplicitComponents {
    private static final String NOTE_KEY = "note";
    private static final String CONTENTS_KEY = "contents";
    private static final String NAME_KEY = "CustomName";
    private Note note = Note.EMPTY;
    private ItemContainerContents contents = ItemContainerContents.EMPTY;
    @Nullable
    private Component customName;

    public NoteTestBlockEntity(BlockPos pos, BlockState state) {
        super(SeamTestMod.NOTE_BLOCK_ENTITY.get(), pos, state);
    }

    public Note note() {
        return note;
    }

    public void setNote(Note note) {
        this.note = note;
    }

    public ItemContainerContents contents() {
        return contents;
    }

    @Nullable
    public Component customName() {
        return customName;
    }

    public void setCustomName(@Nullable Component customName) {
        this.customName = customName;
    }

    @Override
    public void applyImplicitComponents(ComponentReader in) {
        note = in.getOrDefault(SeamTestMod.NOTE, Note.EMPTY);
        contents = in.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        customName = in.get(DataComponents.CUSTOM_NAME);
    }

    @Override
    public void collectImplicitComponents(ComponentWriter out) {
        out.set(SeamTestMod.NOTE, note)
                .set(DataComponents.CONTAINER, contents)
                .set(DataComponents.CUSTOM_NAME, customName);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        note = tag.contains(NOTE_KEY)
                ? Note.CODEC.parse(NbtOps.INSTANCE, tag.get(NOTE_KEY)).result().orElse(Note.EMPTY)
                : Note.EMPTY;
        contents = tag.contains(CONTENTS_KEY)
                ? ItemContainerContents.CODEC.parse(NbtOps.INSTANCE, tag.get(CONTENTS_KEY)).result()
                        .orElse(ItemContainerContents.EMPTY)
                : ItemContainerContents.EMPTY;
        customName = tag.contains(NAME_KEY) ? Component.Serializer.fromJson(tag.getString(NAME_KEY)) : null;
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (!note.equals(Note.EMPTY)) {
            Note.CODEC.encodeStart(NbtOps.INSTANCE, note).result().ifPresent(encoded -> tag.put(NOTE_KEY, encoded));
        }
        if (!contents.equals(ItemContainerContents.EMPTY)) {
            ItemContainerContents.CODEC.encodeStart(NbtOps.INSTANCE, contents).result()
                    .ifPresent(encoded -> tag.put(CONTENTS_KEY, encoded));
        }
        if (customName != null) {
            tag.putString(NAME_KEY, Component.Serializer.toJson(customName));
        }
    }
}
