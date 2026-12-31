package com.zuretz.controllerqol;

import dev.isxander.controlify.api.screenop.ScreenBehaviourRegistry;
import me.shedaniel.rei.impl.client.gui.screen.DefaultDisplayViewingScreen;

final class ReiDisplayRegistrar {
    private static final int PRIORITY = 10;

    private ReiDisplayRegistrar() {
    }

    static void register(ScreenBehaviourRegistry registry) {
        registry.<DefaultDisplayViewingScreen>register(
                DefaultDisplayViewingScreen.class, PRIORITY, ReiDisplayViewingBehaviour::new);
    }
}
