package net.minecraft.world.level.block.state;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;

public class BlockState {
    public boolean isAir() {
        return false;
    }

    public float getDestroySpeed(BlockGetter level, BlockPos pos) {
        return 0.0f;
    }

    public boolean requiresCorrectToolForDrops() {
        return false;
    }
}
