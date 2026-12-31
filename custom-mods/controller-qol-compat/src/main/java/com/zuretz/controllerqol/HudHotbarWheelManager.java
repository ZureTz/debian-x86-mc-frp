package com.zuretz.controllerqol;

import dev.isxander.controlify.api.ControlifyApi;
import dev.isxander.controlify.api.action.Action;
import dev.isxander.controlify.api.action.ActionAccessor;
import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.gui.font.ActionGlyphs;
import dev.isxander.controlify.api.ingame.look.LookEvents;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.controller.ControllerImpl;
import dev.isxander.controlify.impl.feedback.BuiltinFeedback;
import dev.isxander.controlify.impl.feedback.FeedbackEventImpl;
import dev.isxander.controlify.impl.gui.screen.RadialMenuScreen;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import dev.isxander.controlify.impl.utils.render.GuiPipelines;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2fStack;

final class HudHotbarWheelManager {
    private static final Identifier LOOK_SCALER_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "hotbar_wheel_look_lock");

    private static final int PILL_BG = 0xB8000000;
    private static final int NUMBER_CHIP_BG = 0xA8000000;
    private static final int TEXT_WHITE = 0xFFFFFFFF;
    private static final int TEXT_GOLD = 0xFFFFD866;
    private static final int TEXT_MUTED = 0xFFB8C0CC;
    private static final int CURRENT_SLOT_BAR = 0xFF55E0FF;

    private static final HotbarWheelMath.WheelState STATE = new HotbarWheelMath.WheelState();

    private HudHotbarWheelManager() {
    }

    static void registerLookLock() {
        LookEvents.REGISTER.subscribeForever(registry -> registry.registerScaler(
                LOOK_SCALER_ID,
                controller -> (ctx, scales) -> {
                    float stickX = readRightStickX(ctx.controller());
                    float stickY = readRightStickY(ctx.controller());
                    if (STATE.shouldSuppressCamera(System.nanoTime(), stickX, stickY)) {
                        scales.rate(0.0, 0.0);
                        scales.direct(0.0, 0.0);
                    }
                }));
    }

    static boolean isWheelOpen() {
        return STATE.isWheelOpen();
    }

    static void observeExternalSlotChange(int slot) {
        STATE.onObservedSlot(slot);
    }

    static void onClientTick(Minecraft mc) {
        syncState(mc);
    }

    static void extractHudRenderState(GuiGraphicsExtractor graphics) {
        Minecraft mc = Minecraft.getInstance();
        syncState(mc);

        if (!STATE.isWheelOpen() || mc.player == null || MinecraftUtil.getScreen() != null || mc.gui.hud.isHidden()) {
            return;
        }
        ControlifyApi api = ControlifyApi.get();
        if (!api.currentInputMode().isController()) {
            return;
        }
        Optional<? extends Controller> optController = api.getCurrentController();
        if (optController.isEmpty()) {
            return;
        }

        renderWheelOverlay(graphics, mc, mc.player, optController.get());
    }

    private static void syncState(Minecraft mc) {
        if (mc == null || mc.player == null || mc.level == null) {
            STATE.forceCancel();
            return;
        }
        ControlifyApi api = ControlifyApi.get();
        if (!api.currentInputMode().isController()) {
            STATE.forceCancel();
            return;
        }
        Optional<? extends Controller> optController = api.getCurrentController();
        if (optController.isEmpty()) {
            STATE.forceCancel();
            return;
        }
        Controller controller = optController.get();
        ActionAccessor wheelAction = ControllerQolActions.HOTBAR_WHEEL;
        ActionAccessor lastSlotAction = ControllerQolActions.LAST_HOTBAR_SLOT;
        if (wheelAction == null || lastSlotAction == null) {
            return;
        }

        LocalPlayer player = mc.player;
        if (MinecraftUtil.getScreen() != null || player.isSpectator()) {
            STATE.forceCancel();
            return;
        }

        Inventory inv = player.getInventory();
        int currentSlot = inv.getSelectedSlot();
        boolean holdDown = wheelAction.on(controller).latch().isLatchActive();
        boolean lastSlotPressed = lastSlotAction.on(controller).pulse().consumeAllPulses();
        float stickX = readRightStickX(controller);
        float stickY = readRightStickY(controller);

        Action prevSlotAction = ControlifyActions.PREV_SLOT.on(controller);
        boolean prevSlotExternallyBound = prevSlotAction != null && !prevSlotAction.bindings().isEmpty();

        HotbarWheelMath.TickResult result = STATE.update(
                holdDown,
                System.nanoTime(),
                currentSlot,
                stickX,
                stickY,
                STATE.isWheelOpen() && lastSlotPressed,
                prevSlotExternallyBound);

        if (result.justOpened() || result.sliceChanged()) {
            fireNavigationHaptic(controller);
        }

        switch (result.outcome()) {
            case EQUIP_SLOT -> {
                int target = result.targetSlot();
                if (target >= 0 && target < HotbarWheelMath.HOTBAR_SIZE) {
                    if (target != currentSlot) {
                        inv.setSelectedSlot(target);
                        STATE.onObservedSlot(target);
                        playSoftClick(mc, 1.35f, 0.24f);
                    }
                    fireNavigationHaptic(controller);
                }
            }
            case STEP_PREV -> {
                int target = result.targetSlot();
                if (target >= 0 && target < HotbarWheelMath.HOTBAR_SIZE) {
                    inv.setSelectedSlot(target);
                    STATE.onObservedSlot(target);
                }
            }
            case CANCELLED -> {
                playSoftClick(mc, 0.85f, 0.22f);
                fireNavigationHaptic(controller);
            }
            case NONE -> {
                if (lastSlotPressed && !STATE.isWheelOpen()) {
                    int prev = STATE.consumeLastSlotToggle(currentSlot);
                    if (prev >= 0 && prev != currentSlot) {
                        inv.setSelectedSlot(prev);
                        STATE.onObservedSlot(prev);
                        playSoftClick(mc, 1.18f, 0.22f);
                        fireNavigationHaptic(controller);
                    }
                }
            }
        }
    }

    private static void renderWheelOverlay(
            GuiGraphicsExtractor graphics, Minecraft mc, LocalPlayer player, Controller controller) {
        Font font = mc.font;
        Inventory inv = player.getInventory();
        int screenW = graphics.guiWidth();
        int screenH = graphics.guiHeight();
        int cx = screenW / 2;
        int cy = screenH / 2;
        int radius = Math.max(46, Math.min(64, Math.min(screenW, screenH) / 5));

        int selectedSlot = STATE.getSelectedSlot();
        int currentSlot = inv.getSelectedSlot();

        // 1. Draw all 9 hotbar slots around the ring using Controlify's native radial button sprite
        for (int i = 0; i < HotbarWheelMath.HOTBAR_SIZE; i++) {
            double angle = HotbarWheelMath.slotAngleRadians(i, HotbarWheelMath.HOTBAR_SIZE);
            int slotCx = cx + (int) Math.round(Math.cos(angle) * radius);
            int slotCy = cy + (int) Math.round(Math.sin(angle) * radius);
            boolean focused = (i == selectedSlot);
            boolean isCurrent = (i == currentSlot);

            float bgScale = focused ? 2.25f : 2.0f;
            float bgSize = 16.0f * bgScale;
            float bgLeft = slotCx - bgSize * 0.5f;
            float bgTop = slotCy - bgSize * 0.5f;

            Matrix3x2fStack pose = graphics.pose();
            pose.pushMatrix();
            pose.translate(bgLeft, bgTop);
            pose.scale(bgScale, bgScale);
            graphics.blit(
                    GuiPipelines.GUI_TEXTURED,
                    RadialMenuScreen.RadialButton.TEXTURE,
                    0,
                    0,
                    focused ? 16.0f : 0.0f,
                    0.0f,
                    16,
                    16,
                    32,
                    16);
            pose.popMatrix();

            // Subtle indicator on currently equipped slot when hovering another slot
            if (isCurrent && !focused) {
                graphics.fill(slotCx - 5, slotCy + 11, slotCx + 5, slotCy + 13, CURRENT_SLOT_BAR);
            }

            // Item icon + count/durability decorations at razor-sharp 1:1 pixel coordinates
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty()) {
                int itemX = slotCx - 8;
                int itemY = slotCy - 8;
                graphics.item(player, stack, itemX, itemY, i);
                graphics.itemDecorations(font, stack, itemX, itemY);
            }

            // Compact 1..9 slot number badge at top-left of each circle for fast muscle memory
            String num = Integer.toString(i + 1);
            int numW = font.width(num);
            int chipX = slotCx - 15;
            int chipY = slotCy - 15;
            graphics.fill(chipX - 1, chipY - 1, chipX + numW + 1, chipY + font.lineHeight - 1, NUMBER_CHIP_BG);
            graphics.text(font, num, chipX, chipY, focused ? TEXT_GOLD : TEXT_MUTED, false);
        }

        // 2. Center preview pill: hovered item display name + slot index
        ItemStack focusedStack = inv.getItem(selectedSlot);
        Component itemName = focusedStack.isEmpty()
                ? Component.translatable("controller_qol_compat.wheel.empty_slot", selectedSlot + 1)
                : focusedStack.getHoverName();
        Component subLine = (selectedSlot == currentSlot)
                ? Component.translatable("controller_qol_compat.wheel.slot_current", selectedSlot + 1)
                : Component.translatable("controller_qol_compat.wheel.slot_index", selectedSlot + 1);

        int nameW = font.width(itemName);
        int subW = font.width(subLine);
        int cardW = Math.max(nameW, subW) + 10;
        int cardH = font.lineHeight * 2 + 7;
        int cardX = cx - cardW / 2;
        int cardY = cy - cardH / 2;
        graphics.fill(cardX, cardY, cardX + cardW, cardY + cardH, PILL_BG);
        graphics.text(font, itemName, cx - nameW / 2, cardY + 3, TEXT_WHITE, true);
        graphics.text(font, subLine, cx - subW / 2, cardY + font.lineHeight + 5,
                selectedSlot == currentSlot ? CURRENT_SLOT_BAR : TEXT_MUTED, false);

        // 3. Controlify-style hint bar directly below the wheel (never overlaps bottom-left/right InGameButtonGuide!)
        boolean showGuide = true;
        if (controller instanceof ControllerImpl impl) {
            showGuide = impl.settings().generic.guide.showIngameGuide;
        }
        if (showGuide && ControllerQolActions.HOTBAR_WHEEL != null && ControllerQolActions.LAST_HOTBAR_SLOT != null) {
            Component hint = Component.empty()
                    .append(ActionGlyphs.action(ControllerQolActions.LAST_HOTBAR_SLOT))
                    .append(Component.literal(" "))
                    .append(Component.translatable("controller_qol_compat.wheel.cancel"))
                    .append(Component.literal("   "))
                    .append(Component.translatable("controller_qol_compat.wheel.release_equip",
                            ActionGlyphs.action(ControllerQolActions.HOTBAR_WHEEL)));
            int hintW = font.width(hint);
            int hintY = Math.min(screenH - font.lineHeight - 28, cy + radius + 24);
            int hintX = cx - hintW / 2;
            graphics.fill(hintX - 4, hintY - 2, hintX + hintW + 4, hintY + font.lineHeight + 2, PILL_BG);
            graphics.text(font, hint, hintX, hintY, TEXT_WHITE, true);
        }
    }

    private static float readRightStickX(Controller controller) {
        float right = ControlifyActions.LOOK_RIGHT.on(controller).continuous().getContinuous();
        float left = ControlifyActions.LOOK_LEFT.on(controller).continuous().getContinuous();
        return right - left;
    }

    private static float readRightStickY(Controller controller) {
        float down = ControlifyActions.LOOK_DOWN.on(controller).continuous().getContinuous();
        float up = ControlifyActions.LOOK_UP.on(controller).continuous().getContinuous();
        return down - up;
    }

    private static void fireNavigationHaptic(Controller controller) {
        if (controller instanceof ControllerImpl impl) {
            FeedbackEventImpl.fireOn(BuiltinFeedback.UI_NAVIGATE, impl, null);
        }
    }

    private static void playSoftClick(Minecraft mc, float pitch, float volume) {
        if (mc.getSoundManager() != null) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, pitch, volume));
        }
    }
}
