package com.zuretz.tomsstoragecontrolify;

import com.tom.storagemod.screen.AbstractStorageTerminalScreen;
import com.tom.storagemod.screen.FilingCabinetScreen;
import com.tom.storagemod.screen.InventoryConfiguratorScreen;
import dev.isxander.controlify.api.screenop.ScreenopEvents;

final class TomsStorageScreenRegistrar {
    private static final int COMPAT_PRIORITY = 10;

    private TomsStorageScreenRegistrar() {
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    static void register() {
        ScreenopEvents.REGISTER_SCREEN_BEHAVIOURS.subscribe(registry -> {
            registry.<AbstractStorageTerminalScreen>register(
                    AbstractStorageTerminalScreen.class,
                    COMPAT_PRIORITY,
                    ctx -> new StorageTerminalScreenBehaviour((dev.isxander.controlify.api.screenop.ScreenContext<? extends AbstractStorageTerminalScreen<?>>) (dev.isxander.controlify.api.screenop.ScreenContext<?>) ctx));
            registry.<InventoryConfiguratorScreen>register(
                    InventoryConfiguratorScreen.class,
                    COMPAT_PRIORITY,
                    InventoryConfiguratorScreenBehaviour::new);
            registry.<FilingCabinetScreen>register(
                    FilingCabinetScreen.class,
                    COMPAT_PRIORITY,
                    FilingCabinetScreenBehaviour::new);
        });
    }
}
