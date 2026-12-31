package com.zuretz.controllerqol;

import dev.isxander.controlify.api.action.ActionAccessor;
import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.gui.ButtonGuidePredicate;
import dev.isxander.controlify.api.screenop.ScreenBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.api.screenop.SnapPoint;
import dev.isxander.controlify.api.screenop.VirtualMouseMode;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.input.MouseButtonInfo;
import xaero.common.gui.GuiWaypointSets;
import xaero.common.gui.GuiWaypoints;
import xaero.common.minimap.waypoints.Waypoint;
import xaero.hud.minimap.waypoint.set.WaypointSet;
import xaero.hud.minimap.world.MinimapWorld;
import xaero.lib.client.gui.widget.dropdown.DropDownWidget;

final class XaeroWaypointsBehaviour implements ScreenBehaviour {
    private static final int DROPDOWN_SNAP_RANGE = 5;

    private static final Field LIST_FIELD = findField(GuiWaypoints.class, "list");
    private static final Field SELECTED_SET_FIELD = findField(GuiWaypoints.class, "selectedListSet");
    private static final Field SHIFT_SELECT_FIRST_FIELD = findField(GuiWaypoints.class, "shiftSelectFirst");
    private static final Field WAYPOINTS_SORTED_FIELD = findField(GuiWaypoints.class, "waypointsSorted");
    private static final Field THIRD_PARTY_SORTED_FIELD = findField(GuiWaypoints.class, "thirdPartyWaypointsSorted");
    private static final Field TELEPORT_BTN_FIELD = findField(GuiWaypoints.class, "teleportButton");
    private static final Field EDIT_BTN_FIELD = findField(GuiWaypoints.class, "editButton");
    private static final Field DISABLE_BTN_FIELD = findField(GuiWaypoints.class, "disableEnableButton");
    private static final Field DELETE_BTN_FIELD = findField(GuiWaypoints.class, "deleteButton");
    private static final Field CLEAR_BTN_FIELD = findField(GuiWaypoints.class, "clearButton");
    private static final Field SHARE_BTN_FIELD = findField(GuiWaypoints.class, "shareButton");
    private static final Field SETS_DD_FIELD = findField(GuiWaypoints.class, "setsDD");
    private static final Field WORLDS_DD_FIELD = findField(GuiWaypoints.class, "worldsDD");
    private static final Field FILTER_BOX_FIELD = findField(GuiWaypoints.class, "filterBox");
    private static final Field DISPLAYED_WORLD_FIELD = findField(GuiWaypoints.class, "displayedWorld");
    private static final Field SETS_FIELD = findField(GuiWaypoints.class, "sets");
    private static final Method UPDATE_BUTTONS_METHOD = findMethod(GuiWaypoints.class, "updateButtons");
    private static final Method UPDATE_SORTED_LIST_METHOD = findMethod(GuiWaypoints.class, "updateSortedList");
    private static final Method IS_FILTERING_METHOD = findMethod(GuiWaypoints.class, "isFiltering");
    private static final Method ENSURE_VISIBLE_METHOD = findListMethod("ensureVisible", int.class);
    private static final Method LIST_GET_ENTRY_AT_METHOD = findListMethod("getEntryAt", double.class, double.class);
    private static final Method LIST_RECREATE_ENTRIES_METHOD = findListMethod("recreateEntries");
    private static final Method LIST_SET_SELECTED_METHOD = findListSetSelectedMethod();
    private static final Method SCROLL_BAR_X_METHOD = findMethod(AbstractSelectionList.class, "scrollBarX");

    private final ScreenContext<? extends GuiWaypoints> context;
    private final GuiWaypoints screen;

    private double dpadAnchorX;
    private double dpadAnchorY;
    private boolean dpadAnchorPending;
    private boolean dpadSelectionActive;
    private String lastObservedSetId;
    private int lastObservedSetSize = -1;

