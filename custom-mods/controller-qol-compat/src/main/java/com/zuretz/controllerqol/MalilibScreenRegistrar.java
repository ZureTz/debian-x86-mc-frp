package com.zuretz.controllerqol;

import dev.isxander.controlify.api.screenop.ScreenBehaviourRegistry;
import dev.isxander.controlify.api.screenop.ScreenContext;
import net.minecraft.client.gui.screens.Screen;

/**
 * Registers {@link MalilibScreenBehaviour} on MaLiLib's {@code GuiBase} base class so every
 * Litematica, Syncmatica, MiniHUD, and Tweakeroo screen automatically gets full controller support.
 */
final class MalilibScreenRegistrar {
    // Priority 105: above Controlify's default CursorMovement/Click/Scroll (0..100), below KeyboardScreenQol (150)
    private static final int PRIORITY = 105;

    private MalilibScreenRegistrar() {
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    static void register(ScreenBehaviourRegistry registry) {
        Class<?> guiBase = MalilibBridge.getGuiBaseClass();
        if (guiBase == null || !Screen.class.isAssignableFrom(guiBase)) {
            return;
        }
        registry.register(
                (Class) guiBase,
                PRIORITY,
                ctx -> new MalilibScreenBehaviour((ScreenContext<? extends Screen>) (ScreenContext<?>) ctx));
    }
}
