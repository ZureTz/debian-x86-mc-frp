package com.zuretz.controllerqol;

import _959.server_waypoint.common.client.ClientWaypointSelection;
import _959.server_waypoint.common.client.ClientWaypointSource;
import _959.server_waypoint.common.client.gui.screens.AbstractWaypointPropertiesScreen;
import _959.server_waypoint.common.client.gui.screens.WaypointAddScreen;
import _959.server_waypoint.common.client.gui.screens.WaypointManagerScreen;
import _959.server_waypoint.common.client.gui.widgets.ComboBoxWidget;
import _959.server_waypoint.common.client.gui.widgets.TreeViewWidget;
import _959.server_waypoint.common.util.XaeroMinimapHelper;
import dev.isxander.controlify.api.action.ActionAccessor;
import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.screenop.ScreenBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.api.screenop.SnapPoint;
import dev.isxander.controlify.api.screenop.VirtualMouseMode;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonInfo;

final class ServerWaypointScreenBehaviour implements ScreenBehaviour {
    private static final Method PRIMARY_BUTTON_METHOD = findMethod(AbstractWaypointPropertiesScreen.class, "primaryButton");
    private static final Field NAME_EDIT_BOX_FIELD = findField(AbstractWaypointPropertiesScreen.class, "nameEditBox");
    private static final Field MANAGER_ADD_BTN_FIELD = findField(WaypointManagerScreen.class, "addWaypointButton");
    private static final Field MANAGER_SEARCH_FIELD = findField(WaypointManagerScreen.class, "searchField");
    private static final Method TREE_VISIBLE_COUNT_METHOD = findMethod(TreeViewWidget.class, "visibleEntryCount");
    private static final Method TREE_ROW_HEIGHT_METHOD = findMethod(TreeViewWidget.class, "getRowHeight");
    private static final Method ADD_DESTINATION_METHOD = findMethod(WaypointAddScreen.class, "destination");
    private static final Field ADD_LIST_NAME_FIELD = findField(WaypointAddScreen.class, "listNameField");
    private static final Field ADD_DIMENSION_FIELD = findField(WaypointAddScreen.class, "dimensionField");
    private static final Field ADD_PENDING_FIELD = findField(WaypointAddScreen.class, "pendingAdd");
    private static final Method PENDING_ADD_ACTIVE_METHOD = findPendingAddMethod();

    private final ScreenContext<? extends Screen> context;
    private final Screen screen;
    private String submittedTargetSetId;
    private String submittedDimensionName;
    private String submittedWaypointName;

