package com.zuretz.controllerqol;

import dev.isxander.controlify.api.ControlifyApi;
import dev.isxander.controlify.api.action.Action;
import dev.isxander.controlify.api.action.ActionAccessor;
import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.gui.font.ActionGlyphs;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.controller.ControllerImpl;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import java.lang.reflect.Field;
import java.util.Optional;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * In-game controller bridge for Litematica, Syncmatica, and MiniHUD:
 * 1) Bridges controller LT/RT triggers to Litematica's Easy Place (which normally checks raw GLFW
 *    MOUSE_RIGHT via MaLiLib and therefore ignores Controlify gamepad triggers) and Stick Tool corners.
 * 2) Dispatches all technical-mod Controlify actions (Tech Quick Menu, Main Menu, Syncmatica list,
 *    Schematic Render toggle, Easy Place toggle, Layer +/-1, MiniHUD toggle).
 * 3) Displays a compact, unobtrusive Controlify HUD status pill ONLY while Easy Place or Stick Tool
 *    is actively engaged in controller mode (zero clutter in normal survival or KB+M mode).
 */
final class LitematicaControllerBridge {
    private static final int PILL_BG = 0xA810141C;
    private static final int PILL_BORDER_EASY = 0xFF55E080;
    private static final int PILL_BORDER_EASY_WARN = 0xFFE8B84B;
    private static final int PILL_BORDER_TOOL = 0xFF55C8FF;
    private static final TechControllerLogic.TriggerBridgeState TRIGGER_GATE =
            new TechControllerLogic.TriggerBridgeState();
    private static volatile Field keyMappingClickCountField;
    private static volatile boolean keyMappingClickCountResolved;
    private static boolean autoEnabledServuxSyncThisWorld;

    private LitematicaControllerBridge() {
    }

    /**
     * Runs at START_CLIENT_TICK (before vanilla Minecraft.handleKeybinds() consumes keyUse/keyAttack)
     * so Easy Place / Stick Tool actions cleanly preempt duplicate vanilla clicks.
     */
    static void onClientTickStart(Minecraft mc) {
        if (mc == null || mc.player == null || mc.level == null || !TechModBridge.hasLitematica()) {
            TRIGGER_GATE.resetClean();
            autoEnabledServuxSyncThisWorld = false;
            return;
        }
        ControlifyApi api = ControlifyApi.get();
        if (!api.currentInputMode().isController()) {
            TRIGGER_GATE.resetClean();
            return;
        }
        Optional<? extends Controller> opt = api.getCurrentController();
        if (opt.isEmpty()) {
            TRIGGER_GATE.resetClean();
            return;
        }
        Controller controller = opt.get();
        boolean inWorldNoScreen = MinecraftUtil.getScreen() == null && !HudHotbarWheelManager.isWheelOpen();
        boolean useHeld = isActionActive(ControlifyActions.USE, controller);
        boolean usePendingClick = getPendingClickCount(mc.options.keyUse) > 0;
        boolean useKeyDown = mc.options.keyUse.isDown();
        boolean attackHeld = isActionActive(ControlifyActions.ATTACK, controller);
        boolean attackPendingClick = getPendingClickCount(mc.options.keyAttack) > 0;
        boolean attackKeyDown = mc.options.keyAttack.isDown();
        boolean pickHeld = isActionActive(ControlifyActions.PICK_BLOCK, controller);
        boolean pickPendingClick = getPendingClickCount(mc.options.keyPickItem) > 0;
        boolean pickKeyDown = mc.options.keyPickItem.isDown();

        boolean holdingTool = inWorldNoScreen && TechModBridge.isHoldingLitematicaTool(mc);
        boolean easyPlaceActive = inWorldNoScreen && !holdingTool
                && TechModBridge.isEasyPlaceEnabled()
                && !TechModBridge.isRebuildToolMode();
        if (easyPlaceActive && !autoEnabledServuxSyncThisWorld && !mc.isLocalServer()) {
            autoEnabledServuxSyncThisWorld = true;
            TechModBridge.ensureServuxEntityDataSyncEnabled(mc);
        }
        // Never interrupt active vanilla item usage (eating food, drinking potion, raising shield)
        boolean easyPlaceMode = easyPlaceActive
                && (!mc.player.isUsingItem() || TRIGGER_GATE.shouldSuppressVanillaUse());
        boolean easyHoldAllowed = easyPlaceMode && TechModBridge.isEasyPlaceHoldEnabled();

        if (!holdingTool && !easyPlaceMode) {
            TRIGGER_GATE.update(
                    inWorldNoScreen,
                    useHeld, usePendingClick, useKeyDown,
                    attackHeld, attackPendingClick, attackKeyDown,
                    pickHeld, pickPendingClick, pickKeyDown,
                    false);
            return;
        }

        TechControllerLogic.TriggerBridgeState.TickDecision decision = TRIGGER_GATE.update(
                inWorldNoScreen,
                useHeld, usePendingClick, useKeyDown,
                attackHeld, attackPendingClick, attackKeyDown,
                pickHeld, pickPendingClick, pickKeyDown,
                easyHoldAllowed);

        if (holdingTool) {
            if (decision.fireAttackPress()) {
                if (TechModBridge.triggerLitematicaHotkey("TOOL_PLACE_CORNER_1")) {
                    TRIGGER_GATE.markAttackIntercepted();
                }
            }
            if (decision.fireUsePress()) {
                if (TechModBridge.triggerLitematicaHotkey("TOOL_PLACE_CORNER_2")) {
                    TRIGGER_GATE.markUseIntercepted();
                }
            }
            if (decision.firePickPress()) {
                if (TechModBridge.triggerLitematicaHotkey("TOOL_SELECT_ELEMENTS")) {
                    TRIGGER_GATE.markPickIntercepted();
                }
            }
            if (TRIGGER_GATE.shouldSuppressVanillaAttack()) {
                drainKeyMapping(mc.options.keyAttack);
            }
            if (TRIGGER_GATE.shouldSuppressVanillaUse()) {
                drainKeyMapping(mc.options.keyUse);
            }
            if (TRIGGER_GATE.shouldSuppressVanillaPick()) {
                drainKeyMapping(mc.options.keyPickItem);
            }
            return;
        }

        if (easyPlaceMode && (decision.fireUsePress() || decision.fireEasyPlaceHold())) {
            if (TechModBridge.triggerEasyPlace(mc, decision.fireUsePress())) {
                TRIGGER_GATE.markUseIntercepted();
            }
        }
        if (TRIGGER_GATE.shouldSuppressVanillaUse()) {
            drainKeyMapping(mc.options.keyUse);
        }
    }

