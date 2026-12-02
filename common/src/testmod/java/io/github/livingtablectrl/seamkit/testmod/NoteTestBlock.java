package io.github.livingtablectrl.seamkit.testmod;

import io.github.livingtablectrl.seamkit.component.BlockEntityComponents;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * {@code seamkit_testmod:note_block_test}: a block with a {@link NoteTestBlockEntity}, wired the way a 1.20.1 port
 * wires implicit components: {@code applyFromItem} on placement (1.21 does it itself), with the hover name applied
 * by hand when it returns false (a stack carrying only vanilla block-entity data), drops through the
 * {@code seamkit:copy_components} loot function, and pick block left to vanilla (no {@code collectToItem} in
 * {@code getCloneItemStack}).
 */
public class NoteTestBlock extends BaseEntityBlock {
    public NoteTestBlock() {
        super(Properties.of().strength(0.5F));
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new NoteTestBlockEntity(pos, state);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer,
            ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        BlockEntity be = level.getBlockEntity(pos);
        // A stack carrying only vanilla block-entity data gets nothing applied, its custom name included, so the
        // block applies the hover name itself, as vanilla 1.20.1 container blocks do.
        if (be != null && !BlockEntityComponents.applyFromItem(be, stack) && stack.hasCustomHoverName()
                && be instanceof NoteTestBlockEntity note) {
            note.setCustomName(stack.getHoverName());
        }
    }
}
