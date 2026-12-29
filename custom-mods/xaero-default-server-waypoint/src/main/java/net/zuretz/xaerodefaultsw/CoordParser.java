package net.zuretz.xaerodefaultsw;

public final class CoordParser {
    private CoordParser() {
    }

    /**
     * Parses a coordinate string from Xaero's WaypointEditForm (may be integer, "~", or empty).
     * Falls back to forcedCoord (if hasForced and in valid range), then to fallbackCoord.
     */
    public static int resolveCoord(String text, boolean hasForced, int forcedCoord, int fallbackCoord, boolean isY) {
        Integer parsed = tryParseInt(text);
        if (parsed != null) {
            return parsed;
        }
        if (hasForced && (!isY || isReasonableY(forcedCoord))) {
            return forcedCoord;
        }
        return fallbackCoord;
    }

    public static Integer tryParseInt(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        if (trimmed.isEmpty() || "~".equals(trimmed)) {
            return null;
        }
        try {
            return Integer.parseInt(trimmed);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    public static boolean isReasonableY(int y) {
        // Xaero uses Short.MAX_VALUE (32767) or Integer.MIN_VALUE when Y is unknown on World Map.
        return y >= -2048 && y <= 2048;
    }

    public static boolean isServerStateReady(String enumName) {
        return "HANDSHAKE_FINISHED".equals(enumName) || "SYNC_FINISHED".equals(enumName);
    }

    public static boolean shouldRedirect(
            boolean enabled,
            boolean serverReady,
            boolean adding,
            boolean waypointsEditedEmpty,
            int disabledOrTemporary,
            boolean skipTemporary
    ) {
        if (!enabled || !serverReady || !adding) {
            return false;
        }
        if (!waypointsEditedEmpty) {
            return false;
        }
        // In Xaero WaypointEditForm: 0 = normal, 1 = disabled, 2 = temporary
        if (skipTemporary && disabledOrTemporary == 2) {
            return false;
        }
        return true;
    }
}
