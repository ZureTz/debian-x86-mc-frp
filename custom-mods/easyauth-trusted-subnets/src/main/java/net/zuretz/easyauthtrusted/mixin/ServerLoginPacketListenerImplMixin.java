package net.zuretz.easyauthtrusted.mixin;

import com.mojang.authlib.GameProfile;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.zuretz.easyauthtrusted.EasyAuthTrustedSubnetsMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1. Observes EasyAuth's {@code checkPremium} transition during {@code handleHello} so provisional
 *    {@code UNKNOWN -> OnlineAccount.TRUE} marks are rolled back if Mojang verification or whitelist
 *    fails before entering CONFIGURATION.
 * 2. Fixes EasyAuth 3.5.3's {@code forced-offline-uuid=true} timing on MC 26.4.1: EasyAuth only
 *    replaces {@code resolvedUserProfile} in Fabric's {@code QUERY_START} event, which runs AFTER
 *    AutoModpack's login authorization check and AFTER {@code tick()} has already loaded the stale
 *    Mojang-UUID {@code GameProfile} onto the stack for {@code verifyLoginAndFinishConnectionSetup}.
 *    Swapping the {@code GameProfile} parameter at the head of {@code applyConnectionEncryption}
 *    (after Mojang {@code hasJoined} has cryptographically succeeded and BEFORE storing
 *    {@code resolvedUserProfile} and publishing {@code State.APPLYING_ENCRYPTION}) guarantees
 *    thread-safe happens-before visibility and ensures AutoModpack, vanilla whitelist, playerdata,
 *    LuckPerms, and the client all consistently receive the offline UUID.
 */
@Mixin(ServerLoginPacketListenerImpl.class)
public abstract class ServerLoginPacketListenerImplMixin {
    @Inject(
            method = "handleHello(Lnet/minecraft/network/protocol/login/ServerboundHelloPacket;)V",
            at = @At("HEAD")
    )
    private void easyAuthTrusted$beforeHandleHello(ServerboundHelloPacket packet, CallbackInfo ci) {
        EasyAuthTrustedSubnetsMod.beforeHandleHello((ServerLoginPacketListenerImpl) (Object) this, packet);
    }

    @Inject(
            method = "handleHello(Lnet/minecraft/network/protocol/login/ServerboundHelloPacket;)V",
            at = @At("RETURN")
    )
    private void easyAuthTrusted$afterHandleHello(ServerboundHelloPacket packet, CallbackInfo ci) {
        EasyAuthTrustedSubnetsMod.afterHandleHello((ServerLoginPacketListenerImpl) (Object) this);
    }

    @ModifyVariable(
            method = "applyConnectionEncryption(Lcom/mojang/authlib/GameProfile;Lnet/minecraft/util/crypto/SessionKeys;)V",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0
    )
    private GameProfile easyAuthTrusted$forceOfflineProfileEarly(GameProfile profile) {
        return EasyAuthTrustedSubnetsMod.maybeForceOfflineProfile(profile);
    }
}
