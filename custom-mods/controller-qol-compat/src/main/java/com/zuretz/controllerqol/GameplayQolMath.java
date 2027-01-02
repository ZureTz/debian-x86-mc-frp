package com.zuretz.controllerqol;

final class GameplayQolMath {
    static final long L3_HOLD_USAGES_NANOS = 260_000_000L;
    static final float SPRINT_ENGAGE_FORWARD = 0.88f;
    static final float SPRINT_KEEP_FORWARD = 0.72f;
    static final double AIM_FRICTION_MIN_SCALE = 0.58;
    static final double AIM_FRICTION_MARGIN_DEG = 3.5;

    private GameplayQolMath() {
    }

    // -------------------------------------------------------------------------
    // 1. L3 Tap (REI Recipes) / Hold (REI Usages) without conflicting with L3+A/X/Y chords
    // -------------------------------------------------------------------------
    enum LookupOutcome {
        NONE,
        OPEN_RECIPES,
        OPEN_USAGES
    }

    static final class L3LookupGestureState {
        private boolean held;
        private long pressStartNanos;
        private boolean chordOrCancelled;
        private boolean holdFired;

        LookupOutcome onTick(boolean l3Latch, boolean chordActionOccurred, boolean hasHoveredItem, long nowNanos) {
            if (l3Latch && !held) {
                held = true;
                pressStartNanos = nowNanos;
                chordOrCancelled = chordActionOccurred || !hasHoveredItem;
                holdFired = false;
                return LookupOutcome.NONE;
            }
            if (l3Latch) {
                if (chordActionOccurred || !hasHoveredItem) {
                    chordOrCancelled = true;
                }
                if (!chordOrCancelled && !holdFired && (nowNanos - pressStartNanos) >= L3_HOLD_USAGES_NANOS) {
                    holdFired = true;
                    return LookupOutcome.OPEN_USAGES;
                }
                return LookupOutcome.NONE;
            }
            if (!held) {
                return LookupOutcome.NONE;
            }
            boolean shouldFireTap = !chordOrCancelled && !holdFired && hasHoveredItem;
            reset();
            return shouldFireTap ? LookupOutcome.OPEN_RECIPES : LookupOutcome.NONE;
        }

        void reset() {
            held = false;
            chordOrCancelled = false;
            holdFired = false;
        }
    }

    // -------------------------------------------------------------------------
    // 2. Analog Push-Full-Forward Auto-Sprint + LS Sprint/Walk Mode Toggle
    //    (Pressing LS while running IMMEDIATELY drops to walking; pressing LS again
    //     restores full-stick auto-sprint and immediately sprints if stick is pushed forward)
    // -------------------------------------------------------------------------
    enum SprintDecision {
        NO_CHANGE,
        START_SPRINT,
        STOP_SPRINT
    }

    static final class AnalogSprintState {
        private boolean fullStickSprintEnabled = true;
        private boolean controllerAutoSprinting;

        boolean isFullStickSprintEnabled() {
            return fullStickSprintEnabled;
        }

        SprintDecision update(
                float forwardImpulse,
                boolean toggleModePressed,
                boolean currentlySprinting,
                boolean sneaking,
                boolean usingItem,
                boolean wheelOpen,
                boolean flying) {
            if (toggleModePressed) {
                fullStickSprintEnabled = !fullStickSprintEnabled;
                if (!fullStickSprintEnabled) {
                    controllerAutoSprinting = false;
                    return currentlySprinting ? SprintDecision.STOP_SPRINT : SprintDecision.NO_CHANGE;
                }
                if (!flying && !sneaking && !usingItem && !wheelOpen && forwardImpulse >= SPRINT_KEEP_FORWARD) {
                    controllerAutoSprinting = true;
                    return currentlySprinting ? SprintDecision.NO_CHANGE : SprintDecision.START_SPRINT;
                }
                return SprintDecision.NO_CHANGE;
            }

            if (flying) {
                controllerAutoSprinting = false;
                return SprintDecision.NO_CHANGE;
            }
            if (!fullStickSprintEnabled) {
                controllerAutoSprinting = false;
                return currentlySprinting ? SprintDecision.STOP_SPRINT : SprintDecision.NO_CHANGE;
            }
            if (sneaking || usingItem) {
                if (controllerAutoSprinting && currentlySprinting) {
                    controllerAutoSprinting = false;
                    return SprintDecision.STOP_SPRINT;
                }
                controllerAutoSprinting = false;
                return SprintDecision.NO_CHANGE;
            }
            if (!wheelOpen && forwardImpulse >= SPRINT_ENGAGE_FORWARD) {
                controllerAutoSprinting = true;
                return currentlySprinting ? SprintDecision.NO_CHANGE : SprintDecision.START_SPRINT;
            }
            if (forwardImpulse < SPRINT_KEEP_FORWARD) {
                if (currentlySprinting) {
                    controllerAutoSprinting = false;
                    return SprintDecision.STOP_SPRINT;
                }
                controllerAutoSprinting = false;
            }
            return SprintDecision.NO_CHANGE;
        }

        void resetTransientSprintOnly() {
            controllerAutoSprinting = false;
        }

        void resetAll() {
            fullStickSprintEnabled = true;
            controllerAutoSprinting = false;
        }
    }

    // -------------------------------------------------------------------------
    // 3. Gentle Aim Friction (never moves camera on its own; only scales stick sensitivity)
    // -------------------------------------------------------------------------
    static double computeAimFrictionScale(double angularOffsetDeg, double marginConeDeg, double minScale) {
        if (marginConeDeg <= 0.0 || angularOffsetDeg >= marginConeDeg) {
            return 1.0;
        }
        double clampedMin = Math.max(0.1, Math.min(1.0, minScale));
        if (angularOffsetDeg <= 0.0) {
            return clampedMin;
        }
        double t = angularOffsetDeg / marginConeDeg;
        double smooth = 0.5 * (1.0 - Math.cos(Math.PI * t));
        return clampedMin + (1.0 - clampedMin) * smooth;
    }
}
