package com.zuretz.controllerqol;

import dev.isxander.controlify.api.screenop.SnapPoint;
import dev.isxander.controlify.impl.action.ControlifyActions;
import java.lang.reflect.Field;
import java.util.Optional;
import java.util.function.Consumer;
import me.shedaniel.math.Rectangle;
import me.shedaniel.rei.api.client.REIRuntime;
import me.shedaniel.rei.api.client.gui.widgets.Button;
import me.shedaniel.rei.api.client.gui.widgets.TextField;
import me.shedaniel.rei.api.client.gui.widgets.WidgetWithBounds;
import me.shedaniel.rei.api.client.overlay.ScreenOverlay;
import me.shedaniel.rei.api.client.view.ViewSearchBuilder;
import me.shedaniel.rei.api.common.entry.EntryStack;
import me.shedaniel.rei.api.common.util.EntryStacks;
import me.shedaniel.rei.impl.client.gui.widget.entrylist.PaginatedEntryListWidget;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;

final class ReiOverlayBridge {
    private static final Field PAGINATED_LEFT_BTN = findField(PaginatedEntryListWidget.class, "leftButton");
    private static final Field PAGINATED_RIGHT_BTN = findField(PaginatedEntryListWidget.class, "rightButton");

    private ReiOverlayBridge() {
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

    static void collectSnapPoints(Consumer<SnapPoint> consumer) {
        try {
            REIRuntime runtime = REIRuntime.getInstance();
            if (runtime == null || !runtime.isOverlayVisible()) {
                return;
            }
            TextField search = runtime.getSearchTextField();
            if (search instanceof WidgetWithBounds searchWidget) {
                Rectangle sb = searchWidget.getBounds();
                if (sb != null && !sb.isEmpty()) {
                    consumer.accept(new SnapPoint(sb.getCenterX(), sb.getCenterY(), 14));
                }
            }
            Optional<ScreenOverlay> overlayOpt = runtime.getOverlay(false, false);
            if (overlayOpt.isEmpty()) {
                return;
            }
            var entryList = overlayOpt.get().getEntryList();
            if (entryList instanceof PaginatedEntryListWidget paginated) {
                Button left = getPaginatedButton(paginated, PAGINATED_LEFT_BTN);
                Button right = getPaginatedButton(paginated, PAGINATED_RIGHT_BTN);
                if (left != null && left.isEnabled() && left.getBounds() != null && !left.getBounds().isEmpty()) {
                    consumer.accept(new SnapPoint(left.getBounds().getCenterX(), left.getBounds().getCenterY(), 12));
                }
                if (right != null && right.isEnabled() && right.getBounds() != null && !right.getBounds().isEmpty()) {
                    consumer.accept(new SnapPoint(right.getBounds().getCenterX(), right.getBounds().getCenterY(), 12));
                }
            }
            if (entryList instanceof WidgetWithBounds listWidget) {
                Rectangle area = listWidget.getBounds();
                if (area != null && !area.isEmpty()) {
                    int step = 18;
                    int maxPoints = 180;
                    int count = 0;
                    for (int y = area.y + 9; y < area.getMaxY() - 4 && count < maxPoints; y += step) {
                        for (int x = area.x + 9; x < area.getMaxX() - 4 && count < maxPoints; x += step) {
                            consumer.accept(new SnapPoint(x, y, 16));
                            count++;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    static boolean isMouseOverOverlay(double mx, double my) {
        try {
            REIRuntime runtime = REIRuntime.getInstance();
            if (runtime == null || !runtime.isOverlayVisible()) {
                return false;
            }
            Optional<ScreenOverlay> overlayOpt = runtime.getOverlay(false, false);
            if (overlayOpt.isEmpty()) {
                return false;
            }
            ScreenOverlay overlay = overlayOpt.get();
            Rectangle bounds = overlay.getBounds();
            return bounds != null && !bounds.isEmpty() && bounds.contains(mx, my) && overlay.isNotInExclusionZones(mx, my);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isPaginatedMultiPage() {
        try {
            PaginatedEntryListWidget paginated = getVisiblePaginatedWidget();
            return paginated != null && paginated.getTotalPages() > 1;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isPaginatedOverlayHovered(double mx, double my) {
        return isPaginatedMultiPage() && isMouseOverOverlay(mx, my);
    }

    static boolean prevPage() {
        try {
            PaginatedEntryListWidget paginated = getVisiblePaginatedWidget();
            if (paginated == null || paginated.getTotalPages() <= 1) {
                return false;
            }
            Button left = getPaginatedButton(paginated, PAGINATED_LEFT_BTN);
            if (left != null && left.isEnabled()) {
                left.onClick();
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    static boolean nextPage() {
        try {
            PaginatedEntryListWidget paginated = getVisiblePaginatedWidget();
            if (paginated == null || paginated.getTotalPages() <= 1) {
                return false;
            }
            Button right = getPaginatedButton(paginated, PAGINATED_RIGHT_BTN);
            if (right != null && right.isEnabled()) {
                right.onClick();
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    static void drawPaginationBadges(GuiGraphicsExtractor graphics) {
        try {
            PaginatedEntryListWidget paginated = getVisiblePaginatedWidget();
            if (paginated == null || paginated.getTotalPages() <= 1) {
                return;
            }
            Button left = getPaginatedButton(paginated, PAGINATED_LEFT_BTN);
            Button right = getPaginatedButton(paginated, PAGINATED_RIGHT_BTN);
            // Render [<] [LB]   1/18   [RB] [>] neatly inside REI's top pagination bar!
            if (left != null && left.isEnabled()) {
                Rectangle lb = left.getBounds();
                if (lb != null && !lb.isEmpty()) {
                    GuideOverlayHelper.drawRectBadge(
                            graphics,
                            lb.x,
                            lb.y,
                            lb.width,
                            lb.height,
                            ControlifyActions.VMOUSE_PAGE_PREV,
                            GuideOverlayHelper.BadgeSide.RIGHT);
                }
            }
            if (right != null && right.isEnabled()) {
                Rectangle rb = right.getBounds();
                if (rb != null && !rb.isEmpty()) {
                    GuideOverlayHelper.drawRectBadge(
                            graphics,
                            rb.x,
                            rb.y,
                            rb.width,
                            rb.height,
                            ControlifyActions.VMOUSE_PAGE_NEXT,
                            GuideOverlayHelper.BadgeSide.LEFT);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static PaginatedEntryListWidget getVisiblePaginatedWidget() {
        REIRuntime runtime = REIRuntime.getInstance();
        if (runtime == null || !runtime.isOverlayVisible()) {
            return null;
        }
        Optional<ScreenOverlay> overlayOpt = runtime.getOverlay(false, false);
        if (overlayOpt.isEmpty()) {
            return null;
        }
        var entryList = overlayOpt.get().getEntryList();
        if (entryList instanceof PaginatedEntryListWidget paginated) {
            return paginated;
        }
        return null;
    }

    private static Button getPaginatedButton(PaginatedEntryListWidget paginated, Field field) {
        if (paginated == null || field == null) {
            return null;
        }
        try {
            return (Button) field.get(paginated);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    static ItemStack getFocusedOverlayItemStack() {
        try {
            REIRuntime runtime = REIRuntime.getInstance();
            if (runtime == null || !runtime.isOverlayVisible()) {
                return ItemStack.EMPTY;
            }
            Optional<ScreenOverlay> overlayOpt = runtime.getOverlay(false, false);
            if (overlayOpt.isEmpty()) {
                return ItemStack.EMPTY;
            }
            var entryList = overlayOpt.get().getEntryList();
            if (entryList == null) {
                return ItemStack.EMPTY;
            }
            EntryStack<?> focused = entryList.getFocusedStack();
            if (focused != null && !focused.isEmpty() && focused.getValue() instanceof ItemStack stack) {
                return stack;
            }
        } catch (Throwable ignored) {
        }
        return ItemStack.EMPTY;
    }

    /**
     * Opens REI recipe or usage view for the given ItemStack.
     * When usagesPreferred is false, opens recipes first and smartly falls back to usages if none exist.
     */
    static boolean openLookup(ItemStack stack, boolean usagesPreferred) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        try {
            EntryStack<ItemStack> entry = EntryStacks.of(stack.copyWithCount(1));
            if (usagesPreferred) {
                if (ViewSearchBuilder.builder().addUsagesFor(entry).open()) {
                    return true;
                }
                return ViewSearchBuilder.builder().addRecipesFor(entry).open();
            } else {
                if (ViewSearchBuilder.builder().addRecipesFor(entry).open()) {
                    return true;
                }
                return ViewSearchBuilder.builder().addUsagesFor(entry).open();
            }
        } catch (Throwable ignored) {
            return false;
        }
    }
}
