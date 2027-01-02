package com.zuretz.controllerqol;

public final class GameplayQolMathTest {
    public static void main(String[] args) {
        testL3LookupTapAndHoldAndChordRejection();
        testAnalogSprintHysteresisAndLsModeToggle();
        testAimFrictionCosineCurve();
        System.out.println("GameplayQolMathTest: ALL PASSED");
    }

    private static void testL3LookupTapAndHoldAndChordRejection() {
        GameplayQolMath.L3LookupGestureState st = new GameplayQolMath.L3LookupGestureState();
        long t0 = 1_000_000_000L;

        // 1. Clean tap (< 260ms) while hovering item -> OPEN_RECIPES
        assertEq(GameplayQolMath.LookupOutcome.NONE, st.onTick(true, false, true, t0), "press noop");
        assertEq(GameplayQolMath.LookupOutcome.NONE, st.onTick(true, false, true, t0 + 120_000_000L), "120ms noop");
        assertEq(GameplayQolMath.LookupOutcome.OPEN_RECIPES, st.onTick(false, false, true, t0 + 140_000_000L), "tap opens recipes");

        // 2. Hold (>= 260ms) while hovering item -> OPEN_USAGES once, release noop
        assertEq(GameplayQolMath.LookupOutcome.NONE, st.onTick(true, false, true, t0), "hold start");
        assertEq(GameplayQolMath.LookupOutcome.OPEN_USAGES,
                st.onTick(true, false, true, t0 + GameplayQolMath.L3_HOLD_USAGES_NANOS), "hold opens usages");
        assertEq(GameplayQolMath.LookupOutcome.NONE,
                st.onTick(true, false, true, t0 + 400_000_000L), "hold does not repeat");
        assertEq(GameplayQolMath.LookupOutcome.NONE,
                st.onTick(false, false, true, t0 + 450_000_000L), "release after hold noop");

        // 3. L3 + A/X/Y chord -> NEVER opens REI
        st.onTick(true, false, true, t0);
        assertEq(GameplayQolMath.LookupOutcome.NONE, st.onTick(true, true, true, t0 + 80_000_000L), "chord suppresses");
        assertEq(GameplayQolMath.LookupOutcome.NONE, st.onTick(false, false, true, t0 + 120_000_000L), "release after chord noop");
    }

    private static void testAnalogSprintHysteresisAndLsModeToggle() {
        GameplayQolMath.AnalogSprintState st = new GameplayQolMath.AnalogSprintState();
        assertTrue(st.isFullStickSprintEnabled(), "default mode is full-stick auto-sprint");

        // Mid-tilt forward (0.60) -> never auto-sprints!
        assertEq(GameplayQolMath.SprintDecision.NO_CHANGE,
                st.update(0.60f, false, false, false, false, false, false), "mid-tilt stays walking");

        // Full-tilt forward (0.95) -> starts sprinting!
        assertEq(GameplayQolMath.SprintDecision.START_SPRINT,
                st.update(0.95f, false, false, false, false, false, false), "full-tilt engages sprint");

        // Slight ease to 0.80 (inside hysteresis band >= 0.72) -> keeps sprinting smoothly
        assertEq(GameplayQolMath.SprintDecision.NO_CHANGE,
                st.update(0.80f, false, true, false, false, false, false), "hysteresis band keeps sprint");

        // Pressing LS while running at 1.0f full-tilt -> IMMEDIATELY drops to walk AND switches to Walk-Only Mode!
        assertEq(GameplayQolMath.SprintDecision.STOP_SPRINT,
                st.update(1.0f, true, true, false, false, false, false), "LS while running immediately drops to walk");
        assertTrue(!st.isFullStickSprintEnabled(), "mode switched to walk-only");

        // Holding stick 100% full forward in Walk-Only Mode -> stays walking, NEVER auto-sprints!
        assertEq(GameplayQolMath.SprintDecision.NO_CHANGE,
                st.update(1.0f, false, false, false, false, false, false), "full-tilt in walk-only mode stays walking");

        // Pressing LS again while holding stick 100% forward -> switches back to Auto-Sprint AND immediately sprints!
        assertEq(GameplayQolMath.SprintDecision.START_SPRINT,
                st.update(1.0f, true, false, false, false, false, false), "LS while pushing forward immediately resumes sprint");
        assertTrue(st.isFullStickSprintEnabled(), "mode switched back to full-stick auto-sprint");

        // Ease back to 0.55 walk -> IMMEDIATELY drops sprint without stopping!
        assertEq(GameplayQolMath.SprintDecision.STOP_SPRINT,
                st.update(0.55f, false, true, false, false, false, false), "easing stick drops sprint immediately");

        // Pressing LS while standing still toggles mode cleanly without false sprint trigger
        assertEq(GameplayQolMath.SprintDecision.NO_CHANGE,
                st.update(0.0f, true, false, false, false, false, false), "LS while idle toggles to walk mode");
        assertTrue(!st.isFullStickSprintEnabled(), "idle toggle enters walk mode");
        assertEq(GameplayQolMath.SprintDecision.NO_CHANGE,
                st.update(1.0f, false, false, false, false, false, false), "pushing full stick after idle toggle walks");
        assertEq(GameplayQolMath.SprintDecision.NO_CHANGE,
                st.update(0.0f, true, false, false, false, false, false), "LS while idle toggles back to auto-sprint");
        assertTrue(st.isFullStickSprintEnabled(), "idle toggle restores auto-sprint");

        // Sneaking or using item while auto-sprinting -> stops sprint
        st.update(0.95f, false, false, false, false, false, false);
        assertEq(GameplayQolMath.SprintDecision.STOP_SPRINT,
                st.update(0.95f, false, true, true, false, false, false), "sneak stops auto-sprint");
    }

    private static void testAimFrictionCosineCurve() {
        double onHitbox = GameplayQolMath.computeAimFrictionScale(0.0, 3.5, 0.58);
        assertTrue(Math.abs(onHitbox - 0.58) < 1e-6, "inside hitbox = 0.58");

        double midCone = GameplayQolMath.computeAimFrictionScale(1.75, 3.5, 0.58);
        assertTrue(Math.abs(midCone - 0.79) < 1e-6, "half cone = 0.79");

        double outside = GameplayQolMath.computeAimFrictionScale(3.6, 3.5, 0.58);
        assertTrue(Math.abs(outside - 1.0) < 1e-6, "outside cone = 1.0");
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
