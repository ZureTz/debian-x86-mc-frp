package net.zuretz.tweakeroosmarttool;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;

public final class TweakerooSmartToolSwitchMod implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        if (!FabricLoader.getInstance().isModLoaded("tweakeroo")) {
            return;
        }
        ClientTickEvents.END_CLIENT_TICK.register(TweakerooSmartToolSwitchHelper::onClientTick);
        TweakerooSmartToolSwitchHelper.LOGGER.info(
                "[TweakerooSmartToolSwitch] Hooked into Tweakeroo tweakToolSwitch (Current-Hand Respect + LRU)");
    }
}
