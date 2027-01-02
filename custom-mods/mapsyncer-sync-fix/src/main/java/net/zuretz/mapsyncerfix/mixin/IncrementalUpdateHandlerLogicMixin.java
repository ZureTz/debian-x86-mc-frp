package net.zuretz.mapsyncerfix.mixin;

import com.mapsyncer.platform.Platform;
import com.mapsyncer.platform.PlatformManager;
import com.mapsyncer.server.ConversionOrchestrator;
import com.mapsyncer.server.IncrementalUpdateHandlerLogic;
import net.zuretz.mapsyncerfix.ScheduledUpdateStateHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Mixin(value = IncrementalUpdateHandlerLogic.class, remap = false)
public abstract class IncrementalUpdateHandlerLogicMixin {
    @Shadow(remap = false)
    private volatile LocalDateTime lastScheduledUpdate;

    private transient LocalDateTime mapsyncerFix$previousScheduledUpdate;

    @Inject(method = "checkScheduledMode()V", at = @At("HEAD"), remap = false)
    private void mapsyncerFix$restorePersistedScheduledUpdate(CallbackInfo ci) {
        try {
            if (this.lastScheduledUpdate == null) {
                Path cacheDir = ConversionOrchestrator.getCacheDir();
                Platform platform = PlatformManager.getPlatform();
                if (cacheDir != null && platform != null) {
                    LocalDateTime restored = ScheduledUpdateStateHelper.tryRestoreTodayScheduledUpdate(
                            cacheDir,
                            LocalDateTime.now(),
                            platform.getScheduledUpdateHour(),
                            platform.getScheduledUpdateMinute(),
                            ZoneId.systemDefault()
                    );
                    if (restored != null) {
                        this.lastScheduledUpdate = restored;
                    }
                }
            }
            this.mapsyncerFix$previousScheduledUpdate = this.lastScheduledUpdate;
        } catch (Throwable ignored) {
        }
    }

    @Inject(method = "checkScheduledMode()V", at = @At("RETURN"), remap = false)
    private void mapsyncerFix$persistScheduledUpdate(CallbackInfo ci) {
        try {
            LocalDateTime current = this.lastScheduledUpdate;
            if (current != null && !current.equals(this.mapsyncerFix$previousScheduledUpdate)) {
                ScheduledUpdateStateHelper.persistLastScheduledUpdate(
                        ConversionOrchestrator.getCacheDir(),
                        current
                );
            }
        } catch (Throwable ignored) {
        }
    }
}
