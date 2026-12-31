package com.zuretz.controllerqol;

import dev.isxander.controlify.api.action.ActionAccessor;
import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.gui.keyboard.InputTarget;
import dev.isxander.controlify.api.gui.keyboard.KeyboardLayouts;
import dev.isxander.controlify.api.gui.keyboard.KeyboardPositioner;
import dev.isxander.controlify.api.screenop.ScreenBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.api.screenop.SnapPoint;
import dev.isxander.controlify.api.screenop.VirtualMouseMode;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.gui.keyboard.KeyboardOverlayScreen;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;

/**
 * Universal Controlify ScreenBehaviour for ALL MaLiLib GuiBase screens
 * (Litematica, Syncmatica, MiniHUD, and Tweakeroo):
 * - Full hierarchical snap points (buttons, checkboxes, sliders, text fields, list rows & inline row buttons, open dropdowns)
 * - Smooth right-stick list/dropdown scrolling + LT/RT fast half-page scrolling
 * - LB/RB top tab-bar switching with on-widget [LB] / [RB] badges
 * - R3 instant search bar focus + virtual keyboard (and Mobile Web Input)
 * - Clicking any MaLiLib text field automatically opens Controlify's KeyboardOverlayScreen
 * - Smart B-button back navigation (closes open dropdown / search bar / keybind capture before stepping to parent GUI)
 */
final class MalilibScreenBehaviour implements ScreenBehaviour {
    private static final int SNAP_RANGE_BUTTON = 12;
    private static final int SNAP_RANGE_ROW = 9;
    private static final int SNAP_RANGE_DROPDOWN = 6;

    private final ScreenContext<? extends Screen> context;
    private final Screen screen;
    private final TechControllerLogic.MalilibScrollPacer scrollPacer = new TechControllerLogic.MalilibScrollPacer();

    MalilibScreenBehaviour(ScreenContext<? extends Screen> context) {
        this.context = context;
        this.screen = context.screen();
    }

    @Override
    public void onScreenActiveChanged(boolean active) {
        if (active) {
            context.virtualMouse().setMode(VirtualMouseMode.ENABLED);
        } else {
            scrollPacer.reset();
        }
    }

    @Override
    public void update(float partialTick, Runnable next) {
        if (context.isVirtualMouseEnabled() && hasScrollableTarget()) {
            // Suppress Controlify's raw mouseScrolled momentum so our smooth right-stick pacer controls MaLiLib's scrollbar
            context.virtualMouse().preventScrollingThisTick();
        }
        next.run();
    }

    @Override
    public void handleNavigation(Controller controller, Runnable next) {
        next.run();
        if (!context.isVirtualMouseEnabled()) {
            scrollPacer.reset();
            return;
        }
        Object openDd = MalilibBridge.findOpenDropDown(screen);
        Object listWidget = MalilibBridge.getListWidget(screen);
        if (openDd != null || isListScrollable(listWidget)) {
            context.virtualMouse().preventScrollingThisTick();
            float scrollAxis = ControlifyActions.VMOUSE_SCROLL_UP.on(controller).continuous().getContinuous()
                    - ControlifyActions.VMOUSE_SCROLL_DOWN.on(controller).continuous().getContinuous();
            int step = scrollPacer.onUpdate(scrollAxis, System.nanoTime());
            if (step != 0) {
                boolean scrolled = openDd != null
                        ? MalilibBridge.scrollDropDown(openDd, step)
                        : MalilibBridge.scrollList(listWidget, step);
                if (scrolled) {
                    context.playNavigationHaptic(controller);
                }
            }
        } else {
            scrollPacer.reset();
        }
    }