    /**
     * Runs at END_CLIENT_TICK to handle technical-mod Controlify actions (from Radial Menu or custom binds).
     */
    static void onClientTickEnd(Minecraft mc) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        ControlifyApi api = ControlifyApi.get();
        if (!api.currentInputMode().isController()) {
            return;
        }
        Optional<? extends Controller> opt = api.getCurrentController();
        if (opt.isEmpty()) {
            return;
        }
        Controller controller = opt.get();
        if (HudHotbarWheelManager.isWheelOpen()) {
            drainTechActionPulses(controller);
            return;
        }
        if (MinecraftUtil.getScreen() != null) {
            // Preserve pulses fired by Controlify's RadialMenuScreen right as it closes!
            if (!(MinecraftUtil.getScreen() instanceof dev.isxander.controlify.impl.gui.screen.RadialMenuScreen)) {
                drainTechActionPulses(controller);
            }
            return;
        }

        if (consumePulse(ControllerQolActions.TECH_QUICK_MENU, controller)) {
            if (mc.gui != null) {
                mc.gui.setScreen(new TechQuickMenuScreen());
            }
            return;
        }
        if (consumePulse(ControllerQolActions.LITEMATICA_MAIN_MENU, controller)) {
            TechModBridge.openLitematicaMainMenu();
            return;
        }
        if (consumePulse(ControllerQolActions.SYNCMATICA_SHARED_LIST, controller)) {
            TechModBridge.openSyncmaticaServerPlacements();
            return;
        }
        if (consumePulse(ControllerQolActions.LITEMATICA_TOGGLE_RENDER, controller)) {
            TechModBridge.toggleLitematicaRendering();
            return;
        }
        if (consumePulse(ControllerQolActions.LITEMATICA_TOGGLE_EASY_PLACE, controller)) {
            TechModBridge.toggleEasyPlace();
            return;
        }
        if (consumePulse(ControllerQolActions.LITEMATICA_LAYER_UP, controller)) {
            TechModBridge.moveLayer(1);
            return;
        }
        if (consumePulse(ControllerQolActions.LITEMATICA_LAYER_DOWN, controller)) {
            TechModBridge.moveLayer(-1);
            return;
        }
        if (consumePulse(ControllerQolActions.MINIHUD_TOGGLE, controller)) {
            TechModBridge.toggleMiniHudMain();
        }
    }

    /**
     * Renders a compact, controller-only HUD badge when Litematica Easy Place or Stick Tool is active.
     */
    static void extractHudRenderState(GuiGraphicsExtractor graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || MinecraftUtil.getScreen() != null
                || mc.gui.hud.isHidden() || HudHotbarWheelManager.isWheelOpen()
                || !TechModBridge.hasLitematica()) {
            return;
        }
        ControlifyApi api = ControlifyApi.get();
        if (!api.currentInputMode().isController()) {
            return;
        }
        Optional<? extends Controller> opt = api.getCurrentController();
        if (opt.isEmpty()) {
            return;
        }
        Controller controller = opt.get();
        if (controller instanceof ControllerImpl impl && !impl.settings().generic.guide.showIngameGuide) {
            return;
        }

        boolean holdingTool = TechModBridge.isHoldingLitematicaTool(mc);
        boolean easyPlace = !holdingTool && TechModBridge.isEasyPlaceEnabled() && !TechModBridge.isRebuildToolMode();
        if (!holdingTool && !easyPlace) {
            return;
        }

        Font font = mc.font;
        MutableComponent text;
        int borderColor;
        if (holdingTool) {
            borderColor = PILL_BORDER_TOOL;
            text = Component.empty()
                    .append(ActionGlyphs.action(ControlifyActions.ATTACK))
                    .append(Component.literal(" 选点1  "))
                    .append(ActionGlyphs.action(ControlifyActions.USE))
                    .append(Component.literal(" 选点2  §b[木棍:" + TechModBridge.getToolModeDisplayName() + "]"));
        } else {
            String proto = TechModBridge.getEffectiveEasyPlaceProtocolShortLabel();
            boolean warnProtocol = !mc.isLocalServer() && "V2".equals(proto);
            borderColor = warnProtocol ? PILL_BORDER_EASY_WARN : PILL_BORDER_EASY;
            String colorCode = warnProtocol ? "§e" : "§a";
            text = Component.empty()
                    .append(ActionGlyphs.action(ControlifyActions.USE))
                    .append(Component.literal(" " + colorCode + "轻松放置 (" + proto + ") §7· " + TechModBridge.getLayerSummary()));
        }

        int tw = font.width(text);
        int padX = 5;
        int padY = 3;
        int boxW = tw + padX * 2;
        int boxH = font.lineHeight + padY * 2;
        int x = graphics.guiWidth() - boxW - 8;
        int y = Math.max(8, graphics.guiHeight() - boxH - 26);

        graphics.fill(x, y, x + boxW, y + boxH, PILL_BG);
        graphics.outline(x, y, boxW, boxH, borderColor);
        graphics.text(font, text, x + padX, y + padY, 0xFFFFFFFF, true);
    }

    private static void drainTechActionPulses(Controller controller) {
        consumePulse(ControllerQolActions.TECH_QUICK_MENU, controller);
        consumePulse(ControllerQolActions.LITEMATICA_MAIN_MENU, controller);
        consumePulse(ControllerQolActions.SYNCMATICA_SHARED_LIST, controller);
        consumePulse(ControllerQolActions.LITEMATICA_TOGGLE_RENDER, controller);
        consumePulse(ControllerQolActions.LITEMATICA_TOGGLE_EASY_PLACE, controller);
        consumePulse(ControllerQolActions.LITEMATICA_LAYER_UP, controller);
        consumePulse(ControllerQolActions.LITEMATICA_LAYER_DOWN, controller);
        consumePulse(ControllerQolActions.MINIHUD_TOGGLE, controller);
    }

    private static boolean isActionActive(ActionAccessor accessor, Controller controller) {
        if (accessor == null || controller == null) {
            return false;
        }
        Action action = accessor.onOrNull(controller);
        return action != null && (action.latch().isLatchActive() || action.continuous().getContinuous() > 0.5f);
    }

    private static boolean consumePulse(ActionAccessor accessor, Controller controller) {
        if (accessor == null || controller == null) {
            return false;
        }
        Action action = accessor.onOrNull(controller);
        return action != null && action.pulse().consumeAllPulses();
    }

    private static int getPendingClickCount(KeyMapping mapping) {
        if (mapping == null) {
            return 0;
        }
        Field f = resolveKeyMappingClickCountField();
        if (f == null) {
            return 0;
        }
        try {
            return f.getInt(mapping);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static Field resolveKeyMappingClickCountField() {
        if (!keyMappingClickCountResolved) {
            keyMappingClickCountResolved = true;
            try {
                Field f = KeyMapping.class.getDeclaredField("clickCount");
                f.setAccessible(true);
                keyMappingClickCountField = f;
            } catch (Throwable ignored) {
                keyMappingClickCountField = null;
            }
        }
        return keyMappingClickCountField;
    }

    private static void drainKeyMapping(KeyMapping mapping) {
        if (mapping == null) {
            return;
        }
        while (mapping.consumeClick()) {
            // Drain pending vanilla click so Easy Place / Stick Tool does not double-fire vanilla block use/attack
        }
        mapping.setDown(false);
    }
}
