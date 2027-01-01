package com.zuretz.controllerqol;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java, Minecraft-free state machines and geometry helpers for technical mod
 * (Litematica / Syncmatica / MiniHUD / MaLiLib) controller ergonomics.
 */
final class TechControllerLogic {
    private TechControllerLogic() {
    }

    /**
     * Smooth right-stick vertical list scroller for MaLiLib WidgetListBase / WidgetDropDownList screens.
     * Positive axis = stick pushed UP (scroll upward -> negative scrollbar offset).
     * Negative axis = stick pushed DOWN (scroll downward -> positive scrollbar offset).
     */
    static final class MalilibScrollPacer {
        static final float DEADZONE = 0.24f;
        static final long INITIAL_HOLD_DELAY_NANOS = 200_000_000L;
        static final long SLOW_REPEAT_INTERVAL_NANOS = 135_000_000L;
        static final long FAST_REPEAT_INTERVAL_NANOS = 48_000_000L;

        private int activeDirection; // -1 = scroll up, +1 = scroll down, 0 = idle
        private long nextStepNanos;

        void reset() {
            activeDirection = 0;
            nextStepNanos = 0L;
        }

        /**
         * @param upMinusDownAxis right-stick vertical axis in [-1, 1] where +1 is UP and -1 is DOWN
         * @param nowNanos monotonic clock in nanoseconds
         * @return scrollbar delta: -1 (scroll up one row), +1 (scroll down one row), or 0
         */
        int onUpdate(float upMinusDownAxis, long nowNanos) {
            float mag = Math.abs(upMinusDownAxis);
            if (mag < DEADZONE) {
                reset();
                return 0;
            }
            int dir = upMinusDownAxis > 0f ? -1 : 1;
            if (dir != activeDirection) {
                activeDirection = dir;
                nextStepNanos = nowNanos + INITIAL_HOLD_DELAY_NANOS;
                return dir;
            }
            if (nowNanos >= nextStepNanos) {
                float norm = Math.clamp((mag - DEADZONE) / (1.0f - DEADZONE), 0.0f, 1.0f);
                long interval = Math.round(
                        SLOW_REPEAT_INTERVAL_NANOS - norm * (SLOW_REPEAT_INTERVAL_NANOS - FAST_REPEAT_INTERVAL_NANOS));
                nextStepNanos = nowNanos + Math.max(FAST_REPEAT_INTERVAL_NANOS, interval);
                return dir;
            }
            return 0;
        }
    }

    /**
     * Candidate top-level button inspected for MaLiLib tab-bar detection (GuiConfigs / GuiShapeManager / etc.).
     */
    record TabCandidate(int x, int y, int width, int height, boolean enabled, int originalIndex) {
    }

    record TabRow(List<TabCandidate> orderedTabs, int activePosition) {
    }

    /**
     * Detects a MaLiLib top horizontal tab bar:
     * - Multiple buttons on the same horizontal row near the top of the screen (y in [16, 48], height in [16, 24])
     * - Exactly ONE button is disabled (the currently selected tab) and >= 1 others are enabled.
     * - Sorted left-to-right by X coordinate.
     */
    static TabRow detectTabRow(List<TabCandidate> candidates) {
        if (candidates == null || candidates.size() < 2) {
            return null;
        }
        Map<Integer, List<TabCandidate>> byRowY = new HashMap<>();
        for (TabCandidate c : candidates) {
            if (c.y() < 16 || c.y() > 48 || c.height() < 16 || c.height() > 24 || c.width() < 20) {
                continue;
            }
            // Bucket within +/-1 px to handle minor rounding
            int bucketY = c.y();
            for (Integer existingY : byRowY.keySet()) {
                if (Math.abs(existingY - c.y()) <= 1) {
                    bucketY = existingY;
                    break;
                }
            }
            byRowY.computeIfAbsent(bucketY, k -> new ArrayList<>()).add(c);
        }

        TabRow best = null;
        for (List<TabCandidate> row : byRowY.values()) {
            if (row.size() < 2) {
                continue;
            }
            row.sort(Comparator.comparingInt(TabCandidate::x));
            int disabledCount = 0;
            int activePos = -1;
            for (int i = 0; i < row.size(); i++) {
                if (!row.get(i).enabled()) {
                    disabledCount++;
                    activePos = i;
                }
            }
            if (disabledCount == 1 && activePos >= 0) {
                if (best == null || row.size() > best.orderedTabs().size()) {
                    best = new TabRow(List.copyOf(row), activePos);
                }
            }
        }
        return best;
    }

    /**
     * Cycles a tab index with wrap-around, returning -1 if there is nothing to switch to.
     */
    static int stepTabIndex(int activePos, int delta, int tabCount) {
        if (tabCount <= 1 || delta == 0) {
            return -1;
        }
        int base = Math.clamp(activePos, 0, tabCount - 1);
        int next = Math.floorMod(base + delta, tabCount);
        return next == base ? -1 : next;
    }

    /**
     * Computes a comfortable half-page scroll step for LT/RT fast paging in MaLiLib lists.
     */
    static int computeFastPageStep(int visibleEntries) {
        if (visibleEntries <= 2) {
            return 3;
        }
        return Math.max(3, visibleEntries / 2);
    }

