package net.zuretz.tweakeroosmarttool.mixin;

import fi.dy.masa.tweakeroo.util.InventoryUtils;
import net.minecraft.core.BlockPos;
import net.zuretz.tweakeroosmarttool.TweakerooSmartToolSwitchHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = InventoryUtils.class, remap = false)
public abstract class InventoryUtilsMixin {
    @Inject(
            method = "trySwitchToEffectiveTool(Lnet/minecraft/core/BlockPos;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false
    )
    private static void tweakerooSmartToolSwitch$onTrySwitchToEffectiveTool(
            BlockPos pos,
            CallbackInfo ci
    ) {
        TweakerooSmartToolSwitchHelper.handleTrySwitchToEffectiveTool(pos);
        ci.cancel();
    }
}
