package net.minecraft.world.level.storage;

import net.minecraft.core.BlockPos;

public interface LevelData {
    final class RespawnData {
        public BlockPos pos() {
            throw new AssertionError("stub");
        }
    }
}
