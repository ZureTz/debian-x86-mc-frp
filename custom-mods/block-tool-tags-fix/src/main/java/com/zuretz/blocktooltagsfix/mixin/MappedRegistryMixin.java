package com.zuretz.blocktooltagsfix.mixin;

import com.zuretz.blocktooltagsfix.BlockToolTagSynchronizer;
import net.minecraft.core.MappedRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MappedRegistry.class)
public abstract class MappedRegistryMixin<T> {
    @Inject(method = "refreshTagsInHolders", at = @At("RETURN"))
    private void blockToolTagsFix$afterRefreshTagsInHolders(CallbackInfo ci) {
        BlockToolTagSynchronizer.onRefreshTagsInHolders((MappedRegistry<?>) (Object) this);
    }
}
