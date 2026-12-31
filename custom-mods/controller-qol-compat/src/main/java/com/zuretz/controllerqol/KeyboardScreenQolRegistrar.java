package com.zuretz.controllerqol;

import dev.isxander.controlify.api.screenop.ScreenBehaviourRegistry;
import dev.isxander.controlify.impl.gui.keyboard.KeyboardOverlayScreen;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;

final class KeyboardScreenQolRegistrar {
    static final int PRIORITY = 150;

    private KeyboardScreenQolRegistrar() {
    }

    static void register(ScreenBehaviourRegistry registry) {
        registry.register(KeyboardOverlayScreen.class, PRIORITY, KeyboardScreenQolBehaviour::new);
        registry.register(ChatScreen.class, PRIORITY, KeyboardScreenQolBehaviour::new);
        registry.register(AbstractSignEditScreen.class, PRIORITY, KeyboardScreenQolBehaviour::new);
    }
}
