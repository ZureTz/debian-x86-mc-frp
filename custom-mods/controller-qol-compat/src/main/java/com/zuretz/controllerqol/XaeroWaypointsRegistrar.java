package com.zuretz.controllerqol;

import dev.isxander.controlify.api.screenop.ScreenBehaviourRegistry;
import xaero.common.gui.GuiAddWaypoint;
import xaero.common.gui.GuiWaypoints;

final class XaeroWaypointsRegistrar {
    // Must exceed BuiltinScreenBehaviours.createCursorAndFocusBehaviours (priority 100)
    // so XaeroWaypointsBehaviour.handleNavigation receives D-Pad Up/Down (VMOUSE_SNAP_UP/DOWN)
    // before CursorMovementBehaviour consumes them!
    private static final int WAYPOINTS_PRIORITY = 110;
    private static final int ADD_WAYPOINT_PRIORITY = 10;

    private XaeroWaypointsRegistrar() {
    }

    static void register(ScreenBehaviourRegistry registry) {
        registry.<GuiWaypoints>register(GuiWaypoints.class, WAYPOINTS_PRIORITY, XaeroWaypointsBehaviour::new);
        registry.<GuiAddWaypoint>register(GuiAddWaypoint.class, ADD_WAYPOINT_PRIORITY, XaeroAddWaypointBehaviour::new);
    }
}
