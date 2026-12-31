package com.zuretz.controllerqol;

import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.gui.ButtonGuidePredicate;
import dev.isxander.controlify.api.screenop.ScreenBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;

/**
 * Native Controlify ScreenBehaviour for {@link TechQuickMenuScreen}:
 * attaches inline button glyphs directly on LB/RB/X/Y/B buttons and handles instant shortcuts.
 */
final class TechQuickMenuBehaviour implements ScreenBehaviour {
    private final ScreenContext<? extends TechQuickMenuScreen> context;
    private final TechQuickMenuScreen screen;

    TechQuickMenuBehaviour(ScreenContext<? extends TechQuickMenuScreen> context) {
        this.context = context;
        this.screen = context.screen();
    }

    @Override
    public void onWidgetRebuild(Runnable next) {
        next.run();
        GuideOverlayHelper.attachTextButtonGuide(
                context, screen.toggleRenderBtn, ControlifyActions.GUI_ABSTRACT_ACTION_1, AbstractWidget::isActive);
        GuideOverlayHelper.attachTextButtonGuide(
                context, screen.toggleEasyPlaceBtn, ControlifyActions.GUI_ABSTRACT_ACTION_2, AbstractWidget::isActive);
        GuideOverlayHelper.attachTextButtonGuide(
                context, screen.layerDownBtn, ControlifyActions.GUI_PREV_TAB, AbstractWidget::isActive);
        GuideOverlayHelper.attachTextButtonGuide(
                context, screen.layerUpBtn, ControlifyActions.GUI_NEXT_TAB, AbstractWidget::isActive);
        GuideOverlayHelper.attachTextButtonGuide(
                context, screen.closeBtn, ControlifyActions.GUI_BACK, ButtonGuidePredicate.always());
    }

    @Override
    public void handleInteraction(Controller controller, Runnable next) {
        // LB / RB: shift Litematica render layer down / up immediately
        if (consumeEither(controller, ControlifyActions.GUI_PREV_TAB, ControlifyActions.VMOUSE_PAGE_PREV)) {
            if (TechModBridge.moveLayer(-1)) {
                screen.refreshDynamicLabels();
                context.playClickSound();
                context.playNavigationHaptic(controller);
            }
            return;
        }
        if (consumeEither(controller, ControlifyActions.GUI_NEXT_TAB, ControlifyActions.VMOUSE_PAGE_NEXT)) {
            if (TechModBridge.moveLayer(1)) {
                screen.refreshDynamicLabels();
                context.playClickSound();
                context.playNavigationHaptic(controller);
            }
            return;
        }

        // X: toggle schematic rendering
        if (consumeEither(controller, ControlifyActions.GUI_ABSTRACT_ACTION_1, ControlifyActions.VMOUSE_RCLICK)) {
            if (TechModBridge.hasLitematica()) {
                TechModBridge.toggleLitematicaRendering();
                screen.refreshDynamicLabels();
                context.playClickSound();
                context.playNavigationHaptic(controller);
            }
            return;
        }

        // Y: toggle Easy Place
        if (consumeEither(controller, ControlifyActions.GUI_ABSTRACT_ACTION_2, ControlifyActions.VMOUSE_SHIFT_CLICK)) {
            if (TechModBridge.hasLitematica()) {
                TechModBridge.toggleEasyPlace();
                screen.refreshDynamicLabels();
                context.playClickSound();
                context.playNavigationHaptic(controller);
            }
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
        List<GuideOverlayHelper.GuideEntry> leftGuides = List.of(
                GuideOverlayHelper.GuideEntry.ofTwo(ControlifyActions.GUI_PREV_TAB, ControlifyActions.GUI_NEXT_TAB, "层 -1 / +1")
        );
        List<GuideOverlayHelper.GuideEntry> rightGuides = List.of(
                GuideOverlayHelper.GuideEntry.of(ControlifyActions.GUI_ABSTRACT_ACTION_1, "投影开关"),
                GuideOverlayHelper.GuideEntry.of(ControlifyActions.GUI_ABSTRACT_ACTION_2, "轻松放置"),
                GuideOverlayHelper.GuideEntry.of(ControlifyActions.GUI_BACK, "关闭")
        );
        GuideOverlayHelper.drawCornerGuides(graphics, leftGuides, rightGuides, 8, 8, 6);
    }

    private static boolean consumeEither(
            Controller controller,
            dev.isxander.controlify.api.action.ActionAccessor primary,
            dev.isxander.controlify.api.action.ActionAccessor secondary) {
        boolean fired = false;
        if (primary != null && primary.on(controller).pulse().consumeAllPulses()) {
            fired = true;
        }
        if (secondary != null && secondary.on(controller).pulse().consumeAllPulses()) {
            fired = true;
        }
        return fired;
    }
}
