package com.zuretz.controllerqol;

import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.screenop.ScreenBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.api.screenop.VirtualMouseMode;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import it.unimi.dsi.fastutil.Pair;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Set;
import me.shedaniel.math.Rectangle;
import me.shedaniel.rei.api.client.REIRuntime;
import me.shedaniel.rei.api.client.gui.widgets.Button;
import me.shedaniel.rei.api.client.gui.widgets.Widget;
import me.shedaniel.rei.api.common.display.Display;
import me.shedaniel.rei.impl.client.gui.screen.DefaultDisplayViewingScreen;
import me.shedaniel.rei.impl.client.gui.widget.AutoCraftingEvaluator;
import me.shedaniel.rei.impl.display.DisplaySpec;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

final class ReiDisplayViewingBehaviour implements ScreenBehaviour {
    private static final Field RECIPE_BOUNDS_FIELD = findField(DefaultDisplayViewingScreen.class, "recipeBounds");
    private static final Field RECIPE_BACK_FIELD = findField(DefaultDisplayViewingScreen.class, "recipeBack");
    private static final Field RECIPE_NEXT_FIELD = findField(DefaultDisplayViewingScreen.class, "recipeNext");
    private static final Field CATEGORY_BACK_FIELD = findField(DefaultDisplayViewingScreen.class, "categoryBack");
    private static final Field CATEGORY_NEXT_FIELD = findField(DefaultDisplayViewingScreen.class, "categoryNext");

    private final ScreenContext<? extends DefaultDisplayViewingScreen> context;
    private final DefaultDisplayViewingScreen screen;

