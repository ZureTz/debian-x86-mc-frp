package com.zuretz.tomsstoragecontrolify;

public final class TerminalGeometry {
    public static final int SLOT_SNAP_RANGE = 17;
    public static final int POPUP_ROW_HEIGHT = 10;
    public static final int POPUP_SNAP_RANGE = 5;
    public static final int TERMINAL_COLUMNS = 9;

    private TerminalGeometry() {
    }

    public static boolean isPointInSlot(double mouseX, double mouseY, int leftPos, int topPos, int slotX, int slotY) {
        int mx = (int) mouseX;
        int my = (int) mouseY;
        int sx = leftPos + slotX;
        int sy = topPos + slotY;
        return mx >= sx - 1 && my >= sy - 1 && mx < sx + 17 && my < sy + 17;
    }

    public static int findHoveredSlotIndex(double mouseX, double mouseY, int leftPos, int topPos, int[] slotXs, int[] slotYs) {
        int found = -1;
        int count = Math.min(slotXs.length, slotYs.length);
        for (int i = 0; i < count; i++) {
            if (isPointInSlot(mouseX, mouseY, leftPos, topPos, slotXs[i], slotYs[i])) {
                found = i;
            }
        }
        return found;
    }

    public static float computePageScroll(float currentScroll, int totalItems, int visibleRows, int columns, boolean scrollDown) {
        if (visibleRows <= 0 || columns <= 0 || totalItems <= visibleRows * columns) {
            return 0.0f;
        }
        int totalRows = (totalItems + columns - 1) / columns;
        int maxTopRow = totalRows - visibleRows;
        if (maxTopRow <= 0) {
            return 0.0f;
        }
        float clampedScroll = Math.clamp(currentScroll, 0.0f, 1.0f);
        int currentTopRow = Math.clamp((int) (clampedScroll * maxTopRow + 0.5), 0, maxTopRow);
        int step = Math.max(1, visibleRows - 1);
        int nextTopRow = Math.clamp(currentTopRow + (scrollDown ? step : -step), 0, maxTopRow);
        return (float) nextTopRow / (float) maxTopRow;
    }

    public static int slotSnapX(int leftPos, int slotX) {
        return leftPos + slotX + 8;
    }

    public static int slotSnapY(int topPos, int slotY) {
        return topPos + slotY + 8;
    }

    public static int popupSnapX(int popupX) {
        return popupX + 50;
    }

    public static int popupSnapY(int popupY, int index) {
        return popupY + index * POPUP_ROW_HEIGHT + 4;
    }

    public static boolean shouldPlayStorageSlotHaptic(
            int previousStorageSlotId,
            int currentStorageSlotId,
            boolean previousHadFakeSlot,
            boolean currentHasFakeSlot) {
        if (currentStorageSlotId < 0 || currentStorageSlotId == previousStorageSlotId) {
            return false;
        }
        // ContainerScreenBehaviour already plays a navigation haptic when transitioning from null -> fakeSlotUnderMouse.
        return previousHadFakeSlot || !currentHasFakeSlot;
    }
}
