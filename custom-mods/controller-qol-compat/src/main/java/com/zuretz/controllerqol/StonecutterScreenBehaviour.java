package com.zuretz.controllerqol;

import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.screenop.ScreenBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.api.screenop.SnapPoint;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.screenop.behaviours.vanilla.ContainerScreenBehaviour;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ScrollableLayout;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.StonecutterMenu;

final class StonecutterScreenBehaviour implements ScreenBehaviour {
    private static final int RESULT_SLOT_INDEX = 1;
    private static final int COLUMNS = 4;

    private static final Field RECIPE_AREA_FIELD = findField(StonecutterScreen.class, "recipeArea");
    private static final Field LEFT_POS_FIELD = findField(AbstractContainerScreen.class, "leftPos");
    private static final Field TOP_POS_FIELD = findField(AbstractContainerScreen.class, "topPos");

    private final ScreenContext<? extends StonecutterScreen> context;
    private final StonecutterScreen screen;
    private final boolean hasRei;

    StonecutterScreenBehaviour(ScreenContext<? extends StonecutterScreen> context, boolean hasRei) {
        this.context = context;
        this.screen = context.screen();
        this.hasRei = hasRei;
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
    public void collectSnapPoints(Consumer<SnapPoint> consumer, Runnable next) {
        ScrollableLayout area = getRecipeArea();
        if (area != null) {
            int minY = area.getY();
            int maxY = minY + area.getHeight();
            area.visitWidgets(w -> {
                if (w.isVisible() && w.getY() + w.getHeight() > minY + 2 && w.getY() < maxY - 2) {
                    consumer.accept(new SnapPoint(w.getX() + w.getWidth() / 2, w.getY() + w.getHeight() / 2, 8));
                }
            });
        }
        next.run();
    }

    @Override
    public void handleInteraction(Controller controller, Runnable next) {
        if (!context.isVirtualMouseEnabled() || !(screen instanceof ContainerScreenBehaviour.Access access)) {
            next.run();
            return;
        }

        StonecutterMenu menu = screen.getMenu();
        int recipeCount = menu.getVisibleRecipes() != null ? menu.getVisibleRecipes().size() : 0;

        // LB / RB (when cursor is not over REI): step through stonecutter recipes
        boolean reiHovered = isReiPaginatedHovered();
        boolean prev = !reiHovered && ControlifyActions.VMOUSE_PAGE_PREV.on(controller).pulse().consumeAllPulses();
        boolean nextRec = !reiHovered && ControlifyActions.VMOUSE_PAGE_NEXT.on(controller).pulse().consumeAllPulses();
        if ((prev || nextRec) && recipeCount > 0) {
            int current = menu.getSelectedRecipeIndex();
            int target = ControllerQolMath.cycleDropdownIndex(current, nextRec ? 1 : -1, recipeCount);
            if (recipeCount == 1) {
                target = 0;
            }
            if (target >= 0) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null && mc.gameMode != null && menu.clickMenuButton(mc.player, target)) {
                    mc.gameMode.handleInventoryButtonClick(menu.containerId, target);
                    ensureRecipeVisible(target);
                    mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_STONECUTTER_SELECT_RECIPE));
                    context.playNavigationHaptic(controller);
                }
            }
            return;
        }

        // RT: Cut All (QUICK_MOVE), LT: Cut 1 (PICKUP)
        Slot resultSlot = getResultSlot(menu);
        if (resultSlot != null && resultSlot.hasItem()) {
            if (ControlifyActions.VMOUSE_PAGE_DOWN.on(controller).pulse().consumeAllPulses()) {
                access.controlify$clickSlot(resultSlot, resultSlot.index, 0, ContainerInput.QUICK_MOVE);
                context.playNavigationHaptic(controller);
                return;
            }
            if (ControlifyActions.VMOUSE_PAGE_UP.on(controller).pulse().consumeAllPulses()) {
                access.controlify$clickSlot(resultSlot, resultSlot.index, 0, ContainerInput.PICKUP);
                context.playNavigationHaptic(controller);
                return;
            }
        }

        next.run();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, float partialTick, Controller controller, Runnable next) {
        next.run();
        if (MinecraftUtil.getScreen() != screen || !GuideOverlayHelper.shouldRenderGuides(context, controller)) {
            return;
        }

        boolean reiHovered = isReiPaginatedHovered();
        StonecutterMenu menu = screen.getMenu();
        int recipeCount = menu.getVisibleRecipes() != null ? menu.getVisibleRecipes().size() : 0;
        ScrollableLayout area = getRecipeArea();
        if (!reiHovered && area != null && recipeCount > 0) {
            GuideOverlayHelper.drawRectBadge(
                    graphics, area.getX(), area.getY(), area.getWidth(), area.getHeight(),
                    ControlifyActions.VMOUSE_PAGE_PREV, GuideOverlayHelper.BadgeSide.ABOVE);
            GuideOverlayHelper.drawRectBadge(
                    graphics, area.getX() + 18, area.getY(), area.getWidth(), area.getHeight(),
                    ControlifyActions.VMOUSE_PAGE_NEXT, GuideOverlayHelper.BadgeSide.ABOVE);
        }

        Slot resultSlot = getResultSlot(menu);
        boolean canCut = resultSlot != null && resultSlot.hasItem();
        if (canCut) {
            int leftPos = getIntField(LEFT_POS_FIELD, 0);
            int topPos = getIntField(TOP_POS_FIELD, 0);
            GuideOverlayHelper.drawRectBadge(
                    graphics, leftPos + resultSlot.x, topPos + resultSlot.y, 16, 16,
                    ControlifyActions.VMOUSE_PAGE_DOWN, GuideOverlayHelper.BadgeSide.TOP_RIGHT_CORNER);
        }

        List<GuideOverlayHelper.GuideEntry> leftGuides = new ArrayList<>(3);
        if (!reiHovered && recipeCount > 0) {
            leftGuides.add(GuideOverlayHelper.GuideEntry.ofTwo(
                    ControlifyActions.VMOUSE_PAGE_PREV, ControlifyActions.VMOUSE_PAGE_NEXT, "选石材样式"));
        }
        if (canCut) {
            leftGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_PAGE_DOWN, "一键全切"));
            leftGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_PAGE_UP, "切1个"));
        }
        if (!leftGuides.isEmpty()) {
            GuideOverlayHelper.drawCornerGuides(graphics, leftGuides, List.of(), 8, 8, 86);
        }
    }

    private void ensureRecipeVisible(int index) {
        ScrollableLayout area = getRecipeArea();
        if (area == null) {
            return;
        }
        List<AbstractWidget> buttons = new ArrayList<>();
        area.visitWidgets(buttons::add);
        if (index < 0 || index >= buttons.size()) {
            return;
        }
        int row = index / COLUMNS;
        int rowH = Math.max(18, buttons.get(0).getHeight());
        double rowTop = (double) row * rowH;
        double rowBottom = rowTop + rowH;
        double scroll = area.getScrollAmount();
        double viewH = area.getHeight();
        if (rowTop < scroll) {
            area.setScrollAmount(rowTop);
        } else if (rowBottom > scroll + viewH) {
            area.setScrollAmount(rowBottom - viewH);
        }
    }

    private Slot getResultSlot(StonecutterMenu menu) {
        if (menu.slots.size() > RESULT_SLOT_INDEX) {
            Slot s = menu.slots.get(RESULT_SLOT_INDEX);
            return s.isActive() ? s : null;
        }
        return null;
    }

    private ScrollableLayout getRecipeArea() {
        if (RECIPE_AREA_FIELD == null) {
            return null;
        }
        try {
            return (ScrollableLayout) RECIPE_AREA_FIELD.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private boolean isReiPaginatedHovered() {
        if (!hasRei) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        return ReiOverlayBridge.isPaginatedOverlayHovered(
                mc.mouseHandler.getScaledXPos(mc.getWindow()),
                mc.mouseHandler.getScaledYPos(mc.getWindow()));
    }

    private int getIntField(Field f, int fallback) {
        if (f == null) {
            return fallback;
        }
        try {
            return f.getInt(screen);
        } catch (ReflectiveOperationException e) {
            return fallback;
        }
    }
}