    @Override
    public void handleInteraction(Controller controller, Runnable next) {
        if (!context.isVirtualMouseEnabled()) {
            next.run();
            return;
        }

        // 1. Smart B button: close open dropdown -> cancel active keybind capture -> close focused search -> step to parent GUI
        if (ControlifyActions.GUI_BACK.on(controller).pulse().consumeAllPulses()) {
            Object openDd = MalilibBridge.findOpenDropDown(screen);
            if (openDd != null) {
                MalilibBridge.closeDropDown(openDd);
                context.playClickSound();
                return;
            }
            if (MalilibBridge.cancelActiveKeybindButton(screen)) {
                context.playClickSound();
                return;
            }
            Object searchBar = MalilibBridge.getSearchBar(screen);
            if (searchBar != null && MalilibBridge.isSearchBarOpen(searchBar) && MalilibBridge.isSearchBarFocused(searchBar)) {
                MalilibBridge.closeSearchBar(searchBar);
                context.playClickSound();
                return;
            }
            if (MalilibBridge.closeGui(screen, true)) {
                context.playClickSound();
                return;
            }
            screen.onClose();
            context.playClickSound();
            return;
        }

        Object openDd = MalilibBridge.findOpenDropDown(screen);
        if (openDd != null) {
            // While a dropdown is open, suppress background shortcuts and let A click dropdown options natively
            ControlifyActions.VMOUSE_PAGE_PREV.on(controller).pulse().consumeAllPulses();
            ControlifyActions.VMOUSE_PAGE_NEXT.on(controller).pulse().consumeAllPulses();
            ControlifyActions.VMOUSE_PAGE_UP.on(controller).pulse().consumeAllPulses();
            ControlifyActions.VMOUSE_PAGE_DOWN.on(controller).pulse().consumeAllPulses();
            consumeRsAction(controller);
            next.run();
            return;
        }

        // 2. LB / RB: switch top tab bar if present (GuiConfigs / GuiShapeManager / etc.)
        TopTabsSnapshot tabs = detectTopTabButtons();
        if (tabs != null) {
            if (ControlifyActions.VMOUSE_PAGE_PREV.on(controller).pulse().consumeAllPulses()) {
                switchTab(tabs, -1, controller);
                return;
            }
            if (ControlifyActions.VMOUSE_PAGE_NEXT.on(controller).pulse().consumeAllPulses()) {
                switchTab(tabs, 1, controller);
                return;
            }
        }

        // 3. LT / RT: fast half-page scrolling on scrollable MaLiLib lists
        Object listWidget = MalilibBridge.getListWidget(screen);
        if (isListScrollable(listWidget)) {
            MalilibBridge.ListViewport vp = MalilibBridge.getListViewport(listWidget);
            int pageStep = TechControllerLogic.computeFastPageStep(vp != null ? vp.maxVisibleEntries() : 6);
            if (ControlifyActions.VMOUSE_PAGE_UP.on(controller).pulse().consumeAllPulses()) {
                if (MalilibBridge.scrollList(listWidget, -pageStep)) {
                    context.playNavigationHaptic(controller);
                }
                return;
            }
            if (ControlifyActions.VMOUSE_PAGE_DOWN.on(controller).pulse().consumeAllPulses()) {
                if (MalilibBridge.scrollList(listWidget, pageStep)) {
                    context.playNavigationHaptic(controller);
                }
                return;
            }
        }

        // 4. RS (R3): open & focus list search bar + pop Controlify virtual keyboard
        if (consumeRsAction(controller)) {
            Object searchBar = MalilibBridge.getSearchBar(screen);
            if (searchBar != null) {
                MalilibBridge.openAndFocusSearchBar(searchBar);
                EditBox eb = MalilibBridge.getSearchBarEditBox(searchBar);
                MalilibBridge.Rect r = MalilibBridge.getBounds(searchBar);
                if (eb != null && r != null) {
                    openVirtualKeyboard(new MalilibBridge.TextTarget(searchBar, eb, r, listWidget), controller);
                    return;
                }
            }
            // If no search bar, try opening keyboard on the primary text field (e.g. GuiSchematicSave / GuiTextInput)
            MalilibBridge.TextTarget primary = MalilibBridge.findPrimaryTextTarget(screen);
            if (primary != null) {
                openVirtualKeyboard(primary, controller);
                return;
            }
        }

        // 5. Clicking (A) on any MaLiLib text field or search bar -> focus it & open Controlify virtual keyboard
        Minecraft mc = Minecraft.getInstance();
        double mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double my = mc.mouseHandler.getScaledYPos(mc.getWindow());
        MalilibBridge.TextTarget hoveredText = MalilibBridge.findHoveredTextTarget(screen, mx, my);
        if (hoveredText != null && ControlifyActions.VMOUSE_LCLICK.on(controller).pulse().consumeAllPulses()) {
            openVirtualKeyboard(hoveredText, controller);
            return;
        }

        // 6. All other buttons, checkboxes, sliders, dropdowns, and list rows click natively via CursorClickBehaviour!
        next.run();
    }

