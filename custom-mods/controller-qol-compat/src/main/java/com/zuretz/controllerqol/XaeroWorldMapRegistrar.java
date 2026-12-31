package com.zuretz.controllerqol;

import dev.isxander.controlify.api.screenop.ScreenBehaviourRegistry;
import xaero.map.gui.GuiMap;

final class XaeroWorldMapRegistrar {
    private static final int PRIORITY = 10;

    private XaeroWorldMapRegistrar() {
    }

    static void register(ScreenBehaviourRegistry registry) {
        registry.<GuiMap>register(GuiMap.class, PRIORITY, XaeroWorldMapBehaviour::new);
    }
}
