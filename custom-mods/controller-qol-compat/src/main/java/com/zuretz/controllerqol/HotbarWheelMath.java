package com.zuretz.controllerqol;

final class HotbarWheelMath {
    static final int HOTBAR_SIZE = 9;
    static final long HOLD_OPEN_NANOS = 180_000_000L;
    static final long CAMERA_GRACE_NANOS = 140_000_000L;
    static final float STICK_SELECT_DEADZONE = 0.30f;
    static final float STICK_RECENTER_DEADZONE = 0.24f;

    private HotbarWheelMath() {
    }

    /**
     * Returns the clockwise angle in radians for a hotbar slot [0..slotCount-1],
     * with slot 0 centered straight up at 12 o'clock (-PI/2).
     */
    static double slotAngleRadians(int slotIndex, int slotCount) {
        return -Math.PI * 0.5 + (2.0 * Math.PI * slotIndex) / slotCount;
    }

    /**
     * Maps a right-stick vector (axisX right positive, axisY down positive) to a hotbar sector [0..slotCount-1],
     * returning -1 if inside the deadzone.
     */
    static int resolveSector(float axisX, float axisY, float deadzone, int slotCount) {
        if (slotCount <= 0) {
            return -1;
        }
        double mag = Math.hypot(axisX, axisY);
        if (mag < deadzone) {
            return -1;
        }
        // 0 rad = straight up (0, -1), increasing clockwise toward right (+1, 0), down (0, +1), left (-1, 0).
        double clockwiseFromTop = Math.atan2(axisX, -axisY);
        if (clockwiseFromTop < 0.0) {
            clockwiseFromTop += 2.0 * Math.PI;
        }
        double sectorSize = (2.0 * Math.PI) / slotCount;
        double shifted = (clockwiseFromTop + sectorSize * 0.5) % (2.0 * Math.PI);
        int idx = (int) Math.floor(shifted / sectorSize);
        return Math.max(0, Math.min(slotCount - 1, idx));
    }

    static int stepPrevSlot(int currentSlot) {
        return Math.floorMod(currentSlot - 1, HOTBAR_SIZE);
    }

    enum Outcome {
        NONE,
        STEP_PREV,
        EQUIP_SLOT,
        CANCELLED
    }

    record TickResult(Outcome outcome, int targetSlot, boolean justOpened, boolean sliceChanged) {
        static final TickResult NOOP = new TickResult(Outcome.NONE, -1, false, false);
    }

    /**
     * Pure state machine for GTA/RDR2-style Hold-LB HUD weapon wheel + Tap-LB prev slot + B last-slot quick-swap
     * + post-release camera recenter grace window (prevents post-flick camera jerk).
     */
    static final class WheelState {
        private boolean buttonDown;
        private long pressStartNanos;
        private boolean wheelOpen;
        private boolean cancelled;
        private int selectedSlot;
        private int lastTrackedSlot = -1;
        private int previousSlot = -1;
        private long cameraGraceUntilNanos;

        void onObservedSlot(int currentSlot) {
            if (currentSlot < 0 || currentSlot >= HOTBAR_SIZE) {
                return;
            }
            if (lastTrackedSlot >= 0 && lastTrackedSlot != currentSlot) {
                previousSlot = lastTrackedSlot;
            }
            lastTrackedSlot = currentSlot;
        }

        int getPreviousSlot() {
            return previousSlot;
        }

        boolean isWheelOpen() {
            return wheelOpen;
        }

        int getSelectedSlot() {
            return selectedSlot;
        }

        boolean shouldSuppressCamera(long nowNanos, float stickX, float stickY) {
            if (wheelOpen) {
                return true;
            }
            if (cameraGraceUntilNanos <= 0L) {
                return false;
            }
            if (nowNanos >= cameraGraceUntilNanos || Math.hypot(stickX, stickY) < STICK_RECENTER_DEADZONE) {
                cameraGraceUntilNanos = 0L;
                return false;
            }
            return true;
        }

        TickResult update(
                boolean holdDown,
                long nowNanos,
                int currentSlot,
                float stickX,
                float stickY,
                boolean cancelPressed,
                boolean prevSlotExternallyBound) {
            int safeCurrent = Math.max(0, Math.min(HOTBAR_SIZE - 1, currentSlot));
            onObservedSlot(safeCurrent);

            if (holdDown && !buttonDown) {
                buttonDown = true;
                pressStartNanos = nowNanos;
                wheelOpen = false;
                cancelled = false;
                selectedSlot = safeCurrent;
                return TickResult.NOOP;
            }

            if (holdDown) {
                if (cancelled) {
                    return TickResult.NOOP;
                }
                boolean justOpened = false;
                if (!wheelOpen && (nowNanos - pressStartNanos) >= HOLD_OPEN_NANOS) {
                    wheelOpen = true;
                    selectedSlot = safeCurrent;
                    justOpened = true;
                }
                if (wheelOpen) {
                    if (cancelPressed) {
                        wheelOpen = false;
                        cancelled = true;
                        armCameraGrace(nowNanos, stickX, stickY);
                        return new TickResult(Outcome.CANCELLED, -1, false, false);
                    }
                    int sector = resolveSector(stickX, stickY, STICK_SELECT_DEADZONE, HOTBAR_SIZE);
                    boolean sliceChanged = false;
                    if (sector >= 0 && sector != selectedSlot) {
                        selectedSlot = sector;
                        sliceChanged = true;
                    }
                    return new TickResult(Outcome.NONE, selectedSlot, justOpened, sliceChanged);
                }
                return TickResult.NOOP;
            }

            // Button released (or not held)
            if (!buttonDown) {
                return TickResult.NOOP;
            }

            boolean wasOpen = wheelOpen;
            boolean wasCancelled = cancelled;
            int chosen = selectedSlot;
            buttonDown = false;
            wheelOpen = false;
            cancelled = false;

            if (wasCancelled) {
                return TickResult.NOOP;
            }
            if (wasOpen) {
                armCameraGrace(nowNanos, stickX, stickY);
                return new TickResult(Outcome.EQUIP_SLOT, chosen, false, false);
            }
            if (!prevSlotExternallyBound) {
                return new TickResult(Outcome.STEP_PREV, stepPrevSlot(safeCurrent), false, false);
            }
            return TickResult.NOOP;
        }

        int consumeLastSlotToggle(int currentSlot) {
            int safeCurrent = Math.max(0, Math.min(HOTBAR_SIZE - 1, currentSlot));
            onObservedSlot(safeCurrent);
            if (wheelOpen || previousSlot < 0 || previousSlot == safeCurrent) {
                return -1;
            }
            return previousSlot;
        }

        void forceCancel() {
            buttonDown = false;
            wheelOpen = false;
            cancelled = false;
            cameraGraceUntilNanos = 0L;
        }

        private void armCameraGrace(long nowNanos, float stickX, float stickY) {
            if (Math.hypot(stickX, stickY) >= STICK_RECENTER_DEADZONE) {
                cameraGraceUntilNanos = nowNanos + CAMERA_GRACE_NANOS;
            } else {
                cameraGraceUntilNanos = 0L;
            }
        }
    }
}
