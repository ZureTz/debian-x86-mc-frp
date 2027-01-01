package net.zuretz.easyauthtrusted.mixin;

import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.zuretz.easyauthtrusted.EasyAuthTrustedSubnetsMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Observes EasyAuth's {@code checkPremium} transition during {@code handleHello} so provisional
 * {@code UNKNOWN -> OnlineAccount.TRUE} marks are rolled back if Mojang verification or whitelist
 * fails before the player actually enters PLAY.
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
}
