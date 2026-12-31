package com.zuretz.diagonalwindowscontinuity.mixin;

import com.zuretz.diagonalwindowscontinuity.DiagonalGlassPaneCompat;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(IronBarsBlock.class)
public abstract class IronBarsBlockMixin {
    @Inject(method = "skipRendering", at = @At("HEAD"), cancellable = true)
    private void diagonalWindowsContinuity$skipRenderingAcrossVariants(
            BlockState state, BlockState adjacentState, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (DiagonalGlassPaneCompat.shouldSkipRenderingAcrossVariants(state, adjacentState, direction)) {
            cir.setReturnValue(true);
        }
    }
}
