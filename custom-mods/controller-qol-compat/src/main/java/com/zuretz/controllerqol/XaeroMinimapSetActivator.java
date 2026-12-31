package com.zuretz.controllerqol;

import _959.server_waypoint.common.util.DimensionKeyParser;
import _959.server_waypoint.common.util.XaeroMinimapHelper;
import java.io.IOException;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import xaero.hud.minimap.module.MinimapSession;
import xaero.hud.minimap.world.MinimapWorld;

/**
 * Isolated bridge (only loaded when both {@code server_waypoint} and {@code xaerominimap} are present)
 * that switches Xaero's {@link MinimapWorld#setCurrentWaypointSetId(String)} to the target set
 * immediately after a waypoint is added via Server Waypoint's {@code WaypointAddScreen}.
 */
final class XaeroMinimapSetActivator {
    private XaeroMinimapSetActivator() {
    }

    static void activateSetIfPresent(String dimensionName, String targetSetId) {
        if (targetSetId == null || targetSetId.isBlank()) {
            return;
        }
        try {
            MinimapSession session = XaeroMinimapHelper.getMinimapSession();
            if (session == null) {
                return;
            }
            MinimapWorld targetWorld = null;
            if (dimensionName != null && !dimensionName.isBlank()) {
                ResourceKey<Level> dimKey = DimensionKeyParser.getDimensionKey(dimensionName);
                if (dimKey != null) {
                    targetWorld = XaeroMinimapHelper.getMinimapWorld(session, dimKey);
                }
            }
            if (targetWorld == null && session.getWorldManager() != null) {
                targetWorld = session.getWorldManager().getAutoWorld();
            }
            if (targetWorld != null && targetWorld.getWaypointSet(targetSetId) != null) {
                if (targetWorld.getFullPath() != null) {
                    XaeroWaypointFocusTracker.markWorldVisited(targetWorld.getFullPath().toString());
                }
                if (!targetSetId.equals(targetWorld.getCurrentWaypointSetId())) {
                    targetWorld.setCurrentWaypointSetId(targetSetId);
                    try {
                        XaeroMinimapHelper.saveMinimapWorld(session, targetWorld);
                    } catch (IOException ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }
}
