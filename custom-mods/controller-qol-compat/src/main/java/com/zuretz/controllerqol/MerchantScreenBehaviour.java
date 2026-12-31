package com.zuretz.controllerqol;

import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.screenop.ScreenBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.api.screenop.SnapPoint;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.screenop.behaviours.vanilla.ContainerScreenBehaviour;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ScrollableLayout;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.trading.MerchantOffers;

final class MerchantScreenBehaviour implements ScreenBehaviour {
    private static final int RESULT_SLOT_INDEX = 2;

    private static final Field SELECTED_OFFER_FIELD = findField(MerchantScreen.class, "selectedOfferIndex");
    private static final Field HAS_SELECTED_FIELD = findField(MerchantScreen.class, "hasSelectedTrade");
    private static final Field TRADE_AREA_FIELD = findField(MerchantScreen.class, "tradeArea");
    private static final Method SELECT_TRADE_METHOD = findSelectTradeMethod();
    private static final Field LEFT_POS_FIELD = findField(AbstractContainerScreen.class, "leftPos");
    private static final Field TOP_POS_FIELD = findField(AbstractContainerScreen.class, "topPos");

    private final ScreenContext<? extends MerchantScreen> context;
    private final MerchantScreen screen;
    private final boolean hasRei;

    MerchantScreenBehaviour(ScreenContext<? extends MerchantScreen> context, boolean hasRei) {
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

    private static Method findSelectTradeMethod() {
        try {
            Method m = MerchantScreen.class.getDeclaredMethod("selectTrade", int.class);
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException e) {
            ControllerQolEntrypoint.LOGGER.warn("Could not reflect MerchantScreen.selectTrade(int)", e);
            return null;
        }
    }

    @Override
    public void collectSnapPoints(Consumer<SnapPoint> consumer, Runnable next) {
        ScrollableLayout area = getTradeArea();
        if (area != null) {
            int minY = area.getY();
            int maxY = minY + area.getHeight();
            area.visitWidgets(w -> {
                if (w.isVisible() && w.getY() + w.getHeight() > minY + 4 && w.getY() < maxY - 4) {
                    consumer.accept(new SnapPoint(w.getX() + w.getWidth() / 2, w.getY() + w.getHeight() / 2, 10));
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

        MerchantMenu menu = screen.getMenu();
        MerchantOffers offers = menu.getOffers();
        int offerCount = offers != null ? offers.size() : 0;

        if (offerCount > 0 && !hasSelectedTrade()) {
            int firstAvailable = 0;
            for (int i = 0; i < offerCount; i++) {
                if (!offers.get(i).isOutOfStock()) {
                    firstAvailable = i;
                    break;
                }
            }
            invokeSelectTrade(firstAvailable);
        }

        // LB / RB (when cursor is not over REI) or D-Pad Up / Down (when not hovering an inventory slot): step through trades
        boolean reiHovered = isReiPaginatedHovered();
        boolean prev = !reiHovered && ControlifyActions.VMOUSE_PAGE_PREV.on(controller).pulse().consumeAllPulses();
        boolean nextTrade = !reiHovered && ControlifyActions.VMOUSE_PAGE_NEXT.on(controller).pulse().consumeAllPulses();
        if (!prev && !nextTrade && access.controlify$getHoveredSlot() == null) {
            prev = ControlifyActions.VMOUSE_SNAP_UP.on(controller).pulse().consumeAllPulses();
            nextTrade = ControlifyActions.VMOUSE_SNAP_DOWN.on(controller).pulse().consumeAllPulses();
        }
        if ((prev || nextTrade) && offerCount > 0) {
            int current = hasSelectedTrade() ? getSelectedOfferIndex() : -1;
            int target = ControllerQolMath.stepListIndex(current, nextTrade ? 1 : -1, offerCount);
            if (target >= 0 && target != current) {
                invokeSelectTrade(target);
                ensureTradeVisible(target);
                context.playClickSound();
                context.playNavigationHaptic(controller);
            }
            return;
        }

        // RT: Batch trade + auto-refill payment items!  LT: Trade once!
        Slot resultSlot = getResultSlot(menu);
        if (resultSlot != null && resultSlot.hasItem()) {
            if (ControlifyActions.VMOUSE_PAGE_DOWN.on(controller).pulse().consumeAllPulses()) {
                access.controlify$clickSlot(resultSlot, resultSlot.index, 0, ContainerInput.QUICK_MOVE);
                if (hasSelectedTrade()) {
                    invokeSelectTrade(getSelectedOfferIndex());
                }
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
        MerchantMenu menu = screen.getMenu();
        int offerCount = menu.getOffers() != null ? menu.getOffers().size() : 0;
        ScrollableLayout area = getTradeArea();
        if (!reiHovered && area != null && offerCount > 1) {
            // On-panel badges flanking the trade list header
            GuideOverlayHelper.drawRectBadge(
                    graphics, area.getX(), area.getY() - 12, area.getWidth(), 10,
                    ControlifyActions.VMOUSE_PAGE_PREV, GuideOverlayHelper.BadgeSide.LEFT);
            GuideOverlayHelper.drawRectBadge(
                    graphics, area.getX(), area.getY() - 12, area.getWidth(), 10,
                    ControlifyActions.VMOUSE_PAGE_NEXT, GuideOverlayHelper.BadgeSide.RIGHT);
        }

        Slot resultSlot = getResultSlot(menu);
        boolean canTrade = resultSlot != null && resultSlot.hasItem();
        if (canTrade) {
            int leftPos = getIntField(LEFT_POS_FIELD, 0);
            int topPos = getIntField(TOP_POS_FIELD, 0);
            GuideOverlayHelper.drawRectBadge(
                    graphics, leftPos + resultSlot.x, topPos + resultSlot.y, 16, 16,
                    ControlifyActions.VMOUSE_PAGE_DOWN, GuideOverlayHelper.BadgeSide.TOP_RIGHT_CORNER);
        }

        List<GuideOverlayHelper.GuideEntry> leftGuides = new ArrayList<>(3);
        if (!reiHovered && offerCount > 0) {
            leftGuides.add(GuideOverlayHelper.GuideEntry.ofTwo(
                    ControlifyActions.VMOUSE_PAGE_PREV, ControlifyActions.VMOUSE_PAGE_NEXT, "选交易"));
        }
        if (canTrade) {
            leftGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_PAGE_DOWN, "一键全买(自动补货)"));
            leftGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_PAGE_UP, "买1次"));
        }
        if (!leftGuides.isEmpty()) {
            GuideOverlayHelper.drawCornerGuides(graphics, leftGuides, List.of(), 8, 8, 86);
        }
    }

    private void ensureTradeVisible(int index) {
        ScrollableLayout area = getTradeArea();
        if (area == null) {
            return;
        }
        List<AbstractWidget> buttons = new ArrayList<>();
        area.visitWidgets(buttons::add);
        if (index < 0 || index >= buttons.size()) {
            return;
        }
        int rowH = Math.max(20, buttons.get(0).getHeight());
        double rowTop = (double) index * rowH;
        double rowBottom = rowTop + rowH;
        double scroll = area.getScrollAmount();
        double viewH = area.getHeight();
        if (rowTop < scroll) {
            area.setScrollAmount(rowTop);
        } else if (rowBottom > scroll + viewH) {
            area.setScrollAmount(rowBottom - viewH);
        }
    }

    private Slot getResultSlot(MerchantMenu menu) {
        if (menu.slots.size() > RESULT_SLOT_INDEX) {
            Slot s = menu.slots.get(RESULT_SLOT_INDEX);
            return s.isActive() ? s : null;
        }
        return null;
    }

    private boolean hasSelectedTrade() {
        if (HAS_SELECTED_FIELD == null) {
            return false;
        }
        try {
            return HAS_SELECTED_FIELD.getBoolean(screen);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    private int getSelectedOfferIndex() {
        if (SELECTED_OFFER_FIELD == null) {
            return 0;
        }
        try {
            return SELECTED_OFFER_FIELD.getInt(screen);
        } catch (ReflectiveOperationException e) {
            return 0;
        }
    }

    private ScrollableLayout getTradeArea() {
        if (TRADE_AREA_FIELD == null) {
            return null;
        }
        try {
            return (ScrollableLayout) TRADE_AREA_FIELD.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private void invokeSelectTrade(int index) {
        if (SELECT_TRADE_METHOD != null) {
            try {
                SELECT_TRADE_METHOD.invoke(screen, index);
            } catch (ReflectiveOperationException ignored) {
            }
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
