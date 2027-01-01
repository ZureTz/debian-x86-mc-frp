package com.zuretz.controllerqol;

import java.util.List;

public final class TechControllerLogicTest {
    public static void main(String[] args) {
        testScrollPacer();
        testTabRowDetectionAndCycling();
        testFastPageStepAndViewport();
        testTriggerBridgeState();
        System.out.println("TechControllerLogicTest: ALL PASSED");
    }

    private static void testScrollPacer() {
        TechControllerLogic.MalilibScrollPacer pacer = new TechControllerLogic.MalilibScrollPacer();
        long t = 1_000_000_000L;

        // Inside deadzone -> 0
        assertEq(0, pacer.onUpdate(0.10f, t), "deadzone up");
        assertEq(0, pacer.onUpdate(-0.20f, t + 10_000_000L), "deadzone down");

        // Flick down (-0.8) -> immediate +1 scroll down
        assertEq(1, pacer.onUpdate(-0.8f, t + 20_000_000L), "initial flick down");
        // Within initial hold delay -> 0
        assertEq(0, pacer.onUpdate(-0.8f, t + 150_000_000L), "during initial delay");
        // After initial delay -> repeat +1
        assertEq(1, pacer.onUpdate(-0.8f, t + 230_000_000L), "first repeat down");
        // Direction reversal to UP -> immediate -1 without waiting
        assertEq(-1, pacer.onUpdate(0.9f, t + 240_000_000L), "reverse immediate up");
        // Release -> resets cleanly, next flick down fires immediately again
        assertEq(0, pacer.onUpdate(0.0f, t + 250_000_000L), "release reset");
        assertEq(1, pacer.onUpdate(-0.6f, t + 260_000_000L), "fresh flick after reset");
    }

    private static void testTabRowDetectionAndCycling() {
        // Typical MaLiLib GuiConfigs top tab bar at y=26, height=20, tab 1 disabled (active)
        List<TechControllerLogic.TabCandidate> configTabs = List.of(
                new TechControllerLogic.TabCandidate(10, 26, 52, 20, true, 0),
                new TechControllerLogic.TabCandidate(64, 26, 60, 20, false, 1),
                new TechControllerLogic.TabCandidate(126, 26, 56, 20, true, 2),
                new TechControllerLogic.TabCandidate(10, 200, 120, 20, true, 3) // non-tab button below
        );
        TechControllerLogic.TabRow row = TechControllerLogic.detectTabRow(configTabs);
        assertTrue(row != null, "config tab row should be detected");
        assertEq(3, row.orderedTabs().size(), "should detect 3 top tab buttons");
        assertEq(1, row.activePosition(), "active tab should be index 1");
        assertEq(2, TechControllerLogic.stepTabIndex(1, 1, 3), "RB moves to 2");
        assertEq(0, TechControllerLogic.stepTabIndex(2, 1, 3), "RB wraps to 0");
        assertEq(2, TechControllerLogic.stepTabIndex(0, -1, 3), "LB wraps to 2");

        // GuiMainMenu has all buttons enabled (0 disabled) -> must NOT detect as tab bar
        List<TechControllerLogic.TabCandidate> mainMenuBtns = List.of(
                new TechControllerLogic.TabCandidate(10, 30, 140, 20, true, 0),
                new TechControllerLogic.TabCandidate(160, 30, 140, 20, true, 1)
        );
        assertTrue(TechControllerLogic.detectTabRow(mainMenuBtns) == null, "main menu is not a tab bar");
    }

    private static void testFastPageStepAndViewport() {
        assertEq(3, TechControllerLogic.computeFastPageStep(0), "min page step");
        assertEq(3, TechControllerLogic.computeFastPageStep(5), "small list page step");
        assertEq(6, TechControllerLogic.computeFastPageStep(12), "half-page step");
        assertTrue(TechControllerLogic.isPointWithinRect(20, 30, 10, 20, 50, 40), "inside rect");
        assertTrue(!TechControllerLogic.isPointWithinRect(60, 30, 10, 20, 50, 40), "outside right edge");
    }

