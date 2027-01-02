package net.zuretz.mapsyncerfix.mixin;

import com.mapsyncer.client.XaeroMapIntegrator;
import net.zuretz.mapsyncerfix.ClientSyncFixHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = XaeroMapIntegrator.class, remap = false)
public abstract class XaeroMapIntegratorMixin {
    @Inject(
            method = "cleanServerIP(Ljava/lang/String;)Ljava/lang/String;",
            at = @At("HEAD"),
            cancellable = true,
            remap = false
    )
    private static void mapsyncerFix$stripAutoModpackFragment(
            String rawIp,
            CallbackInfoReturnable<String> cir
    ) {
        if (rawIp == null) {
            cir.setReturnValue("Empty Address");
            return;
        }
        if (rawIp.indexOf('#') >= 0) {
            String stripped = ClientSyncFixHelper.stripAddressFragment(rawIp);
            cir.setReturnValue(XaeroMapIntegrator.cleanServerIP(stripped));
        }
    }
}
