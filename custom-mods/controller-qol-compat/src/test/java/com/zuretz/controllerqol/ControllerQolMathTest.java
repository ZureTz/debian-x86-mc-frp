package com.zuretz.controllerqol;

public final class ControllerQolMathTest {
    public static void main(String[] args) {
        testMapPanDelta();
        testStepListIndex();
        testCycleDropdownIndex();
        testTeleportOptionMatching();
        testCraftingDragPaintState();
        testReiPageScrollPacer();
        testXaeroWaypointFocusTracker();
        testSmoothMapZoomState();
        System.out.println("ControllerQolMathTest: ALL PASSED");
    }

    private static void testMapPanDelta() {
        // Inside deadzone -> 0
        assertEq(0.0, ControllerQolMath.computeMapPanDelta(0.10f, 0.16f, 400.0, 1.0, 0.016), 1e-9);
        assertEq(0.0, ControllerQolMath.computeMapPanDelta(-0.16f, 0.16f, 400.0, 1.0, 0.016), 1e-9);

        // Full deflection right at scale 1.0 -> +400 * dt
        assertEq(40.0, ControllerQolMath.computeMapPanDelta(1.0f, 0.16f, 400.0, 1.0, 0.1), 1e-6);
        // Full deflection left at scale 0.5 (zoomed out 2x) -> moves 2x more blocks
        assertEq(-80.0, ControllerQolMath.computeMapPanDelta(-1.0f, 0.16f, 400.0, 0.5, 0.1), 1e-6);
        // Quadratic curve: halfway past deadzone yields 0.25x speed for fine control
        assertEq(10.0, ControllerQolMath.computeMapPanDelta(0.58f, 0.16f, 400.0, 1.0, 0.1), 1e-4);
    }

    private static void testStepListIndex() {
        assertInt(-1, ControllerQolMath.stepListIndex(0, 1, 0));
        assertInt(0, ControllerQolMath.stepListIndex(-1, 1, 5));
        assertInt(4, ControllerQolMath.stepListIndex(-1, -1, 5));
        assertInt(0, ControllerQolMath.stepListIndex(0, -1, 5));
        assertInt(1, ControllerQolMath.stepListIndex(0, 1, 5));
        assertInt(4, ControllerQolMath.stepListIndex(4, 1, 5));
    }

    private static void testCycleDropdownIndex() {
        assertInt(-1, ControllerQolMath.cycleDropdownIndex(0, 1, 1));
        assertInt(1, ControllerQolMath.cycleDropdownIndex(0, 1, 3));
        assertInt(0, ControllerQolMath.cycleDropdownIndex(2, 1, 3));
        assertInt(2, ControllerQolMath.cycleDropdownIndex(0, -1, 3));
    }

    private static void testTeleportOptionMatching() {
        assertTrue(ControllerQolMath.isTeleportOptionText("gui.xaero_right_click_map_teleport"));
        assertTrue(ControllerQolMath.isTeleportOptionText("Teleport Here"));
        assertTrue(ControllerQolMath.isTeleportOptionText("传送到此位置"));
        assertFalse(ControllerQolMath.isTeleportOptionText("gui.xaero_right_click_map_create_waypoint"));
        assertFalse(ControllerQolMath.isTeleportOptionText(null));
    }

    private static void testCraftingDragPaintState() {
        ControllerQolMath.CraftingDragPaintState state = new ControllerQolMath.CraftingDragPaintState();
        assertFalse(state.onTick(false, true, 1));
        assertFalse(state.onTick(true, false, 1));

        // Sweep across slots 1, 2, 3 while holding X -> each triggers once
        assertTrue(state.onTick(true, true, 1));
        assertFalse(state.onTick(true, true, 1));
        assertTrue(state.onTick(true, true, 2));
        assertTrue(state.onTick(true, true, 3));
        assertInt(3, state.visitedCount());
        assertTrue(state.isActive());

        // Moving briefly off-slot while still holding does not lose visited set
        assertFalse(state.onTick(true, true, -1));
        assertFalse(state.onTick(true, true, 2));
        assertTrue(state.onTick(true, true, 4));

        // Releasing X resets so next hold can paint slots again
        assertFalse(state.onTick(false, true, 1));
        assertFalse(state.isActive());
        assertInt(0, state.visitedCount());
        assertTrue(state.onTick(true, true, 1));
    }

