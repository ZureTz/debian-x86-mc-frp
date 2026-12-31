package com.zuretz.controllerqol;

public final class HotbarWheelMathTest {
    public static void main(String[] args) {
        testAllNineSectorsRoundTrip();
        testDeadzone();
        testTapStepsPrevWithoutOpeningWheel();
        testTapWhenPrevExternallyBoundDoesNotDoubleStep();
        testHoldOpenSweepLatchAndReleaseEquip();
        testCancelWhileOpenDoesNotEquip();
        testCameraRecenterGraceWindow();
        testLastSlotQuickSwap();
        testForceCancelResetsAll();
        System.out.println("HotbarWheelMathTest: ALL PASSED");
    }

    private static void testAllNineSectorsRoundTrip() {
        for (int i = 0; i < 9; i++) {
            double angle = HotbarWheelMath.slotAngleRadians(i, 9);
            float sx = (float) Math.cos(angle);
            float sy = (float) Math.sin(angle);
            int resolved = HotbarWheelMath.resolveSector(sx, sy, 0.30f, 9);
            assertEq(i, resolved, "sector round-trip for slot " + i);
        }
        // Straight up (0, -1) must be slot 0 (12 o'clock)
        assertEq(0, HotbarWheelMath.resolveSector(0.0f, -1.0f, 0.30f, 9), "12 o'clock is slot 0");
    }

    private static void testDeadzone() {
        assertEq(-1, HotbarWheelMath.resolveSector(0.0f, 0.0f, 0.30f, 9), "zero stick in deadzone");
        assertEq(-1, HotbarWheelMath.resolveSector(0.20f, -0.20f, 0.30f, 9), "0.283 < 0.30 deadzone");
        assertEq(0, HotbarWheelMath.resolveSector(0.0f, -0.35f, 0.30f, 9), "0.35 outside deadzone");
    }

    private static void testTapStepsPrevWithoutOpeningWheel() {
        HotbarWheelMath.WheelState st = new HotbarWheelMath.WheelState();
        long t0 = 1_000_000_000L;
        var r1 = st.update(true, t0, 0, 0f, 0f, false, false);
        assertEq(HotbarWheelMath.Outcome.NONE, r1.outcome(), "press down noop");
        assertTrue(!st.isWheelOpen(), "not open immediately");

        var r2 = st.update(true, t0 + 100_000_000L, 0, 0f, 0f, false, false);
        assertTrue(!st.isWheelOpen(), "still not open at 100ms");
        assertEq(HotbarWheelMath.Outcome.NONE, r2.outcome(), "still noop at 100ms");

        var r3 = st.update(false, t0 + 120_000_000L, 0, 0f, 0f, false, false);
        assertEq(HotbarWheelMath.Outcome.STEP_PREV, r3.outcome(), "release <180ms steps prev");
        assertEq(8, r3.targetSlot(), "wrap 0 -> 8");
        assertTrue(!st.shouldSuppressCamera(t0 + 130_000_000L, 0.8f, 0f), "tap never suppresses camera");
    }

    private static void testTapWhenPrevExternallyBoundDoesNotDoubleStep() {
        HotbarWheelMath.WheelState st = new HotbarWheelMath.WheelState();
        long t0 = 1_000_000_000L;
        st.update(true, t0, 3, 0f, 0f, false, true);
        var rel = st.update(false, t0 + 90_000_000L, 2, 0f, 0f, false, true);
        assertEq(HotbarWheelMath.Outcome.NONE, rel.outcome(), "no double-step when prev_slot externally bound");
    }

    private static void testHoldOpenSweepLatchAndReleaseEquip() {
        HotbarWheelMath.WheelState st = new HotbarWheelMath.WheelState();
        long t0 = 2_000_000_000L;
        st.update(true, t0, 1, 0f, 0f, false, false);

        // At 180ms: wheel opens cleanly on current slot 1
        var openRes = st.update(true, t0 + HotbarWheelMath.HOLD_OPEN_NANOS, 1, 0f, 0f, false, false);
        assertTrue(st.isWheelOpen(), "wheel opens at 180ms");
        assertTrue(openRes.justOpened(), "justOpened true");
        assertEq(1, st.getSelectedSlot(), "starts on current slot");
        assertTrue(st.shouldSuppressCamera(t0 + HotbarWheelMath.HOLD_OPEN_NANOS, 0f, 0f), "camera locked while open");

        // Flick right stick to slot 4
        double ang4 = HotbarWheelMath.slotAngleRadians(4, 9);
        float sx4 = (float) Math.cos(ang4);
        float sy4 = (float) Math.sin(ang4);
        var aimRes = st.update(true, t0 + 220_000_000L, 1, sx4, sy4, false, false);
        assertTrue(aimRes.sliceChanged(), "sliceChanged true on new sector");
        assertEq(4, st.getSelectedSlot(), "selected slot 4");

        // Return stick to center before releasing LB -> selection stays latched (GTA/RDR2 feel!)
        var centerRes = st.update(true, t0 + 250_000_000L, 1, 0f, 0f, false, false);
        assertTrue(!centerRes.sliceChanged(), "no change at center");
        assertEq(4, st.getSelectedSlot(), "slot 4 stays latched at center");

        // Release LB -> equips slot 4
        var equipRes = st.update(false, t0 + 260_000_000L, 1, 0f, 0f, false, false);
        assertEq(HotbarWheelMath.Outcome.EQUIP_SLOT, equipRes.outcome(), "equips selected slot on release");
        assertEq(4, equipRes.targetSlot(), "target slot 4");
        assertTrue(!st.isWheelOpen(), "wheel closed after release");
    }

