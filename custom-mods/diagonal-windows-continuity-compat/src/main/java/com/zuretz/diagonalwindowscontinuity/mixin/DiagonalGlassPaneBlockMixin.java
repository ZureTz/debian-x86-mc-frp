package com.zuretz.diagonalwindowscontinuity.mixin;

import com.zuretz.diagonalwindowscontinuity.DiagonalGlassPaneCompat;
import fuzs.diagonalblocks.common.api.v2.block.DiagonalGlassPaneBlock;
import net.fabricmc.fabric.api.block.v1.FabricBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(DiagonalGlassPaneBlock.class)
public abstract class DiagonalGlassPaneBlockMixin implements FabricBlock {
    @Override
    public BlockState getAppearance(
            BlockState state,
            BlockAndLightGetter renderView,
            BlockPos pos,
            Direction side,
            BlockState sourceState,
            BlockPos sourcePos) {
        return DiagonalGlassPaneCompat.toVanillaAppearance(state);
    }
}
