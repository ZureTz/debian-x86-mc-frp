package net.zuretz.mapsyncerfix.mixin;

import com.mapsyncer.client.MapSyncerCommandLogic;
import net.minecraft.client.Minecraft;
import net.zuretz.mapsyncerfix.ClientSyncFixHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = MapSyncerCommandLogic.class, remap = false)
public abstract class MapSyncerCommandLogicMixin {
    @Inject(
            method = "sendSyncRequest(Lnet/minecraft/client/Minecraft;Ljava/lang/String;ZZ)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mapsyncer/client/ClientTimestampCache;cacheFileExists()Z"
            ),
            remap = false
    )
    private static void mapsyncerFix$preserveExistingRegionZipsWhenCacheMissing(
            Minecraft mc,
            String dimensionId,
            boolean syncAll,
            boolean silent,
            CallbackInfo ci
    ) {
        ClientSyncFixHelper.ensureCacheInitializedIfRegionZipsExist(syncAll, dimensionId);
    }
}
