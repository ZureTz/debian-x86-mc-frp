package com.zuretz.controllerqol;

import _959.server_waypoint.common.client.gui.screens.AbstractWaypointPropertiesScreen;
import _959.server_waypoint.common.client.gui.screens.ClientConfigScreen;
import _959.server_waypoint.common.client.gui.screens.WaypointManagerScreen;
import dev.isxander.controlify.api.screenop.ScreenBehaviourRegistry;

final class ServerWaypointRegistrar {
    private static final int PRIORITY = 10;

    private ServerWaypointRegistrar() {
    }

    static void register(ScreenBehaviourRegistry registry) {
        registry.<AbstractWaypointPropertiesScreen>register(
                AbstractWaypointPropertiesScreen.class, PRIORITY, ServerWaypointScreenBehaviour::new);
        registry.<WaypointManagerScreen>register(
                WaypointManagerScreen.class, PRIORITY, ServerWaypointScreenBehaviour::new);
        registry.<ClientConfigScreen>register(
                ClientConfigScreen.class, PRIORITY, ServerWaypointScreenBehaviour::new);
    }
}