    @Override
    public void collectSnapPoints(Consumer<SnapPoint> consumer, Runnable next) {
        Object openDd = MalilibBridge.findOpenDropDown(screen);
        if (openDd != null) {
            for (MalilibBridge.Rect r : MalilibBridge.getOpenDropDownOptionRects(openDd)) {
                consumer.accept(new SnapPoint(r.centerX(), r.centerY(), SNAP_RANGE_DROPDOWN));
            }
            return;
        }

        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        // Top-level screen widgets (tabs, action buttons, text fields, checkboxes, dropdowns)
        collectWidgetSnapPoints(MalilibBridge.getTopLevelWidgets(screen), null, consumer, visited);

        // List widget: search bar + top widgets + visible list entries clipped to viewport
        Object listWidget = MalilibBridge.getListWidget(screen);
        if (listWidget != null) {
            Object searchBar = MalilibBridge.getSearchBar(screen);
            if (searchBar != null && visited.add(searchBar)) {
                MalilibBridge.Rect sbRect = MalilibBridge.getBounds(searchBar);
                if (sbRect != null) {
                    consumer.accept(new SnapPoint(sbRect.x() + Math.min(10, sbRect.w() / 2), sbRect.centerY(), SNAP_RANGE_BUTTON));
                }
            }
            collectWidgetSnapPoints(MalilibBridge.getTopLevelWidgets(listWidget), null, consumer, visited);

            MalilibBridge.ListViewport vp = MalilibBridge.getListViewport(listWidget);
            MalilibBridge.Rect clip = (vp != null && vp.w() > 0 && vp.h() > 0)
                    ? new MalilibBridge.Rect(vp.x(), vp.y(), vp.w(), vp.h())
                    : null;
            for (Object entry : MalilibBridge.getActiveListEntries(listWidget)) {
                if (entry == null || !visited.add(entry)) {
                    continue;
                }
                MalilibBridge.Rect rowRect = MalilibBridge.getBounds(entry);
                if (rowRect == null) {
                    continue;
                }
                if (clip != null && !TechControllerLogic.isPointWithinRect(
                        rowRect.centerX(), rowRect.centerY(), clip.x(), clip.y(), clip.w(), clip.h())) {
                    continue;
                }
                List<?> subs = MalilibBridge.getSubWidgets(entry);
                int beforeSubX = rowRect.x() + rowRect.w();
                int interactiveSubs = 0;
                for (Object sub : subs) {
                    if (sub == null || !visited.add(sub)) {
                        continue;
                    }
                    MalilibBridge.Rect sr = emitSnapPointIfInteractive(sub, clip, consumer);
                    if (sr != null) {
                        interactiveSubs++;
                        beforeSubX = Math.min(beforeSubX, sr.x());
                    }
                }
                // Also emit a snap point on the row's left label area so D-Pad Up/Down walks entries cleanly
                if (interactiveSubs == 0 || beforeSubX - rowRect.x() >= 28) {
                    int labelX = rowRect.x() + Math.min(26, Math.max(8, (beforeSubX - rowRect.x()) / 2));
                    consumer.accept(new SnapPoint(labelX, rowRect.centerY(), SNAP_RANGE_ROW));
                }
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

        Object openDd = MalilibBridge.findOpenDropDown(screen);
        if (openDd != null) {
            GuideOverlayHelper.drawCornerGuides(
                    graphics,
                    List.of(GuideOverlayHelper.GuideEntry.of(ControlifyActions.GUI_BACK, "关闭下拉框")),
                    List.of(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_LCLICK, "选择")),
                    8,
                    8,
                    6);
            return;
        }

        // On-widget [LB] / [RB] badges flanking top tab bar
        TopTabsSnapshot tabs = detectTopTabButtons();
        if (tabs != null) {
            MalilibBridge.Rect leftRect = tabs.leftmostRect();
            MalilibBridge.Rect rightRect = tabs.rightmostRect();
            if (leftRect != null) {
                GuideOverlayHelper.drawRectBadge(
                        graphics, leftRect.x(), leftRect.y(), leftRect.w(), leftRect.h(),
                        ControlifyActions.VMOUSE_PAGE_PREV, GuideOverlayHelper.BadgeSide.LEFT);
            }
            if (rightRect != null) {
                GuideOverlayHelper.drawRectBadge(
                        graphics, rightRect.x(), rightRect.y(), rightRect.w(), rightRect.h(),
                        ControlifyActions.VMOUSE_PAGE_NEXT, GuideOverlayHelper.BadgeSide.RIGHT);
            }
        }

        // On-widget [RS] badge next to search bar if present
        Object searchBar = MalilibBridge.getSearchBar(screen);
        ActionAccessor rsAction = ControllerQolActions.SCREEN_RS_ACTION != null
                ? ControllerQolActions.SCREEN_RS_ACTION
                : ControlifyActions.INV_SWAP_OFFHAND;
        if (searchBar != null) {
            MalilibBridge.Rect sbRect = MalilibBridge.getBounds(searchBar);
            if (sbRect != null) {
                GuideOverlayHelper.drawRectBadge(
                        graphics, sbRect.x(), sbRect.y(), Math.min(sbRect.w(), 18), sbRect.h(),
                        rsAction, GuideOverlayHelper.BadgeSide.LEFT);
            }
        }

        // Clean bottom-left / bottom-right corner guides
        List<GuideOverlayHelper.GuideEntry> leftGuides = new ArrayList<>();
        Object listWidget = MalilibBridge.getListWidget(screen);
        if (isListScrollable(listWidget)) {
            leftGuides.add(GuideOverlayHelper.GuideEntry.ofTwo(
                    ControlifyActions.VMOUSE_PAGE_UP, ControlifyActions.VMOUSE_PAGE_DOWN, "快速翻页"));
        }
        if (tabs != null) {
            leftGuides.add(GuideOverlayHelper.GuideEntry.ofTwo(
                    ControlifyActions.VMOUSE_PAGE_PREV, ControlifyActions.VMOUSE_PAGE_NEXT, "切换标签页"));
        }
        if (searchBar != null) {
            leftGuides.add(GuideOverlayHelper.GuideEntry.of(rsAction, "搜索"));
        }

        List<GuideOverlayHelper.GuideEntry> rightGuides = new ArrayList<>();
        rightGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_LCLICK, "选择 / 输入"));
        rightGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_RCLICK, "右键切换"));
        rightGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.GUI_BACK, "返回"));

        GuideOverlayHelper.drawCornerGuides(graphics, leftGuides, rightGuides, 8, 8, 6);
    }

    private void collectWidgetSnapPoints(
            List<?> widgets, MalilibBridge.Rect clip, Consumer<SnapPoint> consumer, Set<Object> visited) {
        for (Object w : widgets) {
            if (w == null || !visited.add(w)) {
                continue;
            }
            emitSnapPointIfInteractive(w, clip, consumer);
            List<?> subs = MalilibBridge.getSubWidgets(w);
            if (!subs.isEmpty()) {
                collectWidgetSnapPoints(subs, clip, consumer, visited);
            }
        }
    }

    private MalilibBridge.Rect emitSnapPointIfInteractive(
            Object w, MalilibBridge.Rect clip, Consumer<SnapPoint> consumer) {
        if (MalilibBridge.isButton(w)) {
            if (!MalilibBridge.isButtonVisible(w)) {
                return null;
            }
            MalilibBridge.Rect r = MalilibBridge.getBounds(w);
            if (r != null && (clip == null || TechControllerLogic.isPointWithinRect(
                    r.centerX(), r.centerY(), clip.x(), clip.y(), clip.w(), clip.h()))) {
                consumer.accept(new SnapPoint(r.centerX(), r.centerY(), SNAP_RANGE_BUTTON));
                return r;
            }
            return null;
        }
        if (MalilibBridge.isTextFieldWrapper(w)) {
            EditBox eb = MalilibBridge.unwrapTextField(w);
            if (eb != null && eb.isVisible() && eb.active) {
                MalilibBridge.Rect r = new MalilibBridge.Rect(eb.getX(), eb.getY(), eb.getWidth(), eb.getHeight());
                if (clip == null || TechControllerLogic.isPointWithinRect(
                        r.centerX(), r.centerY(), clip.x(), clip.y(), clip.w(), clip.h())) {
                    consumer.accept(new SnapPoint(r.centerX(), r.centerY(), SNAP_RANGE_BUTTON));
                    return r;
                }
            }
            return null;
        }
        if (MalilibBridge.isCheckBox(w) || MalilibBridge.isSlider(w) || MalilibBridge.isDropDown(w)) {
            MalilibBridge.Rect r = MalilibBridge.getBounds(w);
            if (r != null && (clip == null || TechControllerLogic.isPointWithinRect(
                    r.centerX(), r.centerY(), clip.x(), clip.y(), clip.w(), clip.h()))) {
                consumer.accept(new SnapPoint(r.centerX(), r.centerY(), SNAP_RANGE_BUTTON));
                return r;
            }
        }
        return null;
    }

    private void openVirtualKeyboard(MalilibBridge.TextTarget target, Controller controller) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.gui == null || target == null || target.editBox() == null) {
            return;
        }
        MalilibBridge.focusTextTarget(screen, target);
        EditBox eb = target.editBox();
        String val = eb.getValue() != null ? eb.getValue() : "";
        int savedCursor = eb.isFocused() ? eb.getCursorPosition() : val.length();
        if (savedCursor == 0 && !val.isEmpty()) {
            savedCursor = val.length();
        }
        MalilibTextFieldInputTarget inputTarget = new MalilibTextFieldInputTarget(screen, target, savedCursor);
        MalilibBridge.Rect r = target.bounds() != null
                ? target.bounds()
                : new MalilibBridge.Rect(eb.getX(), eb.getY(), eb.getWidth(), eb.getHeight());
        KeyboardPositioner positioner = KeyboardPositioner.aboveOrBelowWidgetPositioner(
                (int) (screen.width * 0.8f),
                (int) (screen.height * 0.4f),
                1,
                () -> new ScreenRectangle(r.x(), r.y(), r.w(), r.h()));
        mc.gui.setScreen(new KeyboardOverlayScreen(screen, KeyboardLayouts.SIMPLE, inputTarget, positioner));
        mc.execute(inputTarget::ensureFocused);
        context.playClickSound();
        context.playNavigationHaptic(controller);
    }

    private record TopTabsSnapshot(
            List<Object> orderedButtons,
            int activePos,
            MalilibBridge.Rect leftmostRect,
            MalilibBridge.Rect rightmostRect) {
    }

    private TopTabsSnapshot detectTopTabButtons() {
        List<?> widgets = MalilibBridge.getTopLevelWidgets(screen);
        if (widgets.size() < 2) {
            return null;
        }
        List<Object> indexedButtons = new ArrayList<>();
        List<TechControllerLogic.TabCandidate> candidates = new ArrayList<>();
        for (Object w : widgets) {
            if (!MalilibBridge.isButton(w) || !MalilibBridge.isButtonVisible(w)) {
                continue;
            }
            MalilibBridge.Rect r = MalilibBridge.getBounds(w);
            if (r == null) {
                continue;
            }
            int idx = indexedButtons.size();
            indexedButtons.add(w);
            candidates.add(new TechControllerLogic.TabCandidate(
                    r.x(), r.y(), r.w(), r.h(), MalilibBridge.isButtonEnabled(w), idx));
        }
        TechControllerLogic.TabRow row = TechControllerLogic.detectTabRow(candidates);
        if (row == null) {
            return null;
        }
        List<Object> ordered = new ArrayList<>(row.orderedTabs().size());
        for (TechControllerLogic.TabCandidate c : row.orderedTabs()) {
            ordered.add(indexedButtons.get(c.originalIndex()));
        }
        MalilibBridge.Rect leftRect = MalilibBridge.getBounds(ordered.get(0));
        MalilibBridge.Rect rightRect = MalilibBridge.getBounds(ordered.get(ordered.size() - 1));
        return new TopTabsSnapshot(ordered, row.activePosition(), leftRect, rightRect);
    }

    private void switchTab(TopTabsSnapshot tabs, int delta, Controller controller) {
        int nextIdx = TechControllerLogic.stepTabIndex(tabs.activePos(), delta, tabs.orderedButtons().size());
        if (nextIdx >= 0) {
            Object btn = tabs.orderedButtons().get(nextIdx);
            if (MalilibBridge.invokeButtonAction(btn, 0)) {
                context.playClickSound();
                context.playNavigationHaptic(controller);
            }
        }
    }

    private boolean hasScrollableTarget() {
        return MalilibBridge.findOpenDropDown(screen) != null || isListScrollable(MalilibBridge.getListWidget(screen));
    }

    private static boolean isListScrollable(Object listWidget) {
        if (listWidget == null) {
            return false;
        }
        MalilibBridge.ListViewport vp = MalilibBridge.getListViewport(listWidget);
        return vp != null && vp.maxScrollValue() > 0;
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

    /**
     * Controlify InputTarget wired directly into MaLiLib's TextFieldWrapper / WidgetSearchBar
     * so virtual keyboard typing live-filters lists and invokes MaLiLib's ITextFieldListener callbacks.
     */
    private static final class MalilibTextFieldInputTarget implements InputTarget {
        private final Screen ownerScreen;
        private final MalilibBridge.TextTarget target;
        private final int initialCursor;
        private boolean cursorRestored;

        MalilibTextFieldInputTarget(Screen ownerScreen, MalilibBridge.TextTarget target, int initialCursor) {
            this.ownerScreen = ownerScreen;
            this.target = target;
            this.initialCursor = initialCursor;
        }

        void ensureFocused() {
            MalilibBridge.focusTextTarget(ownerScreen, target);
            EditBox eb = target.editBox();
            if (eb != null && !cursorRestored) {
                int len = eb.getValue() != null ? eb.getValue().length() : 0;
                int pos = Math.clamp(initialCursor, 0, len);
                eb.setCursorPosition(pos);
                eb.setHighlightPos(pos);
                cursorRestored = true;
            }
        }

        @Override
        public boolean supportsCharInput() {
            return true;
        }

        @Override
        public boolean acceptChar(char ch, int modifiers) {
            ensureFocused();
            MalilibBridge.dispatchCharToTarget(ownerScreen, target, ch);
            return true;
        }

        @Override
        public boolean supportsKeyCodeInput() {
            return true;
        }

        @Override
        public boolean acceptKeyCode(int scancode, int keycode, int modifiers) {
            ensureFocused();
            KeyEvent ev = EditBoxKeyboardFixRegistrar.FocusingEditBoxInputTarget.buildKeyEvent(scancode, modifiers);
            MalilibBridge.dispatchKeyToTarget(ownerScreen, target, ev);
            return true;
        }

        @Override
        public boolean supportsCursorMovement() {
            return true;
        }

        @Override
        public boolean moveCursor(int amount) {
            ensureFocused();
            EditBox eb = target.editBox();
            if (eb != null) {
                eb.moveCursor(amount, false);
                return true;
            }
            return false;
        }

        @Override
        public boolean supportsCopying() {
            return true;
        }

        @Override
        public boolean copy() {
            Minecraft mc = Minecraft.getInstance();
            EditBox eb = target.editBox();
            if (mc != null && mc.keyboardHandler != null && eb != null) {
                mc.keyboardHandler.setClipboard(eb.getValue());
                return true;
            }
            return false;
        }
    }
}
