package net.zuretz.gravesrespawn.mixin;

import eu.pb4.graves.other.GraveUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.zuretz.gravesrespawn.GravesVoidLavaRespawnMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GraveUtils.class)
public abstract class GraveUtilsMixin {
    @Inject(
            method = "createGrave(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;)V",
            at = @At("HEAD")
    )
    private static void gravesRespawn$beforeCreateGrave(
            ServerPlayer player,
            ServerLevel level,
            DamageSource source,
            CallbackInfo ci
    ) {
        GravesVoidLavaRespawnMod.beginCreateGrave(player, level, source);
    }

    @Inject(
            method = "findGravePosition(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;IZ)Leu/pb4/graves/other/GraveUtils$BlockCheckResult;",
            at = @At("HEAD"),
            cancellable = true
    )
    private static void gravesRespawn$overrideFindGravePosition(
            ServerPlayer player,
            ServerLevel level,
            BlockPos blockPos,
            int maxDistance,
            boolean replaceAnyBlock,
            CallbackInfoReturnable<GraveUtils.BlockCheckResult> cir
    ) {
        GraveUtils.BlockCheckResult overridden = GravesVoidLavaRespawnMod.overrideFindGravePosition();
        if (overridden != null) {
            cir.setReturnValue(overridden);
        }
    }

    @Redirect(
            method = "createGrave(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;level()Lnet/minecraft/server/level/ServerLevel;"
            )
    )
    private static ServerLevel gravesRespawn$redirectTargetLevel(ServerPlayer player) {
        return GravesVoidLavaRespawnMod.resolveTargetLevelOrPlayerLevel(player);
    }

    @Inject(
            method = "createGrave(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;)V",
            at = @At("RETURN")
    )
    private static void gravesRespawn$afterCreateGrave(
            ServerPlayer player,
            ServerLevel level,
            DamageSource source,
            CallbackInfo ci
    ) {
        GravesVoidLavaRespawnMod.finishCreateGrave(player);
    }
}
