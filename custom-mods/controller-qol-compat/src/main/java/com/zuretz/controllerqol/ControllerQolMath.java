package com.zuretz.controllerqol;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

final class ControllerQolMath {
    static final float REI_SCROLL_ENGAGE = 0.38f;
    static final float REI_SCROLL_RELEASE = 0.26f;
    static final long REI_SCROLL_INITIAL_DELAY_NANOS = 280_000_000L;
    static final long REI_SCROLL_FAST_INTERVAL_NANOS = 135_000_000L;
    static final long REI_SCROLL_SLOW_INTERVAL_NANOS = 240_000_000L;

    private ControllerQolMath() {
    }

    /**
     * Computes scale-compensated world-coordinate pan delta from a normalized stick axis [-1, 1].
     * Applies a deadzone and quadratic response curve for smooth fine positioning and fast travel.
     */
    static double computeMapPanDelta(float axis, float deadzone, double baseBlocksPerSec, double mapScale, double dtSeconds) {
        double abs = Math.abs(axis);
        if (abs <= deadzone || dtSeconds <= 0.0) {
            return 0.0;
        }
        double norm = Math.min(1.0, (abs - deadzone) / Math.max(0.001, 1.0 - deadzone));
        double curved = norm * norm;
        double safeScale = Math.max(0.05, mapScale);
        double blocksPerSec = baseBlocksPerSec / safeScale;
        return Math.copySign(curved * blocksPerSec * dtSeconds, axis);
    }

    /**
     * Clamps a waypoint list index change within [0, count - 1], returning -1 if empty.
     */
    static int stepListIndex(int currentIndex, int delta, int count) {
        if (count <= 0) {
            return -1;
        }
        if (currentIndex < 0 || currentIndex >= count) {
            return delta >= 0 ? 0 : count - 1;
        }
        int next = currentIndex + delta;
        if (next < 0) {
            return 0;
        }
        if (next >= count) {
            return count - 1;
        }
        return next;
    }

    /**
     * Wraps a dropdown index change within [0, count - 1], returning -1 if count <= 1.
     */
    static int cycleDropdownIndex(int currentIndex, int delta, int count) {
        if (count <= 1) {
            return -1;
        }
        int base = (currentIndex < 0 || currentIndex >= count) ? 0 : currentIndex;
        int next = (base + delta) % count;
        if (next < 0) {
            next += count;
        }
        return next;
    }

    /**
     * Matches Xaero right-click option keys or display names that perform teleportation.
     */
    static boolean isTeleportOptionText(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        return lower.contains("teleport") || text.contains("传送");
    }

    /**
     * Tracks a hold-to-paint gesture across crafting grid slots so sweeping a held stack
     * places exactly 1 item into each newly entered slot without repeating until released.
     */
    static final class CraftingDragPaintState {
        private boolean active;
        private final Set<Integer> visitedSlots = new HashSet<>();

        boolean onTick(boolean holdActive, boolean hasCarriedItem, int hoveredCraftingSlotIndex) {
            if (!holdActive || !hasCarriedItem) {
                reset();
                return false;
            }
            if (hoveredCraftingSlotIndex < 0) {
                return false;
            }
            if (!active) {
                active = true;
                visitedSlots.clear();
            }
            return visitedSlots.add(hoveredCraftingSlotIndex);
        }

        boolean isActive() {
            return active;
        }

        int visitedCount() {
            return visitedSlots.size();
        }

        void reset() {
            active = false;
            visitedSlots.clear();
        }
    }

    /**
     * Tames right-stick vertical scrolling over REI's PaginatedEntryListWidget so a flick flips
     * exactly 1 page, holding repeats at a comfortable human pace (~4-7 pages/sec), and releasing
     * stops immediately with zero momentum overshoot.
     *
     * @param scrollUpMinusDown positive when tilting right stick up (previous page -> -1),
     *                          negative when tilting right stick down (next page -> +1).
     * @return -1 for previous page, +1 for next page, or 0 for no page change this tick.
     */
    static final class ReiPageScrollPacer {
        private int activeDirection = 0; // -1 = prev page (stick up), +1 = next page (stick down)
        private long nextTriggerNanos = 0L;

