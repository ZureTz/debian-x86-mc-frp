package net.zuretz.xaerodefaultsw;

public final class CoordParserTest {
    private static void assertEq(Object expected, Object actual, String msg) {
        if ((expected == null && actual != null) || (expected != null && !expected.equals(actual))) {
            throw new AssertionError(msg + ": expected=" + expected + ", actual=" + actual);
        }
    }

    public static void main(String[] args) {
        // Explicit numeric coordinates from Xaero form
        assertEq(123, CoordParser.resolveCoord("123", false, 0, 10, false), "explicit x");
        assertEq(-456, CoordParser.resolveCoord(" -456 ", false, 0, 10, false), "trimmed negative z");
        assertEq(72, CoordParser.resolveCoord("72", true, 32767, 64, true), "explicit y");

        // World Map unknown Y ("~") with forced Y = Short.MAX_VALUE -> fallback to player/camera Y
        assertEq(64, CoordParser.resolveCoord("~", true, Short.MAX_VALUE, 64, true), "tilde y with sentinel forcedY");
        assertEq(80, CoordParser.resolveCoord("~", true, 80, 64, true), "tilde y with valid forcedY");
        assertEq(-200, CoordParser.resolveCoord("", true, -200, 0, false), "empty x uses forcedX");
        assertEq(55, CoordParser.resolveCoord(null, false, 999, 55, false), "null without forced uses fallback");

        // Network state readiness
        assertEq(true, CoordParser.isServerStateReady("HANDSHAKE_FINISHED"), "handshake finished");
        assertEq(true, CoordParser.isServerStateReady("SYNC_FINISHED"), "sync finished");
        assertEq(false, CoordParser.isServerStateReady("NOT_READY"), "not ready");
        assertEq(false, CoordParser.isServerStateReady("NO_SERVERSIDE_SUPPORT"), "no support");
        assertEq(false, CoordParser.isServerStateReady("INCOMPATIBLE_PROTOCOL"), "incompatible");

        // Redirect decision matrix
        assertEq(true, CoordParser.shouldRedirect(true, true, true, true, 0, true), "normal add redirects");
        assertEq(false, CoordParser.shouldRedirect(false, true, true, true, 0, true), "disabled config");
        assertEq(false, CoordParser.shouldRedirect(true, false, true, true, 0, true), "singleplayer/no server");
        assertEq(false, CoordParser.shouldRedirect(true, true, false, true, 0, true), "edit mode skipped");
        assertEq(false, CoordParser.shouldRedirect(true, true, true, false, 0, true), "non-empty waypointsEdited skipped");
        assertEq(false, CoordParser.shouldRedirect(true, true, true, true, 2, true), "temporary waypoint skipped");
        assertEq(true, CoordParser.shouldRedirect(true, true, true, true, 2, false), "temporary redirected when skip=false");

        System.out.println("ALL CoordParserTest assertions passed!");
    }
}
