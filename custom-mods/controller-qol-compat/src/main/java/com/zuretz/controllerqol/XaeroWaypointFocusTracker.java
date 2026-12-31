package com.zuretz.controllerqol;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks newly added waypoints and initial per-world set selection so Xaero's {@code GuiWaypoints}
 * automatically focuses the active server-synced waypoint set ({@code sw␟...}) after adding a waypoint
 * (and on first open when a non-empty synced default set exists), without overwriting personal waypoints
 * or interfering with manual LB/RB set toggling.
 */
final class XaeroWaypointFocusTracker {
    static final String DEFAULT_SET_ID = "gui.xaero_default";
    static final String SYNCED_PREFIX = "sw\u001f";
    static final String SYNCED_DEFAULT_SET_ID = SYNCED_PREFIX + DEFAULT_SET_ID;

    private static final Set<String> AUTO_SWITCHED_WORLD_KEYS = ConcurrentHashMap.newKeySet();
    private static volatile String pendingTargetSetId;
    private static volatile String pendingWaypointName;

    private XaeroWaypointFocusTracker() {
    }

    static boolean isSyncedSetId(String setId) {
        return setId != null && setId.startsWith(SYNCED_PREFIX);
    }

    static void markWorldVisited(String worldKey) {
        if (worldKey != null && !worldKey.isEmpty()) {
            AUTO_SWITCHED_WORLD_KEYS.add(worldKey);
        }
    }

    static boolean shouldAutoPreferSyncedDefaultOnce(
            String worldKey, String currentSetId, boolean hasNonEmptySyncedDefault) {
        if (worldKey == null || worldKey.isEmpty() || !hasNonEmptySyncedDefault) {
            return false;
        }
        if (!DEFAULT_SET_ID.equals(currentSetId)) {
            AUTO_SWITCHED_WORLD_KEYS.add(worldKey);
            return false;
        }
        return AUTO_SWITCHED_WORLD_KEYS.add(worldKey);
    }

    static void recordAddedWaypoint(String targetSetId, String waypointName) {
        if (targetSetId == null || targetSetId.isBlank()) {
            return;
        }
        pendingTargetSetId = targetSetId;
        pendingWaypointName = (waypointName == null || waypointName.isBlank()) ? null : waypointName.trim();
    }

    static boolean hasPendingFocus() {
        return pendingTargetSetId != null;
    }

    static String consumePendingTargetSetId() {
        String id = pendingTargetSetId;
        pendingTargetSetId = null;
        return id;
    }

    static String consumePendingWaypointName() {
        String name = pendingWaypointName;
        pendingWaypointName = null;
        return name;
    }

    static boolean matchesWaypointName(String actualRawName, String targetName) {
        if (actualRawName == null || targetName == null || targetName.isEmpty()) {
            return false;
        }
        if (actualRawName.equals(targetName)) {
            return true;
        }
        if (actualRawName.startsWith(SYNCED_PREFIX)) {
            return actualRawName.substring(SYNCED_PREFIX.length()).equals(targetName);
        }
        return false;
    }

    static void resetForTests() {
        AUTO_SWITCHED_WORLD_KEYS.clear();
        pendingTargetSetId = null;
        pendingWaypointName = null;
    }
}
