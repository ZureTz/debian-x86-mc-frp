package com.zuretz.tomsstoragecontrolify;

import dev.isxander.controlify.api.ControlifyEntrypoint;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class TomsStorageControlifyEntrypoint implements ControlifyEntrypoint {
    static final Logger LOGGER = LoggerFactory.getLogger("toms_storage_controlify_compat");

    @Override
    public void onControlifyInitialize() {
        if (!FabricLoader.getInstance().isModLoaded("toms_storage")) {
            LOGGER.info("Tom's Simple Storage Mod not loaded; skipping Controlify compatibility registration.");
            return;
        }
        TomsStorageScreenRegistrar.register();
        LOGGER.info("Registered Controlify screen behaviours for Tom's Simple Storage Mod.");
    }
}