    private static void testReiPageScrollPacer() {
        ControllerQolMath.ReiPageScrollPacer pacer = new ControllerQolMath.ReiPageScrollPacer();
        long t0 = 5_000_000_000L;

        // Tiny drift below engage threshold -> 0 pages
        assertInt(0, pacer.onUpdate(0.15f, t0));
        assertInt(0, pacer.onUpdate(-0.20f, t0 + 16_000_000L));

        // Flick right stick down (-0.95f) -> flips +1 (next page) immediately, then suppresses 120 FPS frames during initial delay!
        assertInt(1, pacer.onUpdate(-0.95f, t0));
        for (int frame = 1; frame <= 15; frame++) {
            assertInt(0, pacer.onUpdate(-0.95f, t0 + frame * 16_000_000L));
        }

        // After initial delay (280ms), holding full deflection triggers 1 page at ~135ms intervals
        long t1 = t0 + ControllerQolMath.REI_SCROLL_INITIAL_DELAY_NANOS + 1_000_000L;
        assertInt(1, pacer.onUpdate(-1.0f, t1));
        assertInt(0, pacer.onUpdate(-1.0f, t1 + 80_000_000L));
        long t2 = t1 + ControllerQolMath.REI_SCROLL_FAST_INTERVAL_NANOS + 1_000_000L;
        assertInt(1, pacer.onUpdate(-1.0f, t2));

        // Releasing stick -> immediately stops with ZERO momentum overshoot, and next flick up (-1 prev page) fires immediately!
        assertInt(0, pacer.onUpdate(0.0f, t2 + 16_000_000L));
        assertInt(-1, pacer.onUpdate(0.85f, t2 + 32_000_000L));
    }

    private static void testXaeroWaypointFocusTracker() {
        XaeroWaypointFocusTracker.resetForTests();

        assertTrue(XaeroWaypointFocusTracker.isSyncedSetId("sw\u001fgui.xaero_default"));
        assertFalse(XaeroWaypointFocusTracker.isSyncedSetId("gui.xaero_default"));

        // First open on a world stuck on local gui.xaero_default while sw␟gui.xaero_default is non-empty -> auto-switch ONCE!
        assertTrue(XaeroWaypointFocusTracker.shouldAutoPreferSyncedDefaultOnce("dim%0/mw$default", "gui.xaero_default", true));
        // Subsequent opens in the same session do NOT override manual LB/RB toggle back to personal set!
        assertFalse(XaeroWaypointFocusTracker.shouldAutoPreferSyncedDefaultOnce("dim%0/mw$default", "gui.xaero_default", true));

        // Recording a newly added waypoint (e.g. "diamond" added to sw␟gui.xaero_default) focuses that set & waypoint!
        XaeroWaypointFocusTracker.recordAddedWaypoint("sw\u001fgui.xaero_default", " diamond ");
        assertTrue("sw\u001fgui.xaero_default".equals(XaeroWaypointFocusTracker.consumePendingTargetSetId()));
        assertTrue(XaeroWaypointFocusTracker.consumePendingTargetSetId() == null);
        String wp = XaeroWaypointFocusTracker.consumePendingWaypointName();
        assertTrue("diamond".equals(wp));
        assertTrue(XaeroWaypointFocusTracker.matchesWaypointName("diamond", wp));
        assertTrue(XaeroWaypointFocusTracker.matchesWaypointName("sw\u001fdiamond", wp));
        assertFalse(XaeroWaypointFocusTracker.matchesWaypointName("ring", wp));
    }

    private static void testSmoothMapZoomState() {
        ControllerQolMath.SmoothMapZoomState zoom = new ControllerQolMath.SmoothMapZoomState();
        double dt120 = 1.0 / 120.0;

        // Inside deadzone -> 0
        assertEq(0.0, zoom.onFrame(0.05f, 0.0f, dt120), 1e-9);

        // Full RT hold across 120 frames (1 second): EVERY SINGLE FRAME emits a smooth positive fractional delta (< 0.25),
        // never pausing for 0 or spiking ±1.0!
        double totalHeld = 0.0;
        for (int i = 0; i < 120; i++) {
            double d = zoom.onFrame(1.0f, 0.0f, dt120);
            assertTrue(d > 0.0 && d < 0.25);
            totalHeld += d;
        }
        assertTrue(totalHeld > 13.5 && totalHeld < 15.2);

        // Releasing RT glides out smoothly across subsequent frames instead of stopping abruptly
        double glide1 = zoom.onFrame(0.0f, 0.0f, dt120);
        double glide2 = zoom.onFrame(0.0f, 0.0f, dt120);
        assertTrue(glide1 > 0.02 && glide2 > 0.0 && glide2 < glide1);

        // Light trigger squeeze (30%) zooms much more gently than full pull for precision map inspection
        zoom.reset();
        double lightTotal = 0.0;
        for (int i = 0; i < 60; i++) {
            lightTotal += zoom.onFrame(0.30f, 0.0f, dt120);
        }
        assertTrue(lightTotal > 0.4 && lightTotal < 2.0);
    }

    private static void assertEq(double expected, double actual, double eps) {
        if (Math.abs(expected - actual) > eps) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    private static void assertInt(int expected, int actual) {
        if (expected != actual) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    private static void assertTrue(boolean v) {
        if (!v) {
            throw new AssertionError("Expected true");
        }
    }

    private static void assertFalse(boolean v) {
        if (v) {
            throw new AssertionError("Expected false");
        }
    }
}