    private static void testTriggerBridgeState() {
        TechControllerLogic.TriggerBridgeState gate = new TechControllerLogic.TriggerBridgeState();

        // 1) Normal rising edge + hold on LT, with vanilla suppression active on cooldown ticks
        var d1 = gate.update(true, true, true, true, false, false, false, false, false, false, true);
        assertTrue(d1.fireUsePress() && !d1.fireEasyPlaceHold(), "LT rising edge fires press once");
        gate.markUseIntercepted();
        assertTrue(gate.shouldSuppressVanillaUse(), "vanilla use suppressed after interception");

        // Next tick while held -> cooldown, NO fire, MUST still suppress vanilla use leak!
        var d2 = gate.update(true, true, false, true, false, false, false, false, false, false, true);
        assertTrue(!d2.fireUsePress() && !d2.fireEasyPlaceHold(), "cooldown tick 1");
        assertTrue(gate.shouldSuppressVanillaUse(), "vanilla use stays suppressed on cooldown tick");

        // Next tick while held -> fires continuous easy place
        var d3 = gate.update(true, true, false, true, false, false, false, false, false, false, true);
        assertTrue(!d3.fireUsePress() && d3.fireEasyPlaceHold(), "hold fires continuous easy place");
        assertTrue(gate.shouldSuppressVanillaUse(), "vanilla use stays suppressed during hold");

        // If hold is NOT allowed -> never fires hold, still suppresses vanilla leak while held
        var d4 = gate.update(true, true, false, true, false, false, false, false, false, false, false);
        var d5 = gate.update(true, true, false, true, false, false, false, false, false, false, false);
        assertTrue(!d4.fireEasyPlaceHold() && !d5.fireEasyPlaceHold(), "no hold when disabled");
        assertTrue(gate.shouldSuppressVanillaUse(), "vanilla use still suppressed while held even if hold repeat disabled");

        // Full release clears interception cleanly
        gate.update(true, false, false, false, false, false, false, false, false, false, true);
        assertTrue(!gate.shouldSuppressVanillaUse(), "interception clears on full release");

        // 2) Fast (<50ms) LT tap released BEFORE tick: useHeld=false, usePendingClick=true, useKeyDown=true (100ms pulseHold tail)
        var dFastTap = gate.update(true, false, true, true, false, false, false, false, false, false, true);
        assertTrue(dFastTap.fireUsePress() && !dFastTap.fireEasyPlaceHold(), "fast <50ms tap captured via clickCount");
        gate.markUseIntercepted();
        // Next tick inside Controlify's 100ms pulseHold tail (useHeld=false, usePendingClick=false, useKeyDown=true):
        // must NOT fire hold repeat AND must still suppress vanilla leak!
        var dPulseTail = gate.update(true, false, false, true, false, false, false, false, false, false, true);
        assertTrue(!dPulseTail.fireUsePress() && !dPulseTail.fireEasyPlaceHold(), "pulseHold tail must not trigger hold repeat");
        assertTrue(gate.shouldSuppressVanillaUse(), "pulseHold tail keeps suppressing vanilla leak");

        // 3) Rapid second tap arriving inside pulseHold tail (usePendingClick=true while useKeyDown=true)
        var dRapidTap2 = gate.update(true, false, true, true, false, false, false, false, false, false, true);
        assertTrue(dRapidTap2.fireUsePress(), "rapid second tap during pulseHold tail fires immediately");

        // After pulseHold expires, clears cleanly
        gate.update(true, false, false, false, false, false, false, false, false, false, true);
        assertTrue(!gate.shouldSuppressVanillaUse(), "clears after pulseHold expires");

        // 4) Screen opens while LT still held -> suppresses until full release after returning to world
        var dScreen = gate.update(false, true, false, true, false, false, false, false, false, false, true);
        assertTrue(!dScreen.fireUsePress() && !dScreen.fireEasyPlaceHold(), "inactive in screen");
        var dStillHeld = gate.update(true, true, false, true, false, false, false, false, false, false, true);
        assertTrue(!dStillHeld.fireUsePress() && !dStillHeld.fireEasyPlaceHold(), "suppressed until LT released");
        gate.update(true, false, false, false, false, false, false, false, false, false, true); // release
        var dFresh = gate.update(true, true, true, true, false, false, false, false, false, false, true);
        assertTrue(dFresh.fireUsePress(), "fires again after release");
    }

    private static void assertEq(int expected, int actual, String msg) {
        if (expected != actual) {
            throw new AssertionError(msg + ": expected=" + expected + " actual=" + actual);
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }
}
