package com.zuretz.tomsstoragecontrolify;

public final class TerminalGeometryTest {
    private static void assertEquals(Object expected, Object actual, String msg) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(msg + " — expected: " + expected + ", actual: " + actual);
        }
    }

    private static void assertNear(float expected, float actual, float eps, String msg) {
        if (Math.abs(expected - actual) > eps) {
            throw new AssertionError(msg + " — expected: " + expected + ", actual: " + actual);
        }
    }

    public static void main(String[] args) {
        // 1. Slot hit-testing matches Tom's exact [-1, +17) boundary
        int leftPos = 100;
        int topPos = 40;
        int[] xs = {8, 26, 44};
        int[] ys = {18, 18, 18};

        assertEquals(0, TerminalGeometry.findHoveredSlotIndex(107, 57, leftPos, topPos, xs, ys), "top-left inclusive edge");
        assertEquals(0, TerminalGeometry.findHoveredSlotIndex(124, 74, leftPos, topPos, xs, ys), "bottom-right inclusive edge");
        assertEquals(-1, TerminalGeometry.findHoveredSlotIndex(106, 57, leftPos, topPos, xs, ys), "1px outside left");
        assertEquals(-1, TerminalGeometry.findHoveredSlotIndex(108, 56, leftPos, topPos, xs, ys), "1px outside top");
        assertEquals(1, TerminalGeometry.findHoveredSlotIndex(125, 60, leftPos, topPos, xs, ys), "boundary enters next slot");
        assertEquals(2, TerminalGeometry.findHoveredSlotIndex(152, 66, leftPos, topPos, xs, ys), "center of slot 2");

        // 2. Snap points are centered inside slots & popup rows with safe orthogonal ranges
        assertEquals(116, TerminalGeometry.slotSnapX(leftPos, 8), "slot 0 center X");
        assertEquals(66, TerminalGeometry.slotSnapY(topPos, 18), "slot 0 center Y");
        assertEquals(true, 18 >= TerminalGeometry.SLOT_SNAP_RANGE, "adjacent 18px slots must satisfy primaryDist >= range");
        assertEquals(true, TerminalGeometry.POPUP_ROW_HEIGHT >= TerminalGeometry.POPUP_SNAP_RANGE, "adjacent 10px popup rows must satisfy primaryDist >= range");

        // 3. Page scrolling clamps cleanly on integer rows and handles tall/small lists without NaN/div0
        assertNear(0.0f, TerminalGeometry.computePageScroll(0.0f, 45, 5, 9, true), 1e-6f, "no scroll needed at 45 items / 5 rows");
        assertNear(0.0f, TerminalGeometry.computePageScroll(0.5f, 10, 5, 9, false), 1e-6f, "no scroll needed at 10 items");
        // 135 items = 15 rows, 5 visible -> maxTopRow = 10, step = 4
        assertNear(0.4f, TerminalGeometry.computePageScroll(0.0f, 135, 5, 9, true), 1e-6f, "page down 0 -> row 4/10");
        assertNear(0.8f, TerminalGeometry.computePageScroll(0.4f, 135, 5, 9, true), 1e-6f, "page down 4 -> row 8/10");
        assertNear(1.0f, TerminalGeometry.computePageScroll(0.8f, 135, 5, 9, true), 1e-6f, "page down 8 -> clamped 10/10");
        assertNear(0.6f, TerminalGeometry.computePageScroll(1.0f, 135, 5, 9, false), 1e-6f, "page up 10 -> row 6/10");
        // Single extra row (46 items = 6 rows, 5 visible -> maxTopRow = 1)
        assertNear(1.0f, TerminalGeometry.computePageScroll(0.0f, 46, 5, 9, true), 1e-6f, "1 extra row jumps to bottom");
        assertNear(0.0f, TerminalGeometry.computePageScroll(1.0f, 46, 5, 9, false), 1e-6f, "1 extra row jumps back to top");

        // 4. Haptic deduplication truth table against ContainerScreenBehaviour
        assertEquals(false, TerminalGeometry.shouldPlayStorageSlotHaptic(-1, -1, false, false), "outside -> outside");
        assertEquals(false, TerminalGeometry.shouldPlayStorageSlotHaptic(2, 2, true, true), "same slot");
        assertEquals(false, TerminalGeometry.shouldPlayStorageSlotHaptic(-1, 2, false, true), "outside -> non-empty (ContainerScreenBehaviour handles)");
        assertEquals(true, TerminalGeometry.shouldPlayStorageSlotHaptic(2, 3, true, true), "non-empty -> non-empty (same fakeSlot, compat plays)");
        assertEquals(true, TerminalGeometry.shouldPlayStorageSlotHaptic(2, 3, true, false), "non-empty -> empty (compat plays)");
        assertEquals(true, TerminalGeometry.shouldPlayStorageSlotHaptic(-1, 3, false, false), "outside -> empty (compat plays)");
        assertEquals(false, TerminalGeometry.shouldPlayStorageSlotHaptic(3, 4, false, true), "empty -> non-empty (ContainerScreenBehaviour handles)");

        System.out.println("TerminalGeometryTest: ALL PASSED");
    }
}
