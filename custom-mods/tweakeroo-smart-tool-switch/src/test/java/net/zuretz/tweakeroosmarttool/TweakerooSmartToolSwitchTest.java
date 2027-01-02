package net.zuretz.tweakeroosmarttool;

public final class TweakerooSmartToolSwitchTest {
    public static void main(String[] args) {
        testZeroHardnessAndAirSkipped();
        testCurrentHandRespectAndLruAndTweakerooTieBreaker();
        testUselessSwapsPreventedOnDirtAndFragileGlass();
        testBackpackFallbackAndLowDurability();
        System.out.println("TweakerooSmartToolSwitchTest: ALL PASSED");
    }

    private static void testZeroHardnessAndAirSkipped() {
        assertTrue(!SmartToolSwitchLogic.isBlockEligible(true, 1.5f), "air never switches");
        assertTrue(!SmartToolSwitchLogic.isBlockEligible(false, -1.0f), "bedrock never switches");
        assertTrue(!SmartToolSwitchLogic.isBlockEligible(false, 0.0f), "0-hardness tall grass/torches/crops never switch");
        assertTrue(SmartToolSwitchLogic.isBlockEligible(false, 0.2f), "leaves eligible");
        assertTrue(SmartToolSwitchLogic.isBlockEligible(false, 0.3f), "glass eligible");
        assertTrue(SmartToolSwitchLogic.isBlockEligible(false, 1.0f), "bamboo eligible");
        assertTrue(SmartToolSwitchLogic.isBlockEligible(false, 4.0f), "cobweb eligible");
    }

    private static void testCurrentHandRespectAndLruAndTweakerooTieBreaker() {
        SmartToolSwitchLogic.LruTracker lru = new SmartToolSwitchLogic.LruTracker();
        // 0: Iron Pick, 1: Eff V Diamond Pick, 4: Torch
        int[] ids = new int[] {101, 202, 0, 0, 303, 0, 0, 0, 0};

        SmartToolSwitchLogic.ToolEval[] stoneEvals = emptyHotbar();
        stoneEvals[0] = new SmartToolSwitchLogic.ToolEval(true, true); // Iron Pick
        stoneEvals[1] = new SmartToolSwitchLogic.ToolEval(true, true); // Diamond Pick

        // Tweakeroo's native isBetterTool prefers slot 1 (Diamond) over slot 0 (Iron)
        SmartToolSwitchLogic.BetterToolComparator tweakerooTieBreaker = (a, b) -> a == 1 && b == 0;

        // 1. Fresh session (both LRU == 0), holding Torch (slot 4) -> tie-breaker picks Tweakeroo's best tool (slot 1)!
        assertEq(1, lru.chooseHotbarSlot(4, stoneEvals, tweakerooTieBreaker),
                "equal LRU (0) falls back to Tweakeroo isBetterTool tie-breaker (Diamond Pick)");

        // 2. Player deliberately holds Iron Pickaxe (slot 0) and mines Stone -> Current-Hand Respect keeps slot 0!
        assertEq(0, lru.chooseHotbarSlot(0, stoneEvals, tweakerooTieBreaker),
                "holding Iron Pickaxe on Stone keeps Iron Pickaxe in hand");

        // 3. Player switches to Torch (slot 4), scrolling over Diamond Pick (slot 1) for only 2 ticks (< 8 steady ticks)
        lru.observeTick(1, ids);
        lru.observeTick(1, ids);
        for (int t = 0; t < 10; t++) {
            lru.observeTick(4, ids);
        }
        assertEq(0, lru.chooseHotbarSlot(4, stoneEvals, tweakerooTieBreaker),
                "brief 2-tick scroll-over does not override Iron Pickaxe LRU");

        // 4. Player deliberately holds Diamond Pickaxe (slot 1) for >= 8 steady ticks, then switches to Torch (slot 4)
        for (int t = 0; t < SmartToolSwitchLogic.LRU_STEADY_HOLD_TICKS; t++) {
            lru.observeTick(1, ids);
        }
        lru.observeTick(4, ids);
        assertEq(1, lru.chooseHotbarSlot(4, stoneEvals, tweakerooTieBreaker),
                "steady hold updates LRU to Diamond Pickaxe");

        // 5. Holding Iron Pickaxe (slot 0) on Obsidian -> slot 0 ineffective, upgrades to Diamond Pickaxe (slot 1)
        SmartToolSwitchLogic.ToolEval[] obsidianEvals = emptyHotbar();
        obsidianEvals[0] = new SmartToolSwitchLogic.ToolEval(false, true);
        obsidianEvals[1] = new SmartToolSwitchLogic.ToolEval(true, true);
        assertEq(1, lru.chooseHotbarSlot(0, obsidianEvals, tweakerooTieBreaker),
                "upgrades from Iron Pickaxe to Diamond Pickaxe on Obsidian");
    }

