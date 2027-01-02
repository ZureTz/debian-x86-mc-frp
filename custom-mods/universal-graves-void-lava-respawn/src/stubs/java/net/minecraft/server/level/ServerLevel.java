package net.minecraft.server.level;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelData;

public class ServerLevel extends Level {
    public int getMinY() {
        throw new AssertionError("stub");
    }

    public int getMaxY() {
        throw new AssertionError("stub");
    }

    public BlockState getBlockState(BlockPos pos) {
        throw new AssertionError("stub");
    }

    public MinecraftServer getServer() {
        throw new AssertionError("stub");
    }

    public ResourceKey<Level> dimension() {
        throw new AssertionError("stub");
    }

    public LevelData.RespawnData getRespawnData() {
        throw new AssertionError("stub");
    }
}
