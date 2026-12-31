package com.zuretz.controllerqol;

import dev.isxander.controlify.impl.utils.MinecraftUtil;
import java.lang.reflect.Method;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

final class LruToolSwitchManager {
    private static final int ENCHANTED_SAFE_DURABILITY_THRESHOLD = 10;
    private static final Method ENSURE_SENT_CARRIED_METHOD = findEnsureSentCarriedMethod();

    private static final GameplayQolMath.LruToolSwitchState STATE = new GameplayQolMath.LruToolSwitchState();
    private static BlockPos lastMinedPos;

    private LruToolSwitchManager() {
    }

    private static Method findEnsureSentCarriedMethod() {
        try {
            Method m = MultiPlayerGameMode.class.getDeclaredMethod("ensureHasSentCarriedItem");
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException e) {
            ControllerQolEntrypoint.LOGGER.warn("Could not reflect MultiPlayerGameMode.ensureHasSentCarriedItem()", e);
            return null;
        }
    }

    static void register() {
        AttackBlockCallback.EVENT.register(LruToolSwitchManager::onAttackBlock);
    }

    static void onClientTick(Minecraft mc) {
        if (mc == null || mc.player == null || mc.level == null) {
            STATE.reset();
            lastMinedPos = null;
            return;
        }
        LocalPlayer player = mc.player;
        Inventory inv = player.getInventory();
        int[] identities = new int[9];
        for (int i = 0; i < 9; i++) {
            ItemStack s = inv.getItem(i);
            identities[i] = s.isEmpty() ? 0 : Item.getId(s.getItem());
        }

        if (MinecraftUtil.getScreen() == null && !player.isSpectator()) {
            STATE.observeTick(inv.getSelectedSlot(), identities);
        }

        // Also handle continuous mining across adjacent blocks (e.g. sweeping from Dirt into Stone while holding RT)
        if (mc.gameMode != null
                && mc.gameMode.isDestroying()
                && MinecraftUtil.getScreen() == null
                && mc.hitResult instanceof BlockHitResult bhr) {
            BlockPos pos = bhr.getBlockPos();
            if (!pos.equals(lastMinedPos)) {
                lastMinedPos = pos.immutable();
                trySwitchToolForBlock(mc, player, mc.level, pos);
            }
        } else {
            lastMinedPos = null;
        }
    }

    private static InteractionResult onAttackBlock(
            Player player, Level level, InteractionHand hand, BlockPos pos, Direction direction) {
        if (level.isClientSide()
                && hand == InteractionHand.MAIN_HAND
                && player instanceof LocalPlayer localPlayer) {
            lastMinedPos = pos.immutable();
            trySwitchToolForBlock(Minecraft.getInstance(), localPlayer, level, pos);
        }
        return InteractionResult.PASS;
    }

    private static void trySwitchToolForBlock(Minecraft mc, LocalPlayer player, Level level, BlockPos pos) {
        if (mc == null
                || player.isSpectator()
                || player.getAbilities().instabuild
                || player.containerMenu != player.inventoryMenu) {
            return;
        }

        BlockState state = level.getBlockState(pos);
        // Never switch tools for air, unbreakable blocks (< 0), or instant-break blocks (grass, torches, flowers == 0)
        float hardness = state.getDestroySpeed(level, pos);
        if (state.isAir() || hardness <= 0.0f) {
            return;
        }

        Inventory inv = player.getInventory();
        int currentSlot = inv.getSelectedSlot();
        GameplayQolMath.ToolCandidate[] candidates = new GameplayQolMath.ToolCandidate[9];
        for (int i = 0; i < 9; i++) {
            ItemStack stack = inv.getItem(i);
            candidates[i] = new GameplayQolMath.ToolCandidate(
                    isEffectiveTool(stack, state),
                    isDurabilitySafe(stack));
        }

        int chosenSlot = STATE.chooseToolSlot(currentSlot, candidates);
        if (chosenSlot != currentSlot && chosenSlot >= 0 && chosenSlot < 9) {
            inv.setSelectedSlot(chosenSlot);
            syncSelectedSlotWithServer(mc, chosenSlot);
            HudHotbarWheelManager.observeExternalSlotChange(chosenSlot);
        }
    }

    private static boolean isEffectiveTool(ItemStack stack, BlockState state) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (state.requiresCorrectToolForDrops()) {
            return stack.isCorrectToolForDrops(state);
        }
        // Excludes Sword's generic 1.5f plant multiplier while including all real tools (>= 2.0f) & cobweb/bamboo
        return stack.isCorrectToolForDrops(state) || stack.getDestroySpeed(state) > 1.5f;
    }

    private static boolean isDurabilitySafe(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.isDamageableItem()) {
            return true;
        }
        int remaining = stack.getMaxDamage() - stack.getDamageValue();
        if (stack.isEnchanted()) {
            return remaining > ENCHANTED_SAFE_DURABILITY_THRESHOLD;
        }
        return remaining > 0;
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
}
