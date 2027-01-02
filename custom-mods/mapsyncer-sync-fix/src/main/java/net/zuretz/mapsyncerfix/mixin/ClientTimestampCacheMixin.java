package net.zuretz.mapsyncerfix.mixin;

import com.mapsyncer.client.ClientHashManager;
import com.mapsyncer.client.ClientTimestampCache;
import com.mapsyncer.util.PropertiesCacheIO;
import net.zuretz.mapsyncerfix.ClientSyncFixHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ForkJoinWorkerThread;

@Mixin(value = ClientTimestampCache.class, remap = false)
public abstract class ClientTimestampCacheMixin {
    @Shadow(remap = false)
    private Path cacheFile;

    @Shadow(remap = false)
    private volatile Set<String> syncDimensions;

    private transient volatile boolean mapsyncerFix$backfilling;

    @Inject(method = "getAll()Ljava/util/Map;", at = @At("HEAD"), remap = false)
    private void mapsyncerFix$backfillUncachedZipsBeforeHashScan(
            CallbackInfoReturnable<Map<String, PropertiesCacheIO.TimestampHashEntry>> cir
    ) {
        if (this.mapsyncerFix$backfilling) {
            return;
        }
        if (!(Thread.currentThread() instanceof ForkJoinWorkerThread)) {
            return;
        }
        if (!ClientHashManager.isComputingMeta()) {
            return;
        }
        Path file = this.cacheFile;
        if (file == null || file.getParent() == null) {
            return;
        }
        this.mapsyncerFix$backfilling = true;
        try {
            ClientSyncFixHelper.backfillUncachedRegionZips(
                    file.getParent(),
                    (ClientTimestampCache) (Object) this
            );
        } catch (Throwable ignored) {
        } finally {
            this.mapsyncerFix$backfilling = false;
        }
    }

    @Inject(method = "markSyncCompleteState()V", at = @At("HEAD"), remap = false)
    private void mapsyncerFix$recordCompletedFullSyncServerGen(CallbackInfo ci) {
        try {
            Set<String> dims = this.syncDimensions;
            if (dims != null && dims.contains("all")
                    && this.cacheFile != null
                    && this.cacheFile.getParent() != null) {
                ClientSyncFixHelper.recordCompletedFullSync(
                        this.cacheFile.getParent(),
                        ClientSyncFixHelper.getLatestServerGenTimestamp()
                );
            }
        } catch (Throwable ignored) {
        }
    }
}