    ServerWaypointScreenBehaviour(ScreenContext<? extends Screen> context) {
        this.context = context;
        this.screen = context.screen();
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

    private static Method findPendingAddMethod() {
        try {
            Class<?> pendingCls = Class.forName("_959.server_waypoint.common.client.gui.screens.PendingAdd");
            Method m = pendingCls.getDeclaredMethod("pending");
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException e) {
            ControllerQolEntrypoint.LOGGER.warn("Could not reflect PendingAdd.pending()", e);
            return null;
        }
    }

    @Override
    public void onScreenActiveChanged(boolean active) {
        if (active) {
            // ENABLED restores native CursorClickBehaviour (A left-click / X right-click) AND right-stick scrolling!
            context.virtualMouse().setMode(VirtualMouseMode.ENABLED);
            submittedTargetSetId = null;
            submittedDimensionName = null;
            submittedWaypointName = null;
        } else if (submittedTargetSetId != null) {
            String targetSet = submittedTargetSetId;
            String dimName = submittedDimensionName;
            String wpName = submittedWaypointName;
            submittedTargetSetId = null;
            submittedDimensionName = null;
            submittedWaypointName = null;
            XaeroWaypointFocusTracker.recordAddedWaypoint(targetSet, wpName);
            if (FabricLoader.getInstance().isModLoaded("xaerominimap")) {
                XaeroMinimapSetActivator.activateSetIfPresent(dimName, targetSet);
            }
        }
    }

    @Override
    public void update(float partialTick, Runnable next) {
        if (isPendingAddActive()) {
            captureAddSubmissionCandidate();
        }
        next.run();
    }

    @Override
    public void onWidgetRebuild(Runnable next) {
        next.run();
    }

    @Override
    public void collectSnapPoints(Consumer<SnapPoint> consumer, Runnable next) {
        for (AbstractWidget w : collectAllWidgets()) {
            if (!w.isVisible() || w.getWidth() <= 0 || w.getHeight() <= 0) {
                continue;
            }
            if (w instanceof TreeViewWidget<?> tree && emitTreeRowSnapPoints(tree, consumer)) {
                continue;
            }
            int cx = w.getX() + w.getWidth() / 2;
            int cy = w.getY() + w.getHeight() / 2;
            int range = Math.max(8, Math.min(20, Math.min(w.getWidth(), w.getHeight()) / 2));
            consumer.accept(new SnapPoint(cx, cy, range));
        }
        next.run();
    }

    private static boolean emitTreeRowSnapPoints(TreeViewWidget<?> tree, Consumer<SnapPoint> consumer) {
        if (TREE_VISIBLE_COUNT_METHOD == null || TREE_ROW_HEIGHT_METHOD == null) {
            return false;
        }
        try {
            int rowCount = (int) TREE_VISIBLE_COUNT_METHOD.invoke(tree);
            int rowH = (int) TREE_ROW_HEIGHT_METHOD.invoke(tree);
            if (rowCount <= 0 || rowH <= 0) {
                return false;
            }
            int minY = tree.getY() + 4;
            int maxY = tree.getY() + tree.getHeight() - 4;
            double scrollY = tree.getScrollY();
            int snapX = tree.getX() + Math.min(72, Math.max(24, tree.getWidth() / 3));
            int snapRange = Math.max(6, Math.min(12, rowH / 2 - 1));
            boolean emitted = false;
            for (int i = 0; i < rowCount; i++) {
                int cy = (int) Math.round(tree.getY() + i * rowH - scrollY + rowH / 2.0);
                if (cy >= minY && cy <= maxY) {
                    consumer.accept(new SnapPoint(snapX, cy, snapRange));
                    emitted = true;
                }
            }
            return emitted;
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    @Override
    public void handleInteraction(Controller controller, Runnable next) {
        if (!context.isVirtualMouseEnabled()) {
            next.run();
            return;
        }

        // Start: Confirm / Save on Add & Edit Waypoint screens
        AbstractButton primary = getPrimaryButton();
        if (primary != null
                && primary.isVisible()
                && primary.isActive()
                && ControlifyActions.GUI_DONE.on(controller).pulse().consumeAllPulses()) {
            captureAddSubmissionCandidate();
            primary.onPress(new MouseButtonInfo(1, 0));
            context.playClickSound();
            context.playNavigationHaptic(controller);
            return;
        }

        // WaypointManagerScreen shortcuts: Y = New Waypoint, RS = Search virtual keyboard
        if (screen instanceof WaypointManagerScreen) {
            AbstractButton addBtn = getManagerAddButton();
            if (addBtn != null
                    && addBtn.isVisible()
                    && addBtn.isActive()
                    && ControlifyActions.VMOUSE_SHIFT_CLICK.on(controller).pulse().consumeAllPulses()) {
                addBtn.onPress(new MouseButtonInfo(1, 0));
                context.playClickSound();
                context.playNavigationHaptic(controller);
                return;
            }
            if (consumeRsAction(controller)) {
                EditBox searchBox = findManagerSearchEditBox();
                if (searchBox != null && searchBox.isVisible() && searchBox.isActive()) {
                    focusAndOpenKeyboard(controller, searchBox);
                }
                return;
            }
        } else if (screen instanceof AbstractWaypointPropertiesScreen) {
            // RS on Add/Edit Waypoint screen: instant jump to Name textbox + open virtual keyboard from anywhere!
            if (consumeRsAction(controller)) {
                EditBox nameBox = getPropertiesNameBox();
                if (nameBox != null && nameBox.isVisible() && nameBox.isActive()) {
                    focusAndOpenKeyboard(controller, nameBox);
                }
                return;
            }
        }

        // A (VMOUSE_LCLICK):
        // 1) If cursor is hovering ANY EditBox/TranslucentTextField -> focus & open virtual keyboard!
        // 2) If cursor is NOT hovering any interactive widget and an EditBox (e.g. pre-focused Name field) is focused -> open virtual keyboard!
        // 3) Otherwise fall through untouched so CursorClickBehaviour clicks buttons/dropdowns/color pickers natively!
        Minecraft mc = Minecraft.getInstance();
        double mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double my = mc.mouseHandler.getScaledYPos(mc.getWindow());
        EditBox keyboardTarget = resolveKeyboardTargetOnLeftClick(mx, my);
        if (keyboardTarget != null && ControlifyActions.VMOUSE_LCLICK.on(controller).pulse().consumeAllPulses()) {
            focusAndOpenKeyboard(controller, keyboardTarget);
            return;
        }

        if (primary != null
                && primary.isVisible()
                && primary.isActive()
                && isHovered(primary, mx, my)
                && ControlifyActions.VMOUSE_LCLICK.on(controller).latch().isLatchActive()) {
            captureAddSubmissionCandidate();
        }

        next.run();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, float partialTick, Controller controller, Runnable next) {
        next.run();
        if (MinecraftUtil.getScreen() != screen || !GuideOverlayHelper.shouldRenderGuides(context, controller)) {
            return;
        }
        ActionAccessor rsAction = ControllerQolActions.SCREEN_RS_ACTION != null
                ? ControllerQolActions.SCREEN_RS_ACTION
                : ControlifyActions.INV_SWAP_OFFHAND;

        AbstractButton primary = getPrimaryButton();
        if (primary != null && primary.isVisible() && primary.isActive()) {
            GuideOverlayHelper.drawWidgetBadge(graphics, primary, ControlifyActions.GUI_DONE, GuideOverlayHelper.BadgeSide.LEFT);
        }
        if (screen instanceof AbstractWaypointPropertiesScreen) {
            EditBox nameBox = getPropertiesNameBox();
            if (nameBox != null && nameBox.isVisible() && nameBox.isActive()) {
                GuideOverlayHelper.drawWidgetBadge(graphics, nameBox, rsAction, GuideOverlayHelper.BadgeSide.RIGHT);
            }
        } else if (screen instanceof WaypointManagerScreen) {
            AbstractButton addBtn = getManagerAddButton();
            if (addBtn != null && addBtn.isVisible() && addBtn.isActive()) {
                GuideOverlayHelper.drawWidgetBadge(graphics, addBtn, ControlifyActions.VMOUSE_SHIFT_CLICK, GuideOverlayHelper.BadgeSide.RIGHT);
            }
            EditBox searchBox = findManagerSearchEditBox();
            if (searchBox != null && searchBox.isVisible() && searchBox.isActive()) {
                GuideOverlayHelper.drawWidgetBadge(graphics, searchBox, rsAction, GuideOverlayHelper.BadgeSide.RIGHT);
            }
        }

        GuideOverlayHelper.drawCornerGuides(
                graphics,
                List.of(GuideOverlayHelper.GuideEntry.of(ControlifyActions.GUI_BACK, "返回")),
                List.of(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_LCLICK, "输入 / 选择")),
                8,
                8,
                6);
    }

    private void focusAndOpenKeyboard(Controller controller, EditBox target) {
        screen.setFocused(target);
        target.setFocused(true);
        context.tryOpenKeyboard(controller, target);
        context.playClickSound();
        context.playNavigationHaptic(controller);
    }

    private EditBox resolveKeyboardTargetOnLeftClick(double mx, double my) {
        List<AbstractWidget> widgets = collectAllWidgets();
        for (AbstractWidget w : widgets) {
            if (w instanceof EditBox eb && eb.isVisible() && eb.isActive() && isHovered(eb, mx, my)) {
                return eb;
            }
        }
        for (AbstractWidget w : widgets) {
            if (w.isVisible() && w.isActive() && isHovered(w, mx, my)) {
                return null;
            }
        }
        return findFocusedEditBox(widgets);
    }

    private EditBox findFocusedEditBox(List<AbstractWidget> widgets) {
        if (screen.getFocused() instanceof EditBox eb && eb.isVisible() && eb.isActive()) {
            return eb;
        }
        for (AbstractWidget w : widgets) {
            if (w instanceof EditBox eb && eb.isFocused() && eb.isVisible() && eb.isActive()) {
                return eb;
            }
        }
        return null;
    }

    private List<AbstractWidget> collectAllWidgets() {
        List<AbstractWidget> result = new ArrayList<>();
        Set<GuiEventListener> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<GuiEventListener> queue = new ArrayDeque<>(screen.children());
        while (!queue.isEmpty()) {
            GuiEventListener elem = queue.removeFirst();
            if (!seen.add(elem)) {
                continue;
            }
            if (elem instanceof AbstractWidget w) {
                result.add(w);
            }
            if (elem instanceof ContainerEventHandler container) {
                queue.addAll(container.children());
            }
        }
        return result;
    }

    private static boolean isHovered(AbstractWidget w, double mx, double my) {
        return mx >= w.getX() && mx < w.getX() + w.getWidth() && my >= w.getY() && my < w.getY() + w.getHeight();
    }

    private static boolean consumeRsAction(Controller controller) {
        boolean fired = false;
        if (ControllerQolActions.SCREEN_RS_ACTION != null
                && ControllerQolActions.SCREEN_RS_ACTION.on(controller).pulse().consumeAllPulses()) {
            fired = true;
        }
        if (ControlifyActions.INV_SWAP_OFFHAND.on(controller).pulse().consumeAllPulses()) {
            fired = true;
        }
        return fired;
    }

    private AbstractButton getPrimaryButton() {
        if (!(screen instanceof AbstractWaypointPropertiesScreen) || PRIMARY_BUTTON_METHOD == null) {
            return null;
        }
        try {
            Object btn = PRIMARY_BUTTON_METHOD.invoke(screen);
            if (btn instanceof AbstractButton ab) {
                return ab;
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return null;
    }

    private boolean isPendingAddActive() {
        if (!(screen instanceof WaypointAddScreen) || ADD_PENDING_FIELD == null || PENDING_ADD_ACTIVE_METHOD == null) {
            return false;
        }
        try {
            Object pendingObj = ADD_PENDING_FIELD.get(screen);
            return pendingObj != null && Boolean.TRUE.equals(PENDING_ADD_ACTIVE_METHOD.invoke(pendingObj));
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    private void captureAddSubmissionCandidate() {
        if (!(screen instanceof WaypointAddScreen)) {
            return;
        }
        try {
            EditBox nameBox = getPropertiesNameBox();
            String wpName = nameBox != null ? nameBox.getValue() : null;
            if (wpName == null || wpName.isBlank()) {
                return;
            }
            ClientWaypointSelection sel = ADD_DESTINATION_METHOD != null
                    ? (ClientWaypointSelection) ADD_DESTINATION_METHOD.invoke(screen)
                    : null;
            ComboBoxWidget listWidget = ADD_LIST_NAME_FIELD != null
                    ? (ComboBoxWidget) ADD_LIST_NAME_FIELD.get(screen)
                    : null;
            ComboBoxWidget dimWidget = ADD_DIMENSION_FIELD != null
                    ? (ComboBoxWidget) ADD_DIMENSION_FIELD.get(screen)
                    : null;

            String rawList = listWidget != null ? listWidget.getValue() : (sel != null ? sel.listIdentifier() : null);
            String effectiveList = (rawList == null || rawList.isBlank())
                    ? XaeroWaypointFocusTracker.DEFAULT_SET_ID
                    : rawList.trim();

            String dimName = dimWidget != null ? dimWidget.getResolvedValue() : null;
            if ((dimName == null || dimName.isBlank()) && sel != null) {
                dimName = sel.dimensionName();
            }

            ClientWaypointSource src = sel != null ? sel.source() : ClientWaypointSource.SHARED;
            String targetSetId;
            if (src == ClientWaypointSource.SHARED) {
                targetSetId = XaeroMinimapHelper.getSyncedWaypointSetName(effectiveList);
            } else if (src == ClientWaypointSource.LOCAL) {
                targetSetId = effectiveList;
            } else {
                targetSetId = null;
            }

            if (targetSetId != null && !targetSetId.isBlank()) {
                submittedTargetSetId = targetSetId;
                submittedDimensionName = dimName;
                submittedWaypointName = wpName.trim();
            }
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private EditBox getPropertiesNameBox() {
        if (!(screen instanceof AbstractWaypointPropertiesScreen) || NAME_EDIT_BOX_FIELD == null) {
            return null;
        }
        try {
            Object box = NAME_EDIT_BOX_FIELD.get(screen);
            if (box instanceof EditBox eb) {
                return eb;
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return null;
    }

    private AbstractButton getManagerAddButton() {
        if (!(screen instanceof WaypointManagerScreen) || MANAGER_ADD_BTN_FIELD == null) {
            return null;
        }
        try {
            Object btn = MANAGER_ADD_BTN_FIELD.get(screen);
            if (btn instanceof AbstractButton ab) {
                return ab;
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return null;
    }

    private EditBox findManagerSearchEditBox() {
        if (!(screen instanceof WaypointManagerScreen) || MANAGER_SEARCH_FIELD == null) {
            return null;
        }
        try {
            Object searchObj = MANAGER_SEARCH_FIELD.get(screen);
            if (searchObj instanceof EditBox eb) {
                return eb;
            }
            if (searchObj instanceof ContainerEventHandler container) {
                for (GuiEventListener child : container.children()) {
                    if (child instanceof EditBox eb) {
                        return eb;
                    }
                }
            }
            if (searchObj != null) {
                for (Field f : searchObj.getClass().getDeclaredFields()) {
                    if (EditBox.class.isAssignableFrom(f.getType())) {
                        f.setAccessible(true);
                        Object inner = f.get(searchObj);
                        if (inner instanceof EditBox eb) {
                            return eb;
                        }
                    }
                }
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return null;
    }
}
