package net.fabricmc.fabric.api.block.v1;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.block.state.BlockState;

public interface FabricBlock {
    default BlockState getAppearance(
            BlockState state,
            BlockAndLightGetter renderView,
            BlockPos pos,
            Direction side,
            BlockState sourceState,
            BlockPos sourcePos) {
        return state;
    }
}
