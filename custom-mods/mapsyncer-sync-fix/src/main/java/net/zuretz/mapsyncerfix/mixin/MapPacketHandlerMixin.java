package net.zuretz.mapsyncerfix.mixin;

import com.mapsyncer.client.MapPacketHandler;
import net.zuretz.mapsyncerfix.ClientSyncFixHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Path;

@Mixin(value = MapPacketHandler.class, remap = false)
public abstract class MapPacketHandlerMixin {
    @Inject(
            method = "handleMultiEntryCacheReuseAsync(Ljava/lang/String;Ljava/lang/Runnable;)V",
            at = @At("HEAD"),
            remap = false
    )
    private static void mapsyncerFix$captureActiveXaeroDirOnMainThread(
            String serverName,
            Runnable onComplete,
            CallbackInfo ci
    ) {
        ClientSyncFixHelper.captureMainThreadDirs();
    }

    @Inject(
            method = "handleMultiEntryCacheReuse(Ljava/nio/file/Path;Ljava/lang/String;Ljava/lang/String;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false
    )
    private static void mapsyncerFix$safeNonDestructiveCacheReuse(
            Path worldMapDir,
            String currentIp,
            String serverName,
            CallbackInfo ci
    ) {
        ClientSyncFixHelper.handleSafeCacheReuse(worldMapDir, currentIp, serverName);
        ci.cancel();
    }
}
