package com.zuretz.controllerqol;

import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.screenop.ScreenBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;

/**
 * High-priority (15) container overlay controller support for REI's right-side item panel:
 * 1) Tames right-stick vertical scrolling over PaginatedEntryListWidget so it flips 1 page per flick
 *    and repeats smoothly (~4-7 pages/sec) with zero momentum overshoot.
 * 2) Enables effortless LB / RB REI page switching (globally on Crafting Table / Inventory / non-storage
 *    screens when Recipe Book is closed, and whenever the cursor hovers REI on Chests / Tom's Storage / Workstations),
 *    complete with native [LB] / [RB] badges directly on REI's [<] and [>] pagination buttons.
 */
final class ReiOverlayContainerBehaviour implements ScreenBehaviour {
    private final ScreenContext<? extends AbstractContainerScreen<?>> context;
    private final AbstractContainerScreen<?> screen;
    private final boolean hasClientSort;
    private final boolean isTomsScreen;
    private final boolean isWorkstationWithOwnPaging;
    private final ControllerQolMath.ReiPageScrollPacer scrollPacer = new ControllerQolMath.ReiPageScrollPacer();

    ReiOverlayContainerBehaviour(
            ScreenContext<? extends AbstractContainerScreen<?>> context,
            boolean hasClientSort) {
        this.context = context;
        this.screen = context.screen();
        this.hasClientSort = hasClientSort;
        this.isTomsScreen = screen.getClass().getName().startsWith("com.tom.storagemod.screen.");
        this.isWorkstationWithOwnPaging = screen instanceof MerchantScreen
                || screen instanceof StonecutterScreen
                || screen instanceof EnchantmentScreen;
    }

    @Override
    public void onScreenActiveChanged(boolean active) {
        if (!active) {
            scrollPacer.reset();
        }
    }

    @Override
    public void handleNavigation(Controller controller, Runnable next) {
        next.run();
        if (!context.isVirtualMouseEnabled()) {
            scrollPacer.reset();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        double mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double my = mc.mouseHandler.getScaledYPos(mc.getWindow());
        if (ReiOverlayBridge.isPaginatedOverlayHovered(mx, my)) {
            // Suppress Controlify's 60-144 FPS fractional scroll + decay momentum over REI's zero-threshold paginated list!
            context.virtualMouse().preventScrollingThisTick();
            float scrollAxis = ControlifyActions.VMOUSE_SCROLL_UP.on(controller).continuous().getContinuous()
                    - ControlifyActions.VMOUSE_SCROLL_DOWN.on(controller).continuous().getContinuous();
            int pageStep = scrollPacer.onUpdate(scrollAxis, System.nanoTime());
            if (pageStep < 0 && ReiOverlayBridge.prevPage()) {
                context.playNavigationHaptic(controller);
            } else if (pageStep > 0 && ReiOverlayBridge.nextPage()) {
                context.playNavigationHaptic(controller);
            }
        } else {
            scrollPacer.reset();
        }
    }

    @Override
    public void update(float partialTick, Runnable next) {
        if (context.isVirtualMouseEnabled()) {
            Minecraft mc = Minecraft.getInstance();
            double mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
            double my = mc.mouseHandler.getScaledYPos(mc.getWindow());
            if (ReiOverlayBridge.isPaginatedOverlayHovered(mx, my)) {
                context.virtualMouse().preventScrollingThisTick();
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
        if (shouldClaimLbRbForReiPaging(
                screen,
                hasClientSort,
                isTomsScreen,
                isWorkstationWithOwnPaging,
                CraftingAndContainerQolBehaviour.isCursorInOpenRecipeBook(screen))) {
            if (ControlifyActions.VMOUSE_PAGE_PREV.on(controller).pulse().consumeAllPulses()) {
                if (ReiOverlayBridge.prevPage()) {
                    context.playClickSound();
                    context.playNavigationHaptic(controller);
                }
                return;
            }
            if (ControlifyActions.VMOUSE_PAGE_NEXT.on(controller).pulse().consumeAllPulses()) {
                if (ReiOverlayBridge.nextPage()) {
                    context.playClickSound();
                    context.playNavigationHaptic(controller);
                }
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
        if (shouldClaimLbRbForReiPaging(
                screen,
                hasClientSort,
                isTomsScreen,
                isWorkstationWithOwnPaging,
                CraftingAndContainerQolBehaviour.isCursorInOpenRecipeBook(screen))) {
            ReiOverlayBridge.drawPaginationBadges(graphics);
        }
    }

    static boolean shouldClaimLbRbForReiPaging(
            AbstractContainerScreen<?> screen,
            boolean hasClientSort,
            boolean isTomsScreen,
            boolean isWorkstationWithOwnPaging,
            boolean cursorInRecipeBook) {
        if (!ReiOverlayBridge.isPaginatedMultiPage()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        double mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double my = mc.mouseHandler.getScaledYPos(mc.getWindow());

        // Whenever cursor is directly over REI's right-side panel, LB/RB ALWAYS flips REI pages!
        if (ReiOverlayBridge.isMouseOverOverlay(mx, my)) {
            return true;
        }

        // Otherwise, if cursor is inside the Left Recipe Book, Tom's Storage terminal is open, a workstation uses LB/RB,
        // or ClientSort has any active button (Player Backpack Sort on Inventory/Crafting/Furnace OR Chest buttons),
        // let them keep LB/RB so LB Sort works everywhere (even when the Left Recipe Book is open on the side)!
        if (cursorInRecipeBook || isTomsScreen || isWorkstationWithOwnPaging) {
            return false;
        }
        if (hasClientSort && ClientSortBridge.hasAnyVisibleButton(screen)) {
            return false;
        }

        return true;
    }
}
