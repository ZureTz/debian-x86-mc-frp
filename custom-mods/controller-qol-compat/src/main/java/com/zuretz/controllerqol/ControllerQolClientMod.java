package com.zuretz.controllerqol;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;

public final class ControllerQolClientMod implements ClientModInitializer {
    private static final Identifier HOTBAR_WHEEL_HUD_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "hotbar_wheel");

    @Override
    public void onInitializeClient() {
        LruToolSwitchManager.register();
        MobileWebInputServer.initialize();
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> MobileWebInputServer.shutdown());

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            HudHotbarWheelManager.onClientTick(mc);
            AnalogAutoSprintManager.onClientTick(mc);
            LruToolSwitchManager.onClientTick(mc);
        });
        HudElementRegistry.addLast(HOTBAR_WHEEL_HUD_ID, HudHotbarWheelManager::extractHudRenderState);
    }
}
