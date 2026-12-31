package com.zuretz.controllerqol;

import dev.isxander.controlify.api.action.Action;
import dev.isxander.controlify.api.action.ActionAccessor;
import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.gui.keyboard.InputTarget;
import dev.isxander.controlify.api.screenop.ScreenBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.api.screenop.SnapPoint;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.gui.keyboard.KeyWidget;
import dev.isxander.controlify.impl.gui.keyboard.KeyboardWidget;
import dev.isxander.controlify.impl.utils.HoldRepeatHelper;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.Identifier;

/**
 * High-priority (150) ScreenBehaviour for all Controlify on-screen keyboard screens
 * ({@link dev.isxander.controlify.impl.gui.keyboard.KeyboardOverlayScreen}, {@link ChatScreen},
 * and {@link net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen}).
 *
 * Fixes two Controlify 4.1.0 bugs that broke virtual keyboard shortcuts (Y Space/Paste, LS Shift,
 * X Backspace with hold-repeat, Start Done, LB/RB cursor movement):
 * 1) Whenever Virtual Mouse is enabled on a keyboard screen (e.g. ChatScreen in virtual_mouse_screens,
 *    or toggling View/Select on KeyboardOverlayScreen to point-and-click keys), Controlify disables
 *    FocusedElementBehaviour AND deactivates BuiltinActionLayers.REGULAR_SCREEN, completely breaking
 *    GUI_ABSTRACT_ACTION_1 (X), GUI_ABSTRACT_ACTION_2 (Y), GUI_ABSTRACT_ACTION_3 (LS), GUI_DONE (Start),
 *    and LB/RB cursor movement (and causing X to emit bogus VMOUSE_RCLICK clicks on hovered keys).
 * 2) Whenever Virtual Mouse is disabled, stray mouse movement or clicking ChatScreen's EditBox could
 *    clear/steal Screen focus away from KeyboardWidget, dropping KeyboardWidget from focusPath().
 */
final class KeyboardScreenQolBehaviour implements ScreenBehaviour {
    private static final Field SHORTCUT_PRESSED_FIELD = findField(KeyWidget.class, "shortcutPressed");
    private static final Field SHORTCUT_REPEAT_FIELD = findField(KeyWidget.class, "shortcutRepeatHelper");
    private static final Method ON_PRESS_METHOD = findMethod(KeyWidget.class, "onPress");
    private static final Method SUPPORTS_ACTION_METHOD = findMethod(KeyWidget.class, "supportsAction");

    private final ScreenContext<? extends Screen> context;
    private final Screen screen;
    private final HoldRepeatHelper forwardCursorRepeat = new HoldRepeatHelper(10, 2);
    private final HoldRepeatHelper backwardCursorRepeat = new HoldRepeatHelper(10, 2);
    private int pillX;
    private int pillY;
    private int pillW;
    private int pillH;
    private int gearX;
    private int gearW;
    private long copiedToastUntilNanos;

    KeyboardScreenQolBehaviour(ScreenContext<? extends Screen> context) {
        this.context = context;
        this.screen = context.screen();
    }

    private static Field findField(Class<?> owner, String name) {
        try {
            Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException e) {
            ControllerQolEntrypoint.LOGGER.warn("Could not reflect {}.{}", owner.getName(), name, e);
            return null;
        }
    }

    private static Method findMethod(Class<?> owner, String name, Class<?>... params) {
        try {
            Method m = owner.getDeclaredMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException e) {
            ControllerQolEntrypoint.LOGGER.warn("Could not reflect {}.{}()", owner.getName(), name, e);
            return null;
        }
    }

    @Override
    public void onScreenActiveChanged(boolean active) {
        if (!active) {
            forwardCursorRepeat.reset();
            backwardCursorRepeat.reset();
            KeyboardWidget kb = findVisibleKeyboard();
            if (kb != null) {
                clearShortcutVisualState(kb);
            }
        }
    }