    private static void testUselessSwapsPreventedOnDirtAndFragileGlass() {
        // Mining Dirt (requiresCorrectTool=false): Netherite Pickaxe / Sword have speed=1.0f, isCorrect=false -> NOT effective!
        assertTrue(!SmartToolSwitchLogic.isEffectiveToolForBlock(
                false, false, false, 1.0f, false, false, true, false, false),
                "Pickaxe must NOT be treated as effective on Dirt");
        // Shovel on Dirt (speed=8.0f) -> effective!
        assertTrue(SmartToolSwitchLogic.isEffectiveToolForBlock(
                false, false, true, 8.0f, false, false, true, false, false),
                "Shovel is effective on Dirt");

        // Sword on Leaves (generic 1.5f plant multiplier, NOT > 1.5f) -> NOT effective!
        assertTrue(!SmartToolSwitchLogic.isEffectiveToolForBlock(
                false, false, false, 1.5f, false, false, false, false, false),
                "Sword 1.5f generic multiplier excluded on Leaves");
        // Sword on Bamboo (speed=60.0f > 1.5f) -> effective!
        assertTrue(SmartToolSwitchLogic.isEffectiveToolForBlock(
                false, false, false, 60.0f, false, false, false, false, false),
                "Sword 60.0f multiplier included on Bamboo");

        // Fragile Glass (fragileNeedsSilkTouch=true): unenchanted Diamond Pickaxe -> NOT effective!
        assertTrue(!SmartToolSwitchLogic.isEffectiveToolForBlock(
                false, false, false, 1.0f, true, false, true, false, false),
                "non-Silk-Touch tool must NOT switch on Glass");
        // Silk Touch Pickaxe on Glass -> effective!
        assertTrue(SmartToolSwitchLogic.isEffectiveToolForBlock(
                false, false, false, 1.0f, true, true, true, false, false),
                "Silk Touch tool switches on Glass");
    }

    private static void testBackpackFallbackAndLowDurability() {
        SmartToolSwitchLogic.LruTracker lru = new SmartToolSwitchLogic.LruTracker();
        SmartToolSwitchLogic.ToolEval[] noHotbarShovel = emptyHotbar();
        // Hotbar has only nearly-broken shovel in slot 2 (effective=true, safeDurability=false)
        noHotbarShovel[2] = new SmartToolSwitchLogic.ToolEval(true, false);
        assertEq(-1, lru.chooseHotbarSlot(0, noHotbarShovel, null),
                "no safe hotbar shovel returns -1 to trigger backpack check");

        // Backpack has Iron Shovel at menu slot 14 and Diamond Shovel at menu slot 22
        int backpackPick = SmartToolSwitchLogic.chooseBackpackMenuSlot(
                9,
                35,
                slot -> (slot == 14 || slot == 22)
                        ? new SmartToolSwitchLogic.ToolEval(true, true)
                        : new SmartToolSwitchLogic.ToolEval(false, true),
                (slotA, slotB) -> slotA == 22 && slotB == 14);
        assertEq(22, backpackPick, "backpack search picks best usable shovel at menu slot 22");

        // Backpack has NO shovel at all -> returns -1 (no useless swap!)
        int noneInBackpack = SmartToolSwitchLogic.chooseBackpackMenuSlot(
                9,
                35,
                slot -> new SmartToolSwitchLogic.ToolEval(false, true),
                (a, b) -> true);
        assertEq(-1, noneInBackpack, "empty backpack search returns -1 without swapping");
    }

    private static SmartToolSwitchLogic.ToolEval[] emptyHotbar() {
        SmartToolSwitchLogic.ToolEval[] arr = new SmartToolSwitchLogic.ToolEval[SmartToolSwitchLogic.HOTBAR_SIZE];
        for (int i = 0; i < SmartToolSwitchLogic.HOTBAR_SIZE; i++) {
            arr[i] = new SmartToolSwitchLogic.ToolEval(false, true);
        }
        return arr;
    }

    private static void assertEq(int expected, int actual, String msg) {
        if (expected != actual) {
            throw new AssertionError(msg + ": expected=" + expected + ", actual=" + actual);
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Assertion failed: " + msg);
        }
    }
}