    static boolean isPointWithinRect(int x, int y, int rx, int ry, int rw, int rh) {
        return rw > 0 && rh > 0 && x >= rx && x < rx + rw && y >= ry && y < ry + rh;
    }

    /**
     * Edge-trigger + hold-repeat + vanilla-suppression gate for bridging controller LT/RT to
     * Litematica Easy Place and Stick Tool.
     *
     * Key guarantees:
     * 1) Captures fast (<50ms) trigger taps queued into KeyMapping.clickCount between 20 TPS ticks,
     *    even if the trigger was released before START_CLIENT_TICK runs.
     * 2) Captures rapid double-taps that arrive during Controlify's 100ms pulseHoldUntilNanos window.
     * 3) Only repeats Easy Place while the physical trigger is actively held (not on pulseHold tail).
     * 4) Once an LT/RT/Pick press is intercepted by Easy Place or Stick Tool, suppresses vanilla
     *    KeyMapping leaks across hold-cooldown ticks and Controlify's pulseHold tail until full release.
     * 5) Zero misfires when a screen closes while LT/RT is still held.
     */
    static final class TriggerBridgeState {
        static final int EASY_PLACE_HOLD_INTERVAL_TICKS = 2;

        private boolean prevUseHeld;
        private boolean prevAttackHeld;
        private boolean prevPickHeld;
        private boolean suppressUntilRelease;
        private boolean useIntercepted;
        private boolean attackIntercepted;
        private boolean pickIntercepted;
        private int easyPlaceHoldCooldownTicks;

        void resetAndSuppressUntilRelease() {
            suppressUntilRelease = true;
            useIntercepted = false;
            attackIntercepted = false;
            pickIntercepted = false;
            easyPlaceHoldCooldownTicks = 0;
        }

        void resetClean() {
            prevUseHeld = false;
            prevAttackHeld = false;
            prevPickHeld = false;
            suppressUntilRelease = false;
            useIntercepted = false;
            attackIntercepted = false;
            pickIntercepted = false;
            easyPlaceHoldCooldownTicks = 0;
        }

        void markUseIntercepted() {
            useIntercepted = true;
        }

        void markAttackIntercepted() {
            attackIntercepted = true;
        }

        void markPickIntercepted() {
            pickIntercepted = true;
        }

        boolean shouldSuppressVanillaUse() {
            return useIntercepted;
        }

        boolean shouldSuppressVanillaAttack() {
            return attackIntercepted;
        }

        boolean shouldSuppressVanillaPick() {
            return pickIntercepted;
        }

        record TickDecision(
                boolean fireUsePress,
                boolean fireEasyPlaceHold,
                boolean fireAttackPress,
                boolean firePickPress) {
            static final TickDecision NONE = new TickDecision(false, false, false, false);
        }

        TickDecision update(
                boolean controllerInWorld,
                boolean useHeld,
                boolean usePendingClick,
                boolean useKeyDown,
                boolean attackHeld,
                boolean attackPendingClick,
                boolean attackKeyDown,
                boolean pickHeld,
                boolean pickPendingClick,
                boolean pickKeyDown,
                boolean easyPlaceHoldAllowed) {
            boolean anyUseSignal = useHeld || usePendingClick || useKeyDown;
            boolean anyAttackSignal = attackHeld || attackPendingClick || attackKeyDown;
            boolean anyPickSignal = pickHeld || pickPendingClick || pickKeyDown;

            if (!anyUseSignal) {
                useIntercepted = false;
            }
            if (!anyAttackSignal) {
                attackIntercepted = false;
            }
            if (!anyPickSignal) {
                pickIntercepted = false;
            }

            if (!controllerInWorld) {
                resetAndSuppressUntilRelease();
                prevUseHeld = useHeld;
                prevAttackHeld = attackHeld;
                prevPickHeld = pickHeld;
                return TickDecision.NONE;
            }

            if (suppressUntilRelease) {
                if (!anyUseSignal && !anyAttackSignal && !anyPickSignal) {
                    suppressUntilRelease = false;
                }
                prevUseHeld = useHeld;
                prevAttackHeld = attackHeld;
                prevPickHeld = pickHeld;
                return TickDecision.NONE;
            }

            boolean usePress = usePendingClick || (useHeld && !prevUseHeld);
            boolean attackPress = attackPendingClick || (attackHeld && !prevAttackHeld);
            boolean pickPress = pickPendingClick || (pickHeld && !prevPickHeld);

            boolean easyHold = false;
            if (usePress) {
                easyPlaceHoldCooldownTicks = EASY_PLACE_HOLD_INTERVAL_TICKS;
            } else if (useHeld && easyPlaceHoldAllowed) {
                if (easyPlaceHoldCooldownTicks > 0) {
                    easyPlaceHoldCooldownTicks--;
                }
                if (easyPlaceHoldCooldownTicks <= 0) {
                    easyHold = true;
                    easyPlaceHoldCooldownTicks = EASY_PLACE_HOLD_INTERVAL_TICKS;
                }
            } else {
                easyPlaceHoldCooldownTicks = 0;
            }

            prevUseHeld = useHeld;
            prevAttackHeld = attackHeld;
            prevPickHeld = pickHeld;

            return new TickDecision(usePress, easyHold, attackPress, pickPress);
        }
    }
}
