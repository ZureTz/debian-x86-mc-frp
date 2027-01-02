package net.zuretz.mapsyncerfix.mixin;

import com.mapsyncer.client.ClientHashManager;
import com.mapsyncer.util.PropertiesCacheIO;
import net.zuretz.mapsyncerfix.ClientSyncFixHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Path;

@Mixin(value = ClientHashManager.class, remap = false)
public abstract class ClientHashManagerMixin {
    @Shadow(remap = false)
    private static String buildRelativePath(Path file, Path baseDir) {
        throw new AssertionError("shadow");
    }

    @Inject(method = "isComputingMeta()Z", at = @At("HEAD"), remap = false)
    private static void mapsyncerFix$ensureRelativePathBuilderRegistered(
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (!ClientSyncFixHelper.hasCustomRelativePathBuilder()) {
            ClientSyncFixHelper.registerRelativePathBuilder(
                    (file, baseDir) -> buildRelativePath(file, baseDir)
            );
        }
    }

    @Inject(
            method = "resolveSyncTimestamp(Ljava/nio/file/Path;Lcom/mapsyncer/util/PropertiesCacheIO$TimestampHashEntry;)J",
            at = @At("HEAD"),
            cancellable = true,
            remap = false
    )
    private static void mapsyncerFix$keepZeroTimestampForBackfilledEntries(
            Path file,
            PropertiesCacheIO.TimestampHashEntry entry,
            CallbackInfoReturnable<Long> cir
    ) {
        if (entry != null && entry.timestampSeconds() <= 0L) {
            cir.setReturnValue(0L);
        }
    }
}
