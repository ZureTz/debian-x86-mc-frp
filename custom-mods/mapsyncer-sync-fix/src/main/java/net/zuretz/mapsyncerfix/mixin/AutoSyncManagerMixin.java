package net.zuretz.mapsyncerfix.mixin;

import com.mapsyncer.client.AutoSyncManager;
import com.mapsyncer.client.ClientTimestampCache;
import com.mapsyncer.util.PropertiesCacheIO;
import net.zuretz.mapsyncerfix.ClientSyncFixHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Path;

@Mixin(value = AutoSyncManager.class, remap = false)
public abstract class AutoSyncManagerMixin {
    @Inject(method = "shouldAutoSyncOnJoin(JI)Z", at = @At("HEAD"), remap = false)
    private static void mapsyncerFix$captureServerGenTimeOnJoin(
            long serverGenTime,
            int intervalMinutes,
            CallbackInfoReturnable<Boolean> cir
    ) {
        ClientSyncFixHelper.onServerJoinCheck(serverGenTime);
    }

    @Inject(method = "hasPendingResume()Z", at = @At("HEAD"), cancellable = true, remap = false)
    private static void mapsyncerFix$resolvePendingResumeBeforeCacheInit(
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (ClientTimestampCache.getLastBaseDir() == null) {
            cir.setReturnValue(ClientSyncFixHelper.inspectEffectiveJoinCache().needsResume());
        }
    }

    @Inject(method = "getClientLastSyncTimestamp()J", at = @At("HEAD"), cancellable = true, remap = false)
    private static void mapsyncerFix$resolveClientLastSyncTimestampFromDisk(
            CallbackInfoReturnable<Long> cir
    ) {
        long best = ClientSyncFixHelper.inspectEffectiveJoinCache().lastSyncTimestampSeconds();
        Path lastBaseDir = ClientTimestampCache.getLastBaseDir();
        if (lastBaseDir != null) {
            try {
                ClientTimestampCache cache = ClientTimestampCache.getInstance(lastBaseDir);
                if (cache != null) {
                    for (PropertiesCacheIO.TimestampHashEntry entry : cache.getAll().values()) {
                        if (entry != null && entry.timestampSeconds() > best) {
                            best = entry.timestampSeconds();
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        cir.setReturnValue(best);
    }
}
