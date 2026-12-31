package com.zuretz.controllerqol;

import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.screenop.ScreenBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.api.screenop.SnapPoint;
import dev.isxander.controlify.api.screenop.VirtualMouseMode;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import java.lang.reflect.Field;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.input.MouseButtonInfo;
import xaero.common.gui.GuiAddWaypoint;
import xaero.lib.client.gui.widget.dropdown.DropDownWidget;

final class XaeroAddWaypointBehaviour implements ScreenBehaviour {
    private static final int DROPDOWN_SNAP_RANGE = 5;
    private static final Field NAME_FIELD = findField(GuiAddWaypoint.class, "nameTextField");
    private static final Field CONFIRM_BTN_FIELD = findField(GuiAddWaypoint.class, "confirmButton");

    private final ScreenContext<? extends GuiAddWaypoint> context;
    private final GuiAddWaypoint screen;

    XaeroAddWaypointBehaviour(ScreenContext<? extends GuiAddWaypoint> context) {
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

    @Override
    public void onScreenActiveChanged(boolean active) {
        if (active) {
            context.virtualMouse().setMode(VirtualMouseMode.ENABLED);
        }
    }

    @Override
    public void onWidgetRebuild(Runnable next) {
        next.run();
        EditBox nameBox = getNameBox();
        if (nameBox != null && nameBox.isVisible() && nameBox.isActive() && findFocusedEditBox() == null) {
            screen.setFocused(nameBox);
            nameBox.setFocused(true);
        }
        Button confirm = getConfirmButton();
        if (confirm != null) {
            GuideOverlayHelper.attachTextButtonGuide(context, confirm, ControlifyActions.GUI_DONE, AbstractWidget::isActive);
        }
    }

    @Override
    public void collectSnapPoints(Consumer<SnapPoint> consumer, Runnable next) {
        DropDownWidget openDD = findOpenDropdown();
        if (openDD != null) {
            int count = openDD.size();
            int cx = openDD.getXWithOffset() + Math.max(20, openDD.getWidth() / 2);
            int baseY = openDD.getRenderYWithOffset();
            int lineH = DropDownWidget.LINE_HEIGHT;
            for (int i = 0; i < count; i++) {
                consumer.accept(new SnapPoint(cx, baseY + i * lineH + lineH / 2, DROPDOWN_SNAP_RANGE));
            }
            return;
        }
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractWidget w && w.isVisible() && w.getWidth() > 0 && w.getHeight() > 0) {
                int cx = w.getX() + w.getWidth() / 2;
                int cy = w.getY() + w.getHeight() / 2;
                int range = Math.max(8, Math.min(18, Math.min(w.getWidth(), w.getHeight()) / 2));
                consumer.accept(new SnapPoint(cx, cy, range));
            }
        }
        next.run();
    }

    @Override
    public void handleInteraction(Controller controller, Runnable next) {
        if (!context.isVirtualMouseEnabled()) {
            next.run();
            return;
        }

        DropDownWidget openDD = findOpenDropdown();
        if (openDD != null) {
            if (ControlifyActions.GUI_BACK.on(controller).pulse().consumeAllPulses()) {
                openDD.setClosed(true);
                context.playClickSound();
                return;
            }
            ControlifyActions.GUI_DONE.on(controller).pulse().consumeAllPulses();
            context.virtualMouse().emulateClicks(controller);
            return;
        }

        Button confirm = getConfirmButton();
        if (confirm != null
                && confirm.isVisible()
                && confirm.isActive()
                && ControlifyActions.GUI_DONE.on(controller).pulse().consumeAllPulses()) {
            confirm.onPress(new MouseButtonInfo(1, 0));
            context.playClickSound();
            context.playNavigationHaptic(controller);
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        double mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double my = mc.mouseHandler.getScaledYPos(mc.getWindow());
        EditBox keyboardTarget = resolveKeyboardTargetOnLeftClick(mx, my);
        if (keyboardTarget != null && ControlifyActions.VMOUSE_LCLICK.on(controller).pulse().consumeAllPulses()) {
            screen.setFocused(keyboardTarget);
            keyboardTarget.setFocused(true);
            context.tryOpenKeyboard(controller, keyboardTarget);
            context.playClickSound();
            return;
        }

        next.run();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, float partialTick, Controller controller, Runnable next) {
        next.run();
        if (MinecraftUtil.getScreen() != screen || !GuideOverlayHelper.shouldRenderGuides(context, controller)) {
            return;
        }
        GuideOverlayHelper.drawCornerGuides(
                graphics,
                List.of(GuideOverlayHelper.GuideEntry.of(ControlifyActions.GUI_BACK, "取消")),
                List.of(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_LCLICK, "输入 / 选择")),
                8,
                8,
                6);
    }

    private EditBox resolveKeyboardTargetOnLeftClick(double mx, double my) {
        for (GuiEventListener child : screen.children()) {
            if (child instanceof EditBox eb && eb.isVisible() && eb.isActive() && isHovered(eb, mx, my)) {
                return eb;
            }
        }
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractWidget w && w.isVisible() && w.isActive() && isHovered(w, mx, my)) {
                return null;
            }
        }
        return findFocusedEditBox();
    }

    private EditBox findFocusedEditBox() {
        if (screen.getFocused() instanceof EditBox eb && eb.isVisible() && eb.isActive()) {
            return eb;
        }
        for (GuiEventListener child : screen.children()) {
            if (child instanceof EditBox eb && eb.isFocused() && eb.isVisible() && eb.isActive()) {
                return eb;
            }
        }
        return null;
    }

    private DropDownWidget findOpenDropdown() {
        for (GuiEventListener child : screen.children()) {
            if (child instanceof DropDownWidget dd && !dd.isClosed()) {
                return dd;
            }
        }
        return null;
    }

    private static boolean isHovered(AbstractWidget w, double mx, double my) {
        return mx >= w.getX() && mx < w.getX() + w.getWidth() && my >= w.getY() && my < w.getY() + w.getHeight();
    }

    private EditBox getNameBox() {
        if (NAME_FIELD == null) {
            return null;
        }
        try {
            return (EditBox) NAME_FIELD.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private Button getConfirmButton() {
        if (CONFIRM_BTN_FIELD == null) {
            return null;
        }
        try {
            return (Button) CONFIRM_BTN_FIELD.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
