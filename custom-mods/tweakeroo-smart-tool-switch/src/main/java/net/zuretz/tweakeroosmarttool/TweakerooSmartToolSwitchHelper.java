package net.zuretz.tweakeroosmarttool;

import fi.dy.masa.malilib.util.EquipmentUtils;
import fi.dy.masa.malilib.util.GuiUtils;
import fi.dy.masa.tweakeroo.config.Configs;
import fi.dy.masa.tweakeroo.config.FeatureToggle;
import fi.dy.masa.tweakeroo.data.CachedTagManager;
import fi.dy.masa.tweakeroo.util.InventoryUtils;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class TweakerooSmartToolSwitchHelper {
    static final Logger LOGGER = LoggerFactory.getLogger("tweakeroo_smart_tool_switch");

    private static final SmartToolSwitchLogic.LruTracker LRU = new SmartToolSwitchLogic.LruTracker();

    private static final List<Integer> IGNORED_SLOTS = resolveIgnoredSlots();
    private static final Method IS_BETTER_TOOL_METHOD = resolveInventoryUtilsMethod(
            "isBetterTool", ItemStack.class, ItemStack.class, BlockState.class);
    private static final Method HAS_ENOUGH_DURABILITY_METHOD = resolveInventoryUtilsMethod(
            "hasEnoughDurability", ItemStack.class);
    private static final Method SWAP_TOOL_TO_HAND_METHOD = resolveInventoryUtilsMethod(
            "swapToolToHand", int.class, Minecraft.class);
    private static final Method ENSURE_SENT_CARRIED_METHOD = resolveEnsureSentCarriedMethod();

    private TweakerooSmartToolSwitchHelper() {
    }

    /**
     * Passive hotbar observation on client tick (NEVER changes selected slot).
     */
    public static void onClientTick(Minecraft mc) {
        if (mc == null || mc.player == null || mc.level == null) {
            LRU.reset();
            return;
        }
        LocalPlayer player = mc.player;
        if (GuiUtils.getCurrentScreen() != null || player.isSpectator()) {
            return;
        }
        Inventory inv = player.getInventory();
        int[] identities = new int[SmartToolSwitchLogic.HOTBAR_SIZE];
        for (int i = 0; i < SmartToolSwitchLogic.HOTBAR_SIZE; i++) {
            ItemStack s = inv.getItem(i);
            identities[i] = (s == null || s.isEmpty()) ? 0 : Item.getId(s.getItem());
        }
        LRU.observeTick(inv.getSelectedSlot(), identities);
    }

    /**
     * Replaces {@link InventoryUtils#trySwitchToEffectiveTool(BlockPos)} when Tweakeroo invokes it
     * (i.e. when {@code FeatureToggle.TWEAK_TOOL_SWITCH} is enabled or {@code Hotkeys.TOOL_PICK} is pressed).
     */
    public static void handleTrySwitchToEffectiveTool(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null || pos == null) {
            return;
        }
        LocalPlayer player = mc.player;
        if (player.isSpectator()
                || player.getAbilities().instabuild
                || player.containerMenu != player.inventoryMenu) {
            return;
        }

        Inventory inv = player.getInventory();
        int currentSlot = inv.getSelectedSlot();
        if (currentSlot < 0 || currentSlot >= SmartToolSwitchLogic.HOTBAR_SIZE) {
            return;
        }
        if (IGNORED_SLOTS.contains(currentSlot)) {
            return;
        }

        BlockState state = mc.level.getBlockState(pos);
        if (state == null || !SmartToolSwitchLogic.isBlockEligible(state.isAir(), state.getDestroySpeed(mc.level, pos))) {
            return;
        }

        boolean fragileNeedsSilk = (Configs.Generic.TOOL_SWAP_SILK_TOUCH_FIRST.getBooleanValue()
                        && CachedTagManager.isNeedsSilkTouch(state))
                || (Configs.Generic.TOOL_SWAP_SILK_TOUCH_OVERRIDE.getBooleanValue()
                        && CachedTagManager.isSilkTouchOverride(state));
        boolean blockNeedsShears = Configs.Generic.TOOL_SWAP_NEEDS_SHEARS_FIRST.getBooleanValue()
                && CachedTagManager.isNeedsShears(state);
        boolean checkAlmostBroken = FeatureToggle.TWEAK_SWAP_ALMOST_BROKEN_TOOLS.getBooleanValue();

        SmartToolSwitchLogic.ToolEval[] hotbarEvals = new SmartToolSwitchLogic.ToolEval[SmartToolSwitchLogic.HOTBAR_SIZE];
        for (int i = 0; i < SmartToolSwitchLogic.HOTBAR_SIZE; i++) {
            hotbarEvals[i] = evaluateStack(inv.getItem(i), state, fragileNeedsSilk, blockNeedsShears, checkAlmostBroken);
        }

        int chosenHotbarSlot = LRU.chooseHotbarSlot(
                currentSlot,
                hotbarEvals,
                (slotA, slotB) -> invokeIsBetterTool(inv.getItem(slotA), inv.getItem(slotB), state));

        if (chosenHotbarSlot >= 0) {
            if (chosenHotbarSlot != currentSlot) {
                inv.setSelectedSlot(chosenHotbarSlot);
                syncSelectedSlotWithServer(mc, chosenHotbarSlot);
            }
            return;
        }

        // No suitable tool on hotbar -> check backpack menu slots 9..35 using Tweakeroo's native swapToolToHand
        InventoryMenu menu = player.inventoryMenu;
        if (menu == null || SWAP_TOOL_TO_HAND_METHOD == null) {
            return;
        }
        int maxMenuSlot = Math.min(35, menu.slots.size() - 1);
        if (maxMenuSlot < 9) {
            return;
        }
        int chosenMenuSlot = SmartToolSwitchLogic.chooseBackpackMenuSlot(
                9,
                maxMenuSlot,
                slotIdx -> evaluateStack(
                        menu.getSlot(slotIdx).getItem(), state, fragileNeedsSilk, blockNeedsShears, checkAlmostBroken),
                (slotA, slotB) -> invokeIsBetterTool(
                        menu.getSlot(slotA).getItem(), menu.getSlot(slotB).getItem(), state));

        if (chosenMenuSlot >= 9) {
            try {
                SWAP_TOOL_TO_HAND_METHOD.invoke(null, chosenMenuSlot, mc);
                int afterSlot = inv.getSelectedSlot();
                syncSelectedSlotWithServer(mc, afterSlot);
                LRU.stampUsed(afterSlot);
            } catch (ReflectiveOperationException e) {
                LOGGER.warn("Failed to invoke Tweakeroo InventoryUtils.swapToolToHand", e);
            }
        }
    }

    private static SmartToolSwitchLogic.ToolEval evaluateStack(
            ItemStack stack,
            BlockState state,
            boolean fragileNeedsSilk,
            boolean blockNeedsShears,
            boolean checkAlmostBroken) {
        if (stack == null || stack.isEmpty()) {
            return new SmartToolSwitchLogic.ToolEval(false, true);
        }
        boolean effective = SmartToolSwitchLogic.isEffectiveToolForBlock(
                false,
                state.requiresCorrectToolForDrops(),
                stack.isCorrectToolForDrops(state),
                stack.getDestroySpeed(state),
                fragileNeedsSilk,
                EquipmentUtils.hasSilkTouch(stack),
                EquipmentUtils.isAnyTool(stack),
                blockNeedsShears,
                EquipmentUtils.isShears(stack));
        if (!effective) {
            return new SmartToolSwitchLogic.ToolEval(false, true);
        }
        boolean safeDura = isDurabilitySafe(stack, checkAlmostBroken);
        return new SmartToolSwitchLogic.ToolEval(true, safeDura);
    }

    private static boolean isDurabilitySafe(ItemStack stack, boolean checkAlmostBroken) {
        if (stack == null || stack.isEmpty() || !stack.isDamageableItem()) {
            return true;
        }
        if (checkAlmostBroken && HAS_ENOUGH_DURABILITY_METHOD != null) {
            try {
                return Boolean.TRUE.equals(HAS_ENOUGH_DURABILITY_METHOD.invoke(null, stack));
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return (stack.getMaxDamage() - stack.getDamageValue()) > 0;
    }

    private static boolean invokeIsBetterTool(ItemStack candidate, ItemStack currentBest, BlockState state) {
        if (IS_BETTER_TOOL_METHOD != null) {
            try {
                return Boolean.TRUE.equals(IS_BETTER_TOOL_METHOD.invoke(null, candidate, currentBest, state));
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return candidate.getDestroySpeed(state) > currentBest.getDestroySpeed(state);
    }

    private static void syncSelectedSlotWithServer(Minecraft mc, int chosenSlot) {
        if (mc.gameMode != null && ENSURE_SENT_CARRIED_METHOD != null) {
            try {
                ENSURE_SENT_CARRIED_METHOD.invoke(mc.gameMode);
                return;
            } catch (ReflectiveOperationException ignored) {
            }
        }
        if (mc.getConnection() != null) {
            mc.getConnection().send(new ServerboundSetCarriedItemPacket(chosenSlot));
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Integer> resolveIgnoredSlots() {
        try {
            Field f = InventoryUtils.class.getDeclaredField("TOOL_SWITCH_IGNORED_SLOTS");
            f.setAccessible(true);
            Object val = f.get(null);
            if (val instanceof List<?> list) {
                return (List<Integer>) list;
            }
        } catch (Throwable t) {
            LOGGER.warn("Could not reflect Tweakeroo InventoryUtils.TOOL_SWITCH_IGNORED_SLOTS", t);
        }
        return Collections.emptyList();
    }

    private static Method resolveInventoryUtilsMethod(String name, Class<?>... params) {
        try {
            Method m = InventoryUtils.class.getDeclaredMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (Throwable t) {
            LOGGER.warn("Could not reflect Tweakeroo InventoryUtils.{}", name, t);
            return null;
        }
    }

    private static Method resolveEnsureSentCarriedMethod() {
        try {
            Method m = MultiPlayerGameMode.class.getDeclaredMethod("ensureHasSentCarriedItem");
            m.setAccessible(true);
            return m;
        } catch (Throwable t) {
            LOGGER.warn("Could not reflect MultiPlayerGameMode.ensureHasSentCarriedItem()", t);
            return null;
        }
    }
}
