package net.minecraft.world.level.block;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

public class IronBarsBlock extends CrossCollisionBlock {
    protected boolean skipRendering(BlockState state, BlockState adjacentState, Direction direction) {
        return false;
    }
}
