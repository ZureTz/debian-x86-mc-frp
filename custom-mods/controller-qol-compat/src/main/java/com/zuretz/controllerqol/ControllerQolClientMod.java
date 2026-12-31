package com.zuretz.controllerqol;

import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;

public final class ControllerQolClientMod implements ClientModInitializer {
    private static final Identifier HOTBAR_WHEEL_HUD_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "hotbar_wheel");
    private static final Identifier TECH_STATUS_HUD_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "tech_status");

    @Override
    public void onInitializeClient() {
        ensureSyncmaticaDirectories();
        LruToolSwitchManager.register();
        MobileWebInputServer.initialize();
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> MobileWebInputServer.shutdown());

        ClientTickEvents.START_CLIENT_TICK.register(LitematicaControllerBridge::onClientTickStart);
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            HudHotbarWheelManager.onClientTick(mc);
            AnalogAutoSprintManager.onClientTick(mc);
            LruToolSwitchManager.onClientTick(mc);
            LitematicaControllerBridge.onClientTickEnd(mc);
        });
        HudElementRegistry.addLast(HOTBAR_WHEEL_HUD_ID, HudHotbarWheelManager::extractHudRenderState);
        HudElementRegistry.addLast(TECH_STATUS_HUD_ID, LitematicaControllerBridge::extractHudRenderState);
    }

    /**
     * Workaround for an upstream bug in Syncmatica 0.3.21 (ch.endte.syncmatica.Context.<init>):
     * Syncmatica calls single-level Files.createDirectory(GAME_ROOT/schematics/sync) on server join,
     * which throws NoSuchFileException and disconnects fresh clients before schematics/ exists.
     */
    private static void ensureSyncmaticaDirectories() {
        if (!TechModBridge.hasSyncmatica() && !TechModBridge.hasLitematica()) {
            return;
        }
        try {
            Path syncDir = FabricLoader.getInstance().getGameDir().resolve("schematics").resolve("sync");
            Files.createDirectories(syncDir);
        } catch (Throwable t) {
            ControllerQolEntrypoint.LOGGER.warn("Failed to pre-create schematics/sync directory for Syncmatica", t);
        }
    }
}