    private static void testCancelWhileOpenDoesNotEquip() {
        HotbarWheelMath.WheelState st = new HotbarWheelMath.WheelState();
        long t0 = 3_000_000_000L;
        st.update(true, t0, 2, 0f, 0f, false, false);
        st.update(true, t0 + 200_000_000L, 2, 0f, -1f, false, false);
        assertEq(0, st.getSelectedSlot(), "aimed at slot 0");

        var cancelRes = st.update(true, t0 + 240_000_000L, 2, 0f, -1f, true, false);
        assertEq(HotbarWheelMath.Outcome.CANCELLED, cancelRes.outcome(), "cancelled by B");
        assertTrue(!st.isWheelOpen(), "closed after cancel");

        // Still holding LB then releasing -> must stay NOOP (no equip, no prev step)
        var heldAfterCancel = st.update(true, t0 + 300_000_000L, 2, 0f, 0f, false, false);
        assertEq(HotbarWheelMath.Outcome.NONE, heldAfterCancel.outcome(), "noop while still holding after cancel");
        var releaseAfterCancel = st.update(false, t0 + 350_000_000L, 2, 0f, 0f, false, false);
        assertEq(HotbarWheelMath.Outcome.NONE, releaseAfterCancel.outcome(), "noop on release after cancel");
    }

    private static void testCameraRecenterGraceWindow() {
        HotbarWheelMath.WheelState st = new HotbarWheelMath.WheelState();
        long t0 = 4_000_000_000L;
        st.update(true, t0, 0, 0f, 0f, false, false);
        st.update(true, t0 + 200_000_000L, 0, 1.0f, 0f, false, false);

        // Release LB while stick is STILL deflected at 1.0 -> grace lock active!
        long tRel = t0 + 230_000_000L;
        st.update(false, tRel, 0, 1.0f, 0f, false, false);
        assertTrue(st.shouldSuppressCamera(tRel + 40_000_000L, 0.8f, 0f), "camera suppressed while stick springs back");

        // Stick returns to center -> grace clears immediately!
        assertTrue(!st.shouldSuppressCamera(tRel + 50_000_000L, 0.1f, 0f), "clears immediately when recentered");

        // Even if stick stays held past 140ms, grace expires so player can turn camera
        st.update(true, t0 + 500_000_000L, 0, 0f, 0f, false, false);
        st.update(true, t0 + 700_000_000L, 0, 1.0f, 0f, false, false);
        long tRel2 = t0 + 720_000_000L;
        st.update(false, tRel2, 0, 1.0f, 0f, false, false);
        assertTrue(!st.shouldSuppressCamera(tRel2 + HotbarWheelMath.CAMERA_GRACE_NANOS, 1.0f, 0f),
                "grace expires at 140ms even if stick still held");
    }

    private static void testLastSlotQuickSwap() {
        HotbarWheelMath.WheelState st = new HotbarWheelMath.WheelState();
        st.onObservedSlot(0);
        assertEq(-1, st.consumeLastSlotToggle(0), "no previous slot yet");

        st.onObservedSlot(5);
        assertEq(0, st.getPreviousSlot(), "remembers slot 0");
        assertEq(0, st.consumeLastSlotToggle(5), "toggle returns slot 0");

        st.onObservedSlot(0);
        assertEq(5, st.consumeLastSlotToggle(0), "toggle bounces back to slot 5");
    }

    private static void testForceCancelResetsAll() {
        HotbarWheelMath.WheelState st = new HotbarWheelMath.WheelState();
        long t0 = 5_000_000_000L;
        st.update(true, t0, 0, 0f, 0f, false, false);
        st.update(true, t0 + 200_000_000L, 0, 1f, 0f, false, false);
        assertTrue(st.isWheelOpen(), "open before forceCancel");
        st.forceCancel();
        assertTrue(!st.isWheelOpen(), "closed after forceCancel");
        assertTrue(!st.shouldSuppressCamera(t0 + 210_000_000L, 1f, 0f), "camera unlocked after forceCancel");
    }

    private static void assertEq(Object expected, Object actual, String msg) {
        if (!expected.equals(actual)) {
            throw new AssertionError(msg + ": expected=" + expected + ", actual=" + actual);
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Assertion failed: " + msg);
        }
    }
}