    XaeroWaypointsBehaviour(ScreenContext<? extends GuiWaypoints> context) {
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

    private static Method findListMethod(String name, Class<?>... params) {
        try {
            Class<?> listClass = Class.forName("xaero.common.gui.GuiWaypoints$List");
            Method m = listClass.getDeclaredMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException e) {
            ControllerQolEntrypoint.LOGGER.warn("Could not reflect GuiWaypoints$List.{}", name, e);
            return null;
        }
    }

    private static Method findListSetSelectedMethod() {
        try {
            Class<?> listClass = Class.forName("xaero.common.gui.GuiWaypoints$List");
            Class<?> entryClass = Class.forName("xaero.common.gui.GuiWaypoints$List$WaypointEntry");
            Method m = listClass.getDeclaredMethod("setSelected", entryClass);
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException e) {
            ControllerQolEntrypoint.LOGGER.warn("Could not reflect GuiWaypoints$List.setSelected(WaypointEntry)", e);
            return null;
        }
    }

    @Override
    public void onScreenActiveChanged(boolean active) {
        if (active) {
            // ENABLED ensures both virtual mouse clicks AND right-stick list scrolling work natively!
            context.virtualMouse().setMode(VirtualMouseMode.ENABLED);
        }
    }

    @Override
    public void onWidgetRebuild(Runnable next) {
        next.run();
        syncActiveSetAndPendingFocus();
        ensureInitialSelection();
        attachNativeButtonGuides();
    }

    @Override
    public void update(float partialTick, Runnable next) {
        next.run();
        refreshIfUnderlyingWaypointSetChanged();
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
        next.run();
    }

    @Override
    public void handleNavigation(Controller controller, Runnable next) {
        if (context.isVirtualMouseEnabled() && findOpenDropdown() == null) {
            // Registered at priority 110 (> 100), so we intercept D-Pad Up / Down BEFORE
            // CursorMovementBehaviour consumes VMOUSE_SNAP_UP / VMOUSE_SNAP_DOWN!
            boolean movedUp = ControlifyActions.VMOUSE_SNAP_UP.on(controller).pulse().consumeAllPulses();
            boolean movedDown = ControlifyActions.VMOUSE_SNAP_DOWN.on(controller).pulse().consumeAllPulses();
            if (movedUp || movedDown) {
                stepWaypointSelection(movedDown ? 1 : -1, controller);
                dpadSelectionActive = true;
                dpadAnchorPending = true;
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
            ControlifyActions.VMOUSE_SHIFT_CLICK.on(controller).pulse().consumeAllPulses();
            ControlifyActions.VMOUSE_RCLICK.on(controller).pulse().consumeAllPulses();
            ControlifyActions.VMOUSE_PAGE_PREV.on(controller).pulse().consumeAllPulses();
            ControlifyActions.VMOUSE_PAGE_NEXT.on(controller).pulse().consumeAllPulses();
            ControlifyActions.VMOUSE_PAGE_UP.on(controller).pulse().consumeAllPulses();
            ControlifyActions.VMOUSE_PAGE_DOWN.on(controller).pulse().consumeAllPulses();
            ControlifyActions.GUI_DONE.on(controller).pulse().consumeAllPulses();
            consumeRsAction(controller);
            context.virtualMouse().emulateClicks(controller);
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        double mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double my = mc.mouseHandler.getScaledYPos(mc.getWindow());
        if (dpadAnchorPending) {
            dpadAnchorX = mx;
            dpadAnchorY = my;
            dpadAnchorPending = false;
        } else if (dpadSelectionActive && Math.hypot(mx - dpadAnchorX, my - dpadAnchorY) > 6.0) {
            dpadSelectionActive = false;
        }

        // LB / RB: switch waypoint set (personal <-> server shared sw␟gui.xaero_default), excluding trailing "Create Set" option
        if (ControlifyActions.VMOUSE_PAGE_PREV.on(controller).pulse().consumeAllPulses()) {
            cycleSetsDropdown(-1, controller);
            return;
        }
        if (ControlifyActions.VMOUSE_PAGE_NEXT.on(controller).pulse().consumeAllPulses()) {
            cycleSetsDropdown(1, controller);
            return;
        }

        // LT / RT: switch dimension / world dropdown
        if (ControlifyActions.VMOUSE_PAGE_UP.on(controller).pulse().consumeAllPulses()) {
            cycleDropdown(getDropdown(WORLDS_DD_FIELD), -1, controller);
            return;
        }
        if (ControlifyActions.VMOUSE_PAGE_DOWN.on(controller).pulse().consumeAllPulses()) {
            cycleDropdown(getDropdown(WORLDS_DD_FIELD), 1, controller);
            return;
        }

        // RS (R3): focus search filter box and open Controlify virtual keyboard (via ANY_SCREEN layer!)
        if (consumeRsAction(controller)) {
            EditBox filter = getFilterBox();
            if (filter != null && filter.isVisible() && filter.isActive()) {
                screen.setFocused(filter);
                filter.setFocused(true);
                context.tryOpenKeyboard(controller, filter);
                context.playClickSound();
                context.playNavigationHaptic(controller);
            }
            return;
        }

        // Start: instant Teleport to selected waypoint
        Button tpBtn = getButton(TELEPORT_BTN_FIELD);
        if (tpBtn != null
                && tpBtn.isActive()
                && ControlifyActions.GUI_DONE.on(controller).pulse().consumeAllPulses()) {
            tpBtn.onPress(new MouseButtonInfo(1, 0));
            context.playClickSound();
            context.playNavigationHaptic(controller);
            return;
        }

        // Y: Add / Edit waypoint
        if (ControlifyActions.VMOUSE_SHIFT_CLICK.on(controller).pulse().consumeAllPulses()) {
            Button editBtn = getButton(EDIT_BTN_FIELD);
            if (editBtn != null && editBtn.isActive()) {
                editBtn.onPress(new MouseButtonInfo(1, 0));
                context.playClickSound();
                context.playNavigationHaptic(controller);
            }
            return;
        }

        // X: Enable / Disable selected waypoint
        if (ControlifyActions.VMOUSE_RCLICK.on(controller).pulse().consumeAllPulses()) {
            Button disBtn = getButton(DISABLE_BTN_FIELD);
            if (disBtn != null && disBtn.isActive()) {
                disBtn.onPress(new MouseButtonInfo(1, 0));
                context.playClickSound();
                context.playNavigationHaptic(controller);
            }
            return;
        }

        // A (VMOUSE_LCLICK):
        // 1) Hovering filterBox -> focus & open virtual keyboard
        // 2) Hovering any non-list button/dropdown -> fall through so CursorClickBehaviour clicks it natively
        // 3) Hovering a waypoint row in GuiWaypoints$List ->
        //      - If cursor moved to a different row (!dpadSelectionActive && !isSingleSelected(hoveredEntry)),
        //        SELECT that row immediately!
        //      - If pressing A again on the ALREADY-selected row (or pressing A right after selecting via D-Pad),
        //        trigger Teleport if active (never deselect back to empty/0)!
        // 4) Hovering list scrollbar -> fall through so scrollbar dragging works natively
        // 5) Empty space -> trigger Teleport if active
        EditBox filter = getFilterBox();
        if (filter != null && filter.isVisible() && filter.isActive() && isWidgetHovered(filter, mx, my)) {
            if (ControlifyActions.VMOUSE_LCLICK.on(controller).pulse().consumeAllPulses()) {
                screen.setFocused(filter);
                filter.setFocused(true);
                context.tryOpenKeyboard(controller, filter);
                context.playClickSound();
                return;
            }
        } else if (!isCursorOverNonListWidget(mx, my)) {
            int hoveredEntry = getHoveredEntryIndex(mx, my);
            if (hoveredEntry >= 0) {
                if (ControlifyActions.VMOUSE_LCLICK.on(controller).pulse().consumeAllPulses()) {
                    if (!dpadSelectionActive && !isSingleSelected(hoveredEntry)) {
                        selectSingleWaypoint(hoveredEntry, false);
                        context.playClickSound();
                        context.playNavigationHaptic(controller);
                    } else if (tpBtn != null && tpBtn.isActive()) {
                        tpBtn.onPress(new MouseButtonInfo(1, 0));
                        context.playClickSound();
                        context.playNavigationHaptic(controller);
                    } else if (!isSingleSelected(hoveredEntry)) {
                        selectSingleWaypoint(hoveredEntry, false);
                        context.playClickSound();
                        context.playNavigationHaptic(controller);
                    }
                    return;
                }
            } else if (!isCursorOverListScrollbar(mx, my)
                    && ControlifyActions.VMOUSE_LCLICK.on(controller).pulse().consumeAllPulses()) {
                if (tpBtn != null && tpBtn.isActive()) {
                    tpBtn.onPress(new MouseButtonInfo(1, 0));
                    context.playClickSound();
                    context.playNavigationHaptic(controller);
                }
                return;
            }
        }

        // Otherwise let CursorClickBehaviour (-100) click whatever button, dropdown, or scrollbar the cursor is hovering!
        next.run();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, float partialTick, Controller controller, Runnable next) {
        next.run();
        if (MinecraftUtil.getScreen() != screen || !GuideOverlayHelper.shouldRenderGuides(context, controller)) {
            return;
        }

        DropDownWidget openDD = findOpenDropdown();
        if (openDD != null) {
            GuideOverlayHelper.drawCornerGuides(
                    graphics,
                    List.of(GuideOverlayHelper.GuideEntry.of(ControlifyActions.GUI_BACK, "关闭下拉框")),
                    List.of(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_LCLICK, "选择")),
                    8,
                    8,
                    6);
            return;
        }

        // On-widget badges directly beside setsDD ([LB] [Waypoint Set] [RB]) when more than 1 real set exists
        DropDownWidget setsDD = getDropdown(SETS_DD_FIELD);
        int realSetCount = setsDD != null ? setsDD.size() - 1 : 0;
        if (setsDD != null && setsDD.isVisible() && realSetCount > 1) {
            GuideOverlayHelper.drawWidgetBadge(graphics, setsDD, ControlifyActions.VMOUSE_PAGE_PREV, GuideOverlayHelper.BadgeSide.LEFT);
            GuideOverlayHelper.drawWidgetBadge(graphics, setsDD, ControlifyActions.VMOUSE_PAGE_NEXT, GuideOverlayHelper.BadgeSide.RIGHT);
        }
        // [LT/RT] centered cleanly ABOVE worldsDD so it never overlaps containersDD or Clear button!
        DropDownWidget worldsDD = getDropdown(WORLDS_DD_FIELD);
        if (worldsDD != null && worldsDD.isVisible() && worldsDD.size() > 1) {
            GuideOverlayHelper.drawDualAboveBadge(
                    graphics, worldsDD, ControlifyActions.VMOUSE_PAGE_UP, ControlifyActions.VMOUSE_PAGE_DOWN);
        }

        // [RS] placed on LEFT of filterBox so it never overlaps setsDD's [LB] badge!
        EditBox filter = getFilterBox();
        if (filter != null && filter.isVisible()) {
            ActionAccessor rsAction = ControllerQolActions.SCREEN_RS_ACTION != null
                    ? ControllerQolActions.SCREEN_RS_ACTION
                    : ControlifyActions.INV_SWAP_OFFHAND;
            GuideOverlayHelper.drawWidgetBadge(graphics, filter, rsAction, GuideOverlayHelper.BadgeSide.LEFT);
        }

        List<GuideOverlayHelper.GuideEntry> leftGuides = List.of(
                GuideOverlayHelper.GuideEntry.ofTwo(ControlifyActions.VMOUSE_SNAP_UP, ControlifyActions.VMOUSE_SNAP_DOWN, "选择路径点")
        );
        List<GuideOverlayHelper.GuideEntry> rightGuides = List.of();
        if (setsDD != null && setsDD.isVisible() && realSetCount > 1) {
            MinimapWorld world = getDisplayedWorld();
            boolean isShared = world != null && XaeroWaypointFocusTracker.isSyncedSetId(world.getCurrentWaypointSetId());
            String setLabel = isShared ? "切换分组 (当前:全服共享)" : "切换分组 (当前:个人本地)";
            rightGuides = List.of(
                    GuideOverlayHelper.GuideEntry.ofTwo(ControlifyActions.VMOUSE_PAGE_PREV, ControlifyActions.VMOUSE_PAGE_NEXT, setLabel)
            );
        }
        GuideOverlayHelper.drawCornerGuides(graphics, leftGuides, rightGuides, 8, 8, 6);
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

    private static boolean isWidgetHovered(AbstractWidget w, double mx, double my) {
        return mx >= w.getX() && mx < w.getX() + w.getWidth() && my >= w.getY() && my < w.getY() + w.getHeight();
    }

    private void attachNativeButtonGuides() {
        Button tpBtn = getButton(TELEPORT_BTN_FIELD);
        Button editBtn = getButton(EDIT_BTN_FIELD);
        Button disBtn = getButton(DISABLE_BTN_FIELD);
        Button doneBtn = findDoneButton();

        GuideOverlayHelper.attachTextButtonGuide(context, tpBtn, ControlifyActions.VMOUSE_LCLICK, AbstractWidget::isActive);
        GuideOverlayHelper.attachTextButtonGuide(context, editBtn, ControlifyActions.VMOUSE_SHIFT_CLICK, AbstractWidget::isActive);
        GuideOverlayHelper.attachTextButtonGuide(context, disBtn, ControlifyActions.VMOUSE_RCLICK, AbstractWidget::isActive);
        GuideOverlayHelper.attachTextButtonGuide(context, doneBtn, ControlifyActions.GUI_BACK, ButtonGuidePredicate.always());
    }

    private Button findDoneButton() {
        Button tp = getButton(TELEPORT_BTN_FIELD);
        Button edit = getButton(EDIT_BTN_FIELD);
        Button dis = getButton(DISABLE_BTN_FIELD);
        Button del = getButton(DELETE_BTN_FIELD);
        Button clr = getButton(CLEAR_BTN_FIELD);
        Button shr = getButton(SHARE_BTN_FIELD);
        for (GuiEventListener child : screen.children()) {
            if (child instanceof Button b
                    && b != tp && b != edit && b != dis && b != del && b != clr && b != shr
                    && b.getWidth() >= 180
                    && b.getY() >= screen.height - 40) {
                return b;
            }
        }
        return null;
    }

    private void ensureInitialSelection() {
        int count = getTotalWaypointCount();
        ConcurrentSkipListSet<Integer> selected = getSelectedSet();
        if (count > 0 && selected != null && selected.isEmpty()) {
            selectSingleWaypoint(0, false);
        }
    }

    private boolean isSingleSelected(int index) {
        ConcurrentSkipListSet<Integer> selected = getSelectedSet();
        return selected != null && selected.size() == 1 && selected.contains(index);
    }

    private void selectSingleWaypoint(int index, boolean ensureVisible) {
        int count = getTotalWaypointCount();
        ConcurrentSkipListSet<Integer> selected = getSelectedSet();
        if (selected == null || index < 0 || index >= count) {
            return;
        }
        selected.clear();
        Object listObj = getListObject();
        boolean syncedViaList = false;
        if (listObj instanceof ObjectSelectionList<?> selList) {
            if (selList.children().size() != count && LIST_RECREATE_ENTRIES_METHOD != null) {
                try {
                    LIST_RECREATE_ENTRIES_METHOD.invoke(listObj);
                } catch (ReflectiveOperationException ignored) {
                }
            }
            List<?> entries = selList.children();
            if (index < entries.size() && LIST_SET_SELECTED_METHOD != null) {
                try {
                    LIST_SET_SELECTED_METHOD.invoke(listObj, entries.get(index));
                    syncedViaList = selected.contains(index);
                } catch (ReflectiveOperationException ignored) {
                }
            }
            if (ensureVisible && index < selList.children().size()) {
                invokeEnsureVisible(index);
            }
        }
        if (!syncedViaList) {
            selected.clear();
            selected.add(index);
            if (SHIFT_SELECT_FIRST_FIELD != null) {
                try {
                    SHIFT_SELECT_FIRST_FIELD.setInt(screen, index);
                } catch (ReflectiveOperationException ignored) {
                }
            }
        }
        invokeUpdateButtons();
    }

    private void stepWaypointSelection(int delta, Controller controller) {
        int count = getTotalWaypointCount();
        ConcurrentSkipListSet<Integer> selected = getSelectedSet();
        if (count <= 0 || selected == null) {
            return;
        }
        int current = selected.isEmpty() ? -1 : selected.first();
        int nextIdx = ControllerQolMath.stepListIndex(current, delta, count);
        if (nextIdx >= 0 && nextIdx != current) {
            selectSingleWaypoint(nextIdx, true);
            context.playNavigationHaptic(controller);
        }
    }

    private void cycleSetsDropdown(int delta, Controller controller) {
        DropDownWidget dd = getDropdown(SETS_DD_FIELD);
        if (dd == null) {
            return;
        }
        // Xaero appends "gui.xaero_create_set" ("Create New Set") as the final dropdown item at size() - 1
        int realSetCount = dd.size() - 1;
        if (realSetCount <= 1) {
            return;
        }
        int current = Math.min(Math.max(0, dd.getSelected()), realSetCount - 1);
        int nextIdx = ControllerQolMath.cycleDropdownIndex(current, delta, realSetCount);
        if (nextIdx >= 0 && nextIdx != dd.getSelected()) {
            dd.selectId(nextIdx, true);
            recreateListEntriesIfNeeded();
            MinimapWorld world = getDisplayedWorld();
            if (world != null && world.getFullPath() != null) {
                XaeroWaypointFocusTracker.markWorldVisited(world.getFullPath().toString());
            }
            ensureInitialSelection();
            invokeUpdateButtons();
            context.playClickSound();
            context.playNavigationHaptic(controller);
        }
    }

    private void syncActiveSetAndPendingFocus() {
        MinimapWorld world = getDisplayedWorld();
        GuiWaypointSets sets = getWaypointSets();
        DropDownWidget setsDD = getDropdown(SETS_DD_FIELD);
        if (world == null || sets == null || setsDD == null) {
            return;
        }
        String worldKey = world.getFullPath() != null ? world.getFullPath().toString() : null;
        String pendingSetId = XaeroWaypointFocusTracker.consumePendingTargetSetId();
        String pendingWpName = XaeroWaypointFocusTracker.consumePendingWaypointName();
        if (pendingSetId != null) {
            XaeroWaypointFocusTracker.markWorldVisited(worldKey);
            selectSetInDropdownIfPresent(world, sets, setsDD, pendingSetId);
            if (pendingWpName != null) {
                selectWaypointByNameIfPresent(pendingWpName);
            }
            return;
        }

        WaypointSet syncedDefault = world.getWaypointSet(XaeroWaypointFocusTracker.SYNCED_DEFAULT_SET_ID);
        boolean hasSyncedDefault = syncedDefault != null && !syncedDefault.isEmpty();
        if (XaeroWaypointFocusTracker.shouldAutoPreferSyncedDefaultOnce(
                worldKey, world.getCurrentWaypointSetId(), hasSyncedDefault)) {
            selectSetInDropdownIfPresent(world, sets, setsDD, XaeroWaypointFocusTracker.SYNCED_DEFAULT_SET_ID);
        }
    }

    private void selectSetInDropdownIfPresent(
            MinimapWorld world, GuiWaypointSets sets, DropDownWidget setsDD, String targetSetId) {
        String[] options = sets.getOptions();
        if (options == null || options.length <= 1) {
            return;
        }
        int realSetCount = Math.min(options.length - 1, setsDD.size() - 1);
        for (int i = 0; i < realSetCount; i++) {
            if (targetSetId.equals(options[i])) {
                if (setsDD.getSelected() != i || !targetSetId.equals(world.getCurrentWaypointSetId())) {
                    setsDD.selectId(i, true);
                    recreateListEntriesIfNeeded();
                    invokeUpdateButtons();
                }
                return;
            }
        }
    }

    private void selectWaypointByNameIfPresent(String targetName) {
        if (WAYPOINTS_SORTED_FIELD == null || targetName == null || targetName.isEmpty()) {
            return;
        }
        try {
            List<?> list = (List<?>) WAYPOINTS_SORTED_FIELD.get(screen);
            if (list == null) {
                return;
            }
            for (int i = list.size() - 1; i >= 0; i--) {
                Object elem = list.get(i);
                if (elem instanceof Waypoint wp && XaeroWaypointFocusTracker.matchesWaypointName(wp.getName(), targetName)) {
                    selectSingleWaypoint(i, true);
                    return;
                }
            }
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private void refreshIfUnderlyingWaypointSetChanged() {
        if (XaeroWaypointFocusTracker.hasPendingFocus()) {
            syncActiveSetAndPendingFocus();
        }
        MinimapWorld world = getDisplayedWorld();
        if (world == null) {
            return;
        }
        WaypointSet currentSet = world.getCurrentWaypointSet();
        if (currentSet == null) {
            return;
        }
        String setId = currentSet.getName();
        int setSize = currentSet.size();
        if (!java.util.Objects.equals(lastObservedSetId, setId)) {
            lastObservedSetId = setId;
            lastObservedSetSize = setSize;
            return;
        }
        if (setSize != lastObservedSetSize) {
            lastObservedSetSize = setSize;
            if (!isScreenFiltering() && UPDATE_SORTED_LIST_METHOD != null) {
                try {
                    UPDATE_SORTED_LIST_METHOD.invoke(screen);
                    recreateListEntriesIfNeeded();
                    ensureInitialSelection();
                    invokeUpdateButtons();
                } catch (ReflectiveOperationException ignored) {
                }
            }
        }
    }

    private void recreateListEntriesIfNeeded() {
        Object listObj = getListObject();
        int count = getTotalWaypointCount();
        if (listObj instanceof ObjectSelectionList<?> selList
                && selList.children().size() != count
                && LIST_RECREATE_ENTRIES_METHOD != null) {
            try {
                LIST_RECREATE_ENTRIES_METHOD.invoke(listObj);
            } catch (ReflectiveOperationException ignored) {
            }
        }
    }

    private boolean isScreenFiltering() {
        if (IS_FILTERING_METHOD == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(IS_FILTERING_METHOD.invoke(screen));
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    private MinimapWorld getDisplayedWorld() {
        if (DISPLAYED_WORLD_FIELD == null) {
            return null;
        }
        try {
            return (MinimapWorld) DISPLAYED_WORLD_FIELD.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private GuiWaypointSets getWaypointSets() {
        if (SETS_FIELD == null) {
            return null;
        }
        try {
            return (GuiWaypointSets) SETS_FIELD.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private void cycleDropdown(DropDownWidget dd, int delta, Controller controller) {
        if (dd == null || dd.size() <= 1) {
            return;
        }
        int nextIdx = ControllerQolMath.cycleDropdownIndex(dd.getSelected(), delta, dd.size());
        if (nextIdx >= 0 && nextIdx != dd.getSelected()) {
            dd.selectId(nextIdx, true);
            ensureInitialSelection();
            context.playClickSound();
            context.playNavigationHaptic(controller);
        }
    }

    private int getHoveredEntryIndex(double mx, double my) {
        Object listObj = getListObject();
        if (listObj == null || LIST_GET_ENTRY_AT_METHOD == null) {
            return -1;
        }
        if (listObj instanceof AbstractWidget listWidget && !isWidgetHovered(listWidget, mx, my)) {
            return -1;
        }
        try {
            int count = getTotalWaypointCount();
            if (listObj instanceof ObjectSelectionList<?> selList
                    && selList.children().size() != count
                    && LIST_RECREATE_ENTRIES_METHOD != null) {
                LIST_RECREATE_ENTRIES_METHOD.invoke(listObj);
            }
            return (int) LIST_GET_ENTRY_AT_METHOD.invoke(listObj, mx, my);
        } catch (ReflectiveOperationException e) {
            return -1;
        }
    }

    private boolean isCursorOverListScrollbar(double mx, double my) {
        Object listObj = getListObject();
        if (!(listObj instanceof ObjectSelectionList<?> selList)
                || selList.maxScrollAmount() <= 0
                || !isWidgetHovered(selList, mx, my)
                || SCROLL_BAR_X_METHOD == null) {
            return false;
        }
        try {
            int sbX = (int) SCROLL_BAR_X_METHOD.invoke(selList);
            int sbW = Math.max(6, selList.scrollbarWidth());
            return mx >= sbX && mx < sbX + sbW;
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    private boolean isCursorOverNonListWidget(double mx, double my) {
        Object listObj = getListObject();
        for (GuiEventListener child : screen.children()) {
            if (child == listObj || child instanceof ObjectSelectionList<?>) {
                continue;
            }
            if (child instanceof AbstractWidget w && w.isVisible() && isWidgetHovered(w, mx, my)) {
                return true;
            }
        }
        return false;
    }

    private DropDownWidget findOpenDropdown() {
        for (GuiEventListener child : screen.children()) {
            if (child instanceof DropDownWidget dd && !dd.isClosed()) {
                return dd;
            }
        }
        return null;
    }

    private int getTotalWaypointCount() {
        int total = 0;
        try {
            if (WAYPOINTS_SORTED_FIELD != null) {
                List<?> list = (List<?>) WAYPOINTS_SORTED_FIELD.get(screen);
                if (list != null) {
                    total += list.size();
                }
            }
            if (THIRD_PARTY_SORTED_FIELD != null) {
                List<?> list = (List<?>) THIRD_PARTY_SORTED_FIELD.get(screen);
                if (list != null) {
                    total += list.size();
                }
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return total;
    }

    @SuppressWarnings("unchecked")
    private ConcurrentSkipListSet<Integer> getSelectedSet() {
        if (SELECTED_SET_FIELD == null) {
            return null;
        }
        try {
            return (ConcurrentSkipListSet<Integer>) SELECTED_SET_FIELD.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private Object getListObject() {
        if (LIST_FIELD == null) {
            return null;
        }
        try {
            return LIST_FIELD.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private void invokeUpdateButtons() {
        if (UPDATE_BUTTONS_METHOD != null) {
            try {
                UPDATE_BUTTONS_METHOD.invoke(screen);
            } catch (ReflectiveOperationException ignored) {
            }
        }
    }

    private void invokeEnsureVisible(int index) {
        Object listObj = getListObject();
        if (listObj != null && ENSURE_VISIBLE_METHOD != null) {
            try {
                ENSURE_VISIBLE_METHOD.invoke(listObj, index);
            } catch (ReflectiveOperationException ignored) {
            }
        }
    }

    private Button getButton(Field f) {
        if (f == null) {
            return null;
        }
        try {
            return (Button) f.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private DropDownWidget getDropdown(Field f) {
        if (f == null) {
            return null;
        }
        try {
            return (DropDownWidget) f.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private EditBox getFilterBox() {
        if (FILTER_BOX_FIELD == null) {
            return null;
        }
        try {
            return (EditBox) FILTER_BOX_FIELD.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