    ReiDisplayViewingBehaviour(ScreenContext<? extends DefaultDisplayViewingScreen> context) {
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
    public void handleInteraction(Controller controller, Runnable next) {
        if (!context.isVirtualMouseEnabled()) {
            next.run();
            return;
        }

        // LB / RB: previous / next recipe page
        if (ControlifyActions.VMOUSE_PAGE_PREV.on(controller).pulse().consumeAllPulses()) {
            Button back = getReiButton(RECIPE_BACK_FIELD);
            if (back != null && back.isEnabled()) {
                back.onClick();
                context.playNavigationHaptic(controller);
            }
            return;
        }
        if (ControlifyActions.VMOUSE_PAGE_NEXT.on(controller).pulse().consumeAllPulses()) {
            Button forward = getReiButton(RECIPE_NEXT_FIELD);
            if (forward != null && forward.isEnabled()) {
                forward.onClick();
                context.playNavigationHaptic(controller);
            }
            return;
        }

        // LT / RT: previous / next recipe category (Crafting / Smelting / Stonecutting...)
        if (ControlifyActions.VMOUSE_PAGE_UP.on(controller).pulse().consumeAllPulses()) {
            screen.previousCategory();
            context.playClickSound();
            context.playNavigationHaptic(controller);
            return;
        }
        if (ControlifyActions.VMOUSE_PAGE_DOWN.on(controller).pulse().consumeAllPulses()) {
            screen.nextCategory();
            context.playClickSound();
            context.playNavigationHaptic(controller);
            return;
        }

        // Y: auto-fill MAX STACK into previous crafting table / crafting terminal
        if (ControlifyActions.VMOUSE_SHIFT_CLICK.on(controller).pulse().consumeAllPulses()) {
            triggerAutoFill(true, controller);
            return;
        }

        // Start: auto-fill 1 recipe into previous crafting table / crafting terminal
        if (ControlifyActions.GUI_DONE.on(controller).pulse().consumeAllPulses()) {
            triggerAutoFill(false, controller);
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

        // On-button badges directly on REI's paging and category arrows
        drawReiButtonBadge(graphics, getReiButton(RECIPE_BACK_FIELD), ControlifyActions.VMOUSE_PAGE_PREV, GuideOverlayHelper.BadgeSide.LEFT);
        drawReiButtonBadge(graphics, getReiButton(RECIPE_NEXT_FIELD), ControlifyActions.VMOUSE_PAGE_NEXT, GuideOverlayHelper.BadgeSide.RIGHT);
        drawReiButtonBadge(graphics, getReiButton(CATEGORY_BACK_FIELD), ControlifyActions.VMOUSE_PAGE_UP, GuideOverlayHelper.BadgeSide.LEFT);
        drawReiButtonBadge(graphics, getReiButton(CATEGORY_NEXT_FIELD), ControlifyActions.VMOUSE_PAGE_DOWN, GuideOverlayHelper.BadgeSide.RIGHT);

        boolean canAutoFill = REIRuntime.getInstance().getPreviousContainerScreen() != null;
        if (canAutoFill) {
            Rectangle targetBounds = findTargetRecipeBounds();
            if (targetBounds != null && !targetBounds.isEmpty()) {
                // Draw [Y] directly at the bottom-right where REI's '+' button sits
                GuideOverlayHelper.drawRectBadge(
                        graphics,
                        targetBounds.getMaxX() - 16,
                        targetBounds.getMaxY() - 16,
                        14,
                        14,
                        ControlifyActions.VMOUSE_SHIFT_CLICK,
                        GuideOverlayHelper.BadgeSide.RIGHT);
            }
        }

        List<GuideOverlayHelper.GuideEntry> leftGuides = List.of(
                GuideOverlayHelper.GuideEntry.of(ControlifyActions.GUI_BACK, "返回")
        );
        List<GuideOverlayHelper.GuideEntry> rightGuides = canAutoFill
                ? List.of(
                        GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_SHIFT_CLICK, "填满一组"),
                        GuideOverlayHelper.GuideEntry.of(ControlifyActions.GUI_DONE, "填1份"))
                : List.of();
        GuideOverlayHelper.drawCornerGuides(graphics, leftGuides, rightGuides, 8, 8, 6);
    }

    private void triggerAutoFill(boolean stacked, Controller controller) {
        if (REIRuntime.getInstance().getPreviousContainerScreen() == null) {
            return;
        }
        Display display = findTargetDisplay();
        if (display == null) {
            return;
        }
        AutoCraftingEvaluator.AutoCraftingResult result =
                AutoCraftingEvaluator.evaluateAutoCrafting(true, stacked, display, Set::of);
        if (result != null && result.successful) {
            context.playClickSound();
            context.playNavigationHaptic(controller);
        }
    }

    private Display findTargetDisplay() {
        Map<Rectangle, Pair<DisplaySpec, List<Widget>>> boundsMap = getRecipeBounds();
        if (boundsMap != null && !boundsMap.isEmpty()) {
            Minecraft mc = Minecraft.getInstance();
            double mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
            double my = mc.mouseHandler.getScaledYPos(mc.getWindow());
            for (Map.Entry<Rectangle, Pair<DisplaySpec, List<Widget>>> e : boundsMap.entrySet()) {
                if (e.getKey() != null && e.getKey().contains(mx, my) && e.getValue() != null) {
                    DisplaySpec spec = e.getValue().left();
                    if (spec != null) {
                        return spec.provideInternalDisplay();
                    }
                }
            }
        }
        List<DisplaySpec> displayed = screen.getCurrentDisplayed();
        if (displayed != null && !displayed.isEmpty()) {
            return displayed.get(0).provideInternalDisplay();
        }
        return null;
    }

    private Rectangle findTargetRecipeBounds() {
        Map<Rectangle, Pair<DisplaySpec, List<Widget>>> boundsMap = getRecipeBounds();
        if (boundsMap == null || boundsMap.isEmpty()) {
            return null;
        }
        Minecraft mc = Minecraft.getInstance();
        double mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double my = mc.mouseHandler.getScaledYPos(mc.getWindow());
        Rectangle first = null;
        for (Rectangle r : boundsMap.keySet()) {
            if (r == null) {
                continue;
            }
            if (first == null) {
                first = r;
            }
            if (r.contains(mx, my)) {
                return r;
            }
        }
        return first;
    }

    private void drawReiButtonBadge(
            GuiGraphicsExtractor graphics,
            Button btn,
            dev.isxander.controlify.api.action.ActionAccessor action,
            GuideOverlayHelper.BadgeSide side) {
        if (btn == null || !btn.isEnabled()) {
            return;
        }
        Rectangle b = btn.getBounds();
        if (b != null && !b.isEmpty()) {
            GuideOverlayHelper.drawRectBadge(graphics, b.x, b.y, b.width, b.height, action, side);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<Rectangle, Pair<DisplaySpec, List<Widget>>> getRecipeBounds() {
        if (RECIPE_BOUNDS_FIELD == null) {
            return null;
        }
        try {
            return (Map<Rectangle, Pair<DisplaySpec, List<Widget>>>) RECIPE_BOUNDS_FIELD.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private Button getReiButton(Field f) {
        if (f == null) {
            return null;
        }
        try {
            return (Button) f.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