    @Override
    public void handleNavigation(Controller controller, Runnable next) {
        KeyboardWidget keyboard = findVisibleKeyboard();
        if (keyboard == null) {
            forwardCursorRepeat.reset();
            backwardCursorRepeat.reset();
            next.run();
            return;
        }

        if (!context.isVirtualMouseEnabled()) {
            forwardCursorRepeat.reset();
            backwardCursorRepeat.reset();
            ensureKeyboardFocused(keyboard);
            next.run();
            return;
        }

        handleVirtualMouseCursorNavigation(keyboard, controller);
        next.run();
    }

    @Override
    public void handleInteraction(Controller controller, Runnable next) {
        KeyboardWidget keyboard = findVisibleKeyboard();
        if (keyboard == null) {
            next.run();
            return;
        }

        if (!context.isVirtualMouseEnabled()) {
            ensureKeyboardFocused(keyboard);
            next.run();
            return;
        }

        if (isGearHovered() && consumePulses(ControlifyActions.VMOUSE_LCLICK, controller)) {
            openMobileConfigScreen();
            context.playClickSound();
            return;
        }

        if (isBannerHovered() && consumePulses(ControlifyActions.VMOUSE_LCLICK, controller)) {
            onMobileBannerClicked();
            context.playClickSound();
            return;
        }

        dispatchVirtualMouseShortcuts(keyboard, controller);
        if (MinecraftUtil.getScreen() != screen) {
            return;
        }
        next.run();
    }

    @Override
    public void collectSnapPoints(Consumer<SnapPoint> consumer, Runnable next) {
        if (pillW > 0 && pillH > 0 && findVisibleKeyboard() != null) {
            consumer.accept(new SnapPoint(pillX + pillW / 2, pillY + pillH / 2, 10));
            if (gearW > 0) {
                consumer.accept(new SnapPoint(gearX + gearW / 2, pillY + pillH / 2, 10));
            }
        }
        next.run();
    }

    @Override
    public void extractRenderState(
            GuiGraphicsExtractor graphics, float partialTick, Controller controller, Runnable next) {
        next.run();
        if (MinecraftUtil.getScreen() != screen || findVisibleKeyboard() == null) {
            pillW = 0;
            pillH = 0;
            gearW = 0;
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.font == null) {
            return;
        }
        String label = System.nanoTime() < copiedToastUntilNanos
                ? "📱 已复制手机输入网址到剪贴板！"
                : MobileWebInputServer.buildBannerText();
        int textW = mc.font.width(label);
        pillX = 6;
        pillY = 6;
        pillW = textW + 10;
        pillH = mc.font.lineHeight + 6;

        boolean hovered = context.isVirtualMouseEnabled() && isBannerHovered();
        int bg = hovered ? 0xE02C3E24 : 0xCC101016;
        int border = MobileWebInputServer.isEnabled()
                ? (hovered ? 0xFFFFFF55 : 0xFF55FF55)
                : (hovered ? 0xFFFFFF55 : 0xFF777784);
        int textColor = MobileWebInputServer.isEnabled() ? 0xFFFFFF55 : 0xFFCCCCCC;

        graphics.fill(pillX, pillY, pillX + pillW, pillY + pillH, bg);
        graphics.outline(pillX, pillY, pillW, pillH, border);
        graphics.text(mc.font, label, pillX + 5, pillY + 3, textColor, true);

        String gearLabel = "⚙ 设置";
        gearX = pillX + pillW + 4;
        gearW = mc.font.width(gearLabel) + 10;
        boolean gearHovered = context.isVirtualMouseEnabled() && isGearHovered();
        int gearBg = gearHovered ? 0xE02C3E24 : 0xCC101016;
        int gearBorder = gearHovered ? 0xFFFFFF55 : 0xFF777784;
        int gearText = gearHovered ? 0xFFFFFF55 : 0xFFDDDDDD;
        graphics.fill(gearX, pillY, gearX + gearW, pillY + pillH, gearBg);
        graphics.outline(gearX, pillY, gearW, pillH, gearBorder);
        graphics.text(mc.font, gearLabel, gearX + 5, pillY + 3, gearText, true);
    }

