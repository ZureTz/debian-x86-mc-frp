package net.zuretz.tweakeroosmarttool;

import java.util.Arrays;

/**
 * Pure-Java decision engine for Tweakeroo's enhanced {@code tweakToolSwitch}:
 * <ul>
 *   <li>Never switches on air, unbreakable ({@code < 0}), or 0-hardness instabreak blocks (grass, flowers, torches, crops, redstone).</li>
 *   <li>Never switches to an ineffective tool (e.g. won't pull out a Pickaxe/Sword when mining Dirt without a Shovel, or Glass without Silk Touch).</li>
 *   <li><b>Rule 1 (Current-Hand Respect)</b>: If the currently held hotbar item is ALREADY an effective &amp; durability-safe tool for the target block, keep it in hand instead of yanking another tool.</li>
 *   <li><b>Rule 2 (Steady-Hold LRU + Tweakeroo Tie-Breaker)</b>: Among effective &amp; durability-safe hotbar tools, prefer the most recently deliberately held tool ({@code >= 8} steady ticks), breaking ties via Tweakeroo's native {@code InventoryUtils.isBetterTool}.</li>
 *   <li><b>Rule 3 (Backpack Fallback)</b>: If no suitable tool is on the hotbar, search backpack slots {@code 9..35} for a genuinely effective &amp; durability-safe tool using Tweakeroo's {@code isBetterTool} comparator.</li>
 * </ul>
 */
public final class SmartToolSwitchLogic {
    public static final int HOTBAR_SIZE = 9;
    public static final int LRU_STEADY_HOLD_TICKS = 8;

    private SmartToolSwitchLogic() {
    }

    @FunctionalInterface
    public interface BetterToolComparator {
        /**
         * Returns {@code true} if candidate slot {@code slotA} is a better tool than {@code slotB}.
         */
        boolean isBetter(int slotA, int slotB);
    }

    public record ToolEval(boolean effective, boolean safeDurability) {
        public boolean isUsable() {
            return effective && safeDurability;
        }
    }

    public static boolean isBlockEligible(boolean isAir, float blockDestroySpeed) {
        return !isAir && blockDestroySpeed > 0.0f;
    }

    /**
     * Evaluates whether a given item stack is genuinely effective at mining/harvesting the target block,
     * fixing upstream Tweakeroo's fallback bug where non-matching high-tier tools (e.g. Netherite Pickaxe
     * on Dirt or unenchanted Pickaxe on Glass) were chosen via {@code betterMaterial}.
     */
    public static boolean isEffectiveToolForBlock(
            boolean empty,
            boolean requiresCorrectToolForDrops,
            boolean isCorrectToolForDrops,
            float toolDestroySpeed,
            boolean fragileNeedsSilkTouch,
            boolean hasSilkTouch,
            boolean isAnyTool,
            boolean blockNeedsShears,
            boolean isShears) {
        if (empty) {
            return false;
        }
        if (requiresCorrectToolForDrops) {
            return isCorrectToolForDrops;
        }
        // Excludes Sword's generic 1.5f plant multiplier while including real tools (>= 2.0f) & bamboo (60.0f)
        if (isCorrectToolForDrops || toolDestroySpeed > 1.5f) {
            return true;
        }
        // Fragile blocks that drop nothing without Silk Touch (e.g. Glass, Ice, Sea Lantern, Glowstone)
        if (fragileNeedsSilkTouch && hasSilkTouch && isAnyTool) {
            return true;
        }
        if (blockNeedsShears && isShears) {
            return true;
        }
        return false;
    }

    public static final class LruTracker {
        private final long[] lastUsedOrder = new long[HOTBAR_SIZE];
        private final int[] lastItemIdentity = new int[HOTBAR_SIZE];
        private long clock = 0L;
        private int steadySlot = -1;
        private int steadyTicks = 0;

        public void observeTick(int selectedSlot, int[] slotItemIdentities) {
            if (slotItemIdentities != null && slotItemIdentities.length == HOTBAR_SIZE) {
                for (int i = 0; i < HOTBAR_SIZE; i++) {
                    if (slotItemIdentities[i] != lastItemIdentity[i]) {
                        lastItemIdentity[i] = slotItemIdentities[i];
                        if (slotItemIdentities[i] == 0) {
                            lastUsedOrder[i] = 0L;
                        }
                    }
                }
            }
            if (selectedSlot < 0 || selectedSlot >= HOTBAR_SIZE) {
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

        public void stampUsed(int slot) {
            if (slot >= 0 && slot < HOTBAR_SIZE) {
                lastUsedOrder[slot] = ++clock;
            }
        }

        public long getOrder(int slot) {
            return (slot >= 0 && slot < HOTBAR_SIZE) ? lastUsedOrder[slot] : 0L;
        }

        public void reset() {
            Arrays.fill(lastUsedOrder, 0L);
            Arrays.fill(lastItemIdentity, 0);
            clock = 0L;
            steadySlot = -1;
            steadyTicks = 0;
        }

        /**
         * Chooses the hotbar slot {@code [0..8]} to use, or returns {@code -1} if NO hotbar slot
         * contains an effective &amp; durability-safe tool (indicating caller may check backpack slots {@code 9..35}).
         */
        public int chooseHotbarSlot(
                int currentSlot,
                ToolEval[] hotbarCandidates,
                BetterToolComparator tieBreaker) {
            if (hotbarCandidates == null
                    || hotbarCandidates.length != HOTBAR_SIZE
                    || currentSlot < 0
                    || currentSlot >= HOTBAR_SIZE) {
                return -1;
            }

            // Rule 1: Current-Hand Respect — if current main-hand item is already effective & durability-safe, keep it!
            ToolEval held = hotbarCandidates[currentSlot];
            if (held != null && held.isUsable()) {
                stampUsed(currentSlot);
                return currentSlot;
            }

            // Rule 2: Pick Most Recently Used usable hotbar tool; break equal-LRU ties with Tweakeroo's isBetterTool.
            int bestSlot = -1;
            long bestOrder = -1L;
            for (int i = 0; i < HOTBAR_SIZE; i++) {
                ToolEval c = hotbarCandidates[i];
                if (c == null || !c.isUsable()) {
                    continue;
                }
                long order = lastUsedOrder[i];
                if (bestSlot < 0 || order > bestOrder) {
                    bestSlot = i;
                    bestOrder = order;
                } else if (order == bestOrder && tieBreaker != null && tieBreaker.isBetter(i, bestSlot)) {
                    bestSlot = i;
                }
            }

            if (bestSlot >= 0) {
                stampUsed(bestSlot);
            }
            return bestSlot;
        }
    }

    /**
     * Searches backpack menu slots (e.g. {@code 9..35}) for the best usable tool when no hotbar slot matched.
     *
     * @return winning menu slot index in {@code [startSlot..endSlotInclusive]}, or {@code -1} if none is usable.
     */
    public static int chooseBackpackMenuSlot(
            int startSlot,
            int endSlotInclusive,
            java.util.function.IntFunction<ToolEval> evalAtMenuSlot,
            BetterToolComparator comparator) {
        int bestMenuSlot = -1;
        for (int slot = startSlot; slot <= endSlotInclusive; slot++) {
            ToolEval eval = evalAtMenuSlot.apply(slot);
            if (eval == null || !eval.isUsable()) {
                continue;
            }
            if (bestMenuSlot < 0 || (comparator != null && comparator.isBetter(slot, bestMenuSlot))) {
                bestMenuSlot = slot;
            }
        }
        return bestMenuSlot;
    }
}