        int onUpdate(float scrollUpMinusDown, long nowNanos) {
            float abs = Math.abs(scrollUpMinusDown);
            if (activeDirection == 0) {
                if (abs < REI_SCROLL_ENGAGE) {
                    return 0;
                }
                activeDirection = scrollUpMinusDown > 0.0f ? -1 : 1;
                nextTriggerNanos = nowNanos + REI_SCROLL_INITIAL_DELAY_NANOS;
                return activeDirection;
            }

            int desiredDir = scrollUpMinusDown > 0.0f ? -1 : 1;
            if (abs < REI_SCROLL_RELEASE) {
                reset();
                return 0;
            }
            if (desiredDir != activeDirection && abs >= REI_SCROLL_ENGAGE) {
                activeDirection = desiredDir;
                nextTriggerNanos = nowNanos + REI_SCROLL_INITIAL_DELAY_NANOS;
                return activeDirection;
            }
            if (nowNanos >= nextTriggerNanos) {
                double t = Math.clamp((abs - REI_SCROLL_RELEASE) / (1.0 - REI_SCROLL_RELEASE), 0.0, 1.0);
                long interval = Math.round(REI_SCROLL_SLOW_INTERVAL_NANOS
                        - t * (REI_SCROLL_SLOW_INTERVAL_NANOS - REI_SCROLL_FAST_INTERVAL_NANOS));
                nextTriggerNanos = nowNanos + interval;
                return activeDirection;
            }
            return 0;
        }

        void reset() {
            activeDirection = 0;
            nextTriggerNanos = 0L;
        }
    }

    /**
     * Replicates Controlify's silky-smooth {@code VirtualMouseState} continuous fractional scroll
     * buffer for analog triggers (LT / RT) on Xaero's World Map at full render frame rate (60-240+ FPS):
     * <ul>
     *   <li>Eliminates integer {@code ±1.0} step quantization so Xaero's {@code destScale *= 1.2^delta}
     *       and {@code SinAnimation} advance continuously every frame without start-stop stutter.</li>
     *   <li>Applies a smooth linear+quadratic analog trigger curve for fine slow zoom on light squeeze
     *       and fast sweeping zoom on full pull, plus gentle exponential inertia glide on release.</li>
     * </ul>
     */
    static final class SmoothMapZoomState {
        static final float TRIGGER_DEADZONE = 0.08f;
        static final double MAX_ZOOM_UNITS_PER_SEC = 15.0;
        static final double BUFFER_DECAY_PER_SEC = 20.0;
        static final double REVERSAL_DAMP_PER_SEC = 45.0;
        static final double MIN_FRAME_DT_SECONDS = 0.002;

        private double velocityBuffer = 0.0;
        private double pendingDtSeconds = 0.0;

        double onFrame(float rawZoomIn, float rawZoomOut, double dtSeconds) {
            if (dtSeconds <= 0.0) {
                return 0.0;
            }
            pendingDtSeconds += Math.min(0.1, dtSeconds);
            if (pendingDtSeconds < MIN_FRAME_DT_SECONDS) {
                return 0.0;
            }
            double dt = pendingDtSeconds;
            pendingDtSeconds = 0.0;

            double netInput = curveTrigger(rawZoomIn) - curveTrigger(rawZoomOut);
            if (netInput != 0.0 && netInput * velocityBuffer < 0.0) {
                velocityBuffer *= Math.exp(-REVERSAL_DAMP_PER_SEC * dt);
            }
            velocityBuffer += netInput * MAX_ZOOM_UNITS_PER_SEC * dt;

            double drainFraction = 1.0 - Math.exp(-BUFFER_DECAY_PER_SEC * dt);
            double frameDelta = velocityBuffer * drainFraction;
            velocityBuffer -= frameDelta;

            if (netInput == 0.0 && Math.abs(velocityBuffer) < 0.0005) {
                velocityBuffer = 0.0;
            }
            return Math.abs(frameDelta) >= 0.0001 ? frameDelta : 0.0;
        }

        private static double curveTrigger(float raw) {
            if (raw <= TRIGGER_DEADZONE) {
                return 0.0;
            }
            double norm = Math.min(1.0, (raw - TRIGGER_DEADZONE) / (1.0 - TRIGGER_DEADZONE));
            return norm * (0.35 + 0.65 * norm);
        }

        void reset() {
            velocityBuffer = 0.0;
            pendingDtSeconds = 0.0;
        }
    }
}
