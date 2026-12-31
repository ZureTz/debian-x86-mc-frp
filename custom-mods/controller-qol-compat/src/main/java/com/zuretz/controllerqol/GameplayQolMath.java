package com.zuretz.controllerqol;

import java.util.Arrays;

final class GameplayQolMath {
    static final long L3_HOLD_USAGES_NANOS = 260_000_000L;
    static final float SPRINT_ENGAGE_FORWARD = 0.88f;
    static final float SPRINT_KEEP_FORWARD = 0.72f;
    static final double AIM_FRICTION_MIN_SCALE = 0.58;
    static final double AIM_FRICTION_MARGIN_DEG = 3.5;
    static final int LRU_STEADY_HOLD_TICKS = 8;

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

    // -------------------------------------------------------------------------
    // 4. Current-Hand Respect + LRU (Most Recently Used) Smart Tool Switcher
    // -------------------------------------------------------------------------
    record ToolCandidate(boolean effective, boolean safeDurability) {
    }

    static final class LruToolSwitchState {
        private final long[] lastUsedOrder = new long[9];
        private final int[] lastItemIdentity = new int[9];
        private long clock = 0L;
        private int steadySlot = -1;
        private int steadyTicks = 0;

        void observeTick(int selectedSlot, int[] slotItemIdentities) {
            if (slotItemIdentities != null && slotItemIdentities.length == 9) {
                for (int i = 0; i < 9; i++) {
                    if (slotItemIdentities[i] != lastItemIdentity[i]) {
                        lastItemIdentity[i] = slotItemIdentities[i];
                        if (slotItemIdentities[i] == 0) {
                            lastUsedOrder[i] = 0L;
                        }
                    }
                }
            }
            if (selectedSlot < 0 || selectedSlot >= 9) {
                steadySlot = -1;
                steadyTicks = 0;
                return;
            }
            if (selectedSlot == steadySlot) {
                steadyTicks++;
                if (steadyTicks == LRU_STEADY_HOLD_TICKS && lastItemIdentity[selectedSlot] != 0) {
                    stampUsed(selectedSlot);
                }
            } else {
                steadySlot = selectedSlot;
                steadyTicks = 1;
            }
        }

        void stampUsed(int slot) {
            if (slot >= 0 && slot < 9) {
                lastUsedOrder[slot] = ++clock;
            }
        }

        int chooseToolSlot(int currentSlot, ToolCandidate[] candidates) {
            if (candidates == null || candidates.length != 9 || currentSlot < 0 || currentSlot >= 9) {
                return currentSlot;
            }
            // Rule 1: If currently held item is ALREADY an effective & safe tool for this block,
            // NEVER yank it out of the player's hand (e.g. holding Iron Pickaxe while mining Stone)!
            ToolCandidate held = candidates[currentSlot];
            if (held != null && held.effective() && held.safeDurability()) {
                stampUsed(currentSlot);
                return currentSlot;
            }

            // Rule 2: Pick the MOST RECENTLY USED effective & safe tool across hotbar slots 0..8.
            // Tie-breaker for never-used tools (order == 0): lower slot index first.
            int bestSlot = -1;
            long bestOrder = -1L;
            for (int i = 0; i < 9; i++) {
                ToolCandidate c = candidates[i];
                if (c != null && c.effective() && c.safeDurability()) {
                    long order = lastUsedOrder[i];
                    if (bestSlot < 0 || order > bestOrder) {
                        bestSlot = i;
                        bestOrder = order;
                    }
                }
            }
            if (bestSlot >= 0) {
                stampUsed(bestSlot);
                return bestSlot;
            }
            return currentSlot;
        }

        void reset() {
            Arrays.fill(lastUsedOrder, 0L);
            Arrays.fill(lastItemIdentity, 0);
            clock = 0L;
            steadySlot = -1;
            steadyTicks = 0;
        }
    }
}