    private boolean isGearHovered() {
        if (gearW <= 0 || pillH <= 0) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.mouseHandler == null || mc.getWindow() == null) {
            return false;
        }
        double mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double my = mc.mouseHandler.getScaledYPos(mc.getWindow());
        return mx >= gearX && mx < gearX + gearW && my >= pillY && my < pillY + pillH;
    }

    private void openMobileConfigScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.gui != null) {
            mc.gui.setScreen(new ControllerQolConfigScreen(screen));
        }
    }

    private boolean isBannerHovered() {
        if (pillW <= 0 || pillH <= 0) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.mouseHandler == null || mc.getWindow() == null) {
            return false;
        }
        double mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double my = mc.mouseHandler.getScaledYPos(mc.getWindow());
        return mx >= pillX && mx < pillX + pillW && my >= pillY && my < pillY + pillH;
    }

    private void onMobileBannerClicked() {
        if (!MobileWebInputServer.isEnabled()) {
            MobileWebInputServer.enableAndStart();
        } else {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.keyboardHandler != null) {
                mc.keyboardHandler.setClipboard(MobileWebInputServer.buildPrimaryPairingUrl());
                copiedToastUntilNanos = System.nanoTime() + 2_000_000_000L;
            }
        }
    }

    private void ensureKeyboardFocused(KeyboardWidget keyboard) {
        if (keyboard.getFocused() == null) {
            for (KeyWidget kw : keyboard.children()) {
                if (kw.isVisible() && kw.active) {
                    keyboard.setFocused(kw);
                    break;
                }
            }
        }
        GuiEventListener prev = screen.getFocused();
        if (prev != keyboard) {
            screen.setFocused(keyboard);
            // Match ChatScreenMixin.modifyInitialFocus: keep ChatScreen's EditBox visually focused for blinking caret.
            if (screen instanceof ChatScreen && prev instanceof EditBox chatInput) {
                chatInput.setFocused(true);
            }
        }
    }

    private void handleVirtualMouseCursorNavigation(KeyboardWidget keyboard, Controller controller) {
        InputTarget target = keyboard.getInputTarget();
        boolean supportsCursor = target != null && target.supportsCursorMovement();

        boolean forwardHeld = supportsCursor
                && (isLatched(ControlifyActions.GUI_NEXT_TAB, controller)
                        || isLatched(ControlifyActions.VMOUSE_PAGE_NEXT, controller));
        boolean backwardHeld = supportsCursor
                && (isLatched(ControlifyActions.GUI_PREV_TAB, controller)
                        || isLatched(ControlifyActions.VMOUSE_PAGE_PREV, controller));

        boolean stepForward = forwardCursorRepeat.shouldAction(forwardHeld);
        boolean stepBackward = backwardCursorRepeat.shouldAction(backwardHeld);

        if (supportsCursor) {
            consumePulses(ControlifyActions.GUI_NEXT_TAB, controller);
            consumePulses(ControlifyActions.VMOUSE_PAGE_NEXT, controller);
            consumePulses(ControlifyActions.GUI_PREV_TAB, controller);
            consumePulses(ControlifyActions.VMOUSE_PAGE_PREV, controller);

            boolean moved = false;
            if (stepForward) {
                moved = target.moveCursor(1);
            } else if (stepBackward) {
                moved = target.moveCursor(-1);
            }
            if (moved) {
                context.playFocusChangeSound();
            }
        }
    }

    private void dispatchVirtualMouseShortcuts(KeyboardWidget keyboard, Controller controller) {
        List<KeyWidget> snapshot = List.copyOf(keyboard.children());
        for (KeyWidget keyWidget : snapshot) {
            Optional<ActionAccessor> optShortcut = keyWidget.getKey().shortcutBinding();
            if (optShortcut.isEmpty()) {
                continue;
            }
            ActionAccessor primary = optShortcut.get();
            ActionAccessor vmouseMirror = resolveVirtualMouseMirror(primary);
            boolean supported = isKeyActionSupported(keyWidget);

            boolean held = supported
                    && (isLatched(primary, controller)
                            || (vmouseMirror != null && isLatched(vmouseMirror, controller)));
            // Always consume pulses on the virtual-mouse mirror (e.g. X -> VMOUSE_RCLICK) before CursorClickBehaviour
            // runs at priority -100 so pressing X never triggers a right-click on a hovered letter key!
            boolean pulsed = consumePulses(primary, controller);
            if (vmouseMirror != null) {
                pulsed |= consumePulses(vmouseMirror, controller);
            }

            setShortcutPressed(keyWidget, held);
            boolean repeated = shouldRepeatShortcut(keyWidget, held);
            if (supported && (pulsed || repeated)) {
                invokeKeyOnPress(keyWidget);
                if (MinecraftUtil.getScreen() != screen) {
                    return;
                }
            }
        }
    }

    static ActionAccessor resolveVirtualMouseMirror(ActionAccessor shortcut) {
        if (shortcut == null) {
            return null;
        }
        Identifier id = shortcut.actionId();
        if (id.equals(ControlifyActions.GUI_ABSTRACT_ACTION_1.actionId())) {
            return ControlifyActions.VMOUSE_RCLICK; // X (West): Backspace
        }
        if (id.equals(ControlifyActions.GUI_ABSTRACT_ACTION_2.actionId())) {
            return ControlifyActions.VMOUSE_SHIFT_CLICK; // Y (North): Space / Paste
        }
        if (id.equals(ControlifyActions.GUI_ABSTRACT_ACTION_3.actionId())) {
            return ControlifyActions.VMOUSE_SHIFT; // LS (Left Stick): Shift
        }
        return null; // GUI_DONE (Start) is already on ANY_SCREEN
    }

    private static boolean isLatched(ActionAccessor accessor, Controller controller) {
        if (accessor == null || controller == null) {
            return false;
        }
        Action action = accessor.onOrNull(controller);
        return action != null && action.latch().isLatchActive();
    }

    private static boolean consumePulses(ActionAccessor accessor, Controller controller) {
        if (accessor == null || controller == null) {
            return false;
        }
        Action action = accessor.onOrNull(controller);
        return action != null && action.pulse().consumeAllPulses();
    }

    private static boolean isKeyActionSupported(KeyWidget keyWidget) {
        if (!keyWidget.isVisible()) {
            return false;
        }
        if (SUPPORTS_ACTION_METHOD != null) {
            try {
                return Boolean.TRUE.equals(SUPPORTS_ACTION_METHOD.invoke(keyWidget));
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return keyWidget.active;
    }

    private static void setShortcutPressed(KeyWidget keyWidget, boolean pressed) {
        if (SHORTCUT_PRESSED_FIELD != null) {
            try {
                SHORTCUT_PRESSED_FIELD.setBoolean(keyWidget, pressed);
            } catch (ReflectiveOperationException ignored) {
            }
        }
    }

    private static boolean shouldRepeatShortcut(KeyWidget keyWidget, boolean held) {
        if (SHORTCUT_REPEAT_FIELD != null) {
            try {
                Object helper = SHORTCUT_REPEAT_FIELD.get(keyWidget);
                if (helper instanceof HoldRepeatHelper repeatHelper) {
                    return repeatHelper.shouldAction(held);
                }
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return false;
    }

    private static void invokeKeyOnPress(KeyWidget keyWidget) {
        if (ON_PRESS_METHOD != null) {
            try {
                ON_PRESS_METHOD.invoke(keyWidget);
            } catch (ReflectiveOperationException e) {
                ControllerQolEntrypoint.LOGGER.warn("Failed to invoke KeyWidget.onPress()", e);
            }
        }
    }

    private static void clearShortcutVisualState(KeyboardWidget keyboard) {
        for (KeyWidget kw : keyboard.children()) {
            setShortcutPressed(kw, false);
            shouldRepeatShortcut(kw, false);
        }
    }

    private KeyboardWidget findVisibleKeyboard() {
        Set<GuiEventListener> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<GuiEventListener> queue = new ArrayDeque<>(screen.children());
        while (!queue.isEmpty()) {
            GuiEventListener elem = queue.removeFirst();
            if (!seen.add(elem)) {
                continue;
            }
            if (elem instanceof KeyboardWidget kb && kb.isVisible() && kb.active) {
                return kb;
            }
            if (elem instanceof ContainerEventHandler container) {
                queue.addAll(container.children());
            }
        }
        return null;
    }
}
