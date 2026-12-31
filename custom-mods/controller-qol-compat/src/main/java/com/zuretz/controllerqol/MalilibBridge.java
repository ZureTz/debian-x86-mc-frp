package com.zuretz.controllerqol;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

/**
 * Pure-reflection bridge to MaLiLib's GUI hierarchy (GuiBase, GuiListBase, GuiConfigsBase,
 * WidgetListBase, WidgetContainer, ButtonBase, TextFieldWrapper, WidgetSearchBar, WidgetDropDownList)
 * so Litematica, Syncmatica, MiniHUD, and Tweakeroo screens receive full Controlify support
 * with zero compile-time MaLiLib dependency and zero Mixins.
 */
final class MalilibBridge {
    record Rect(int x, int y, int w, int h) {
        int centerX() {
            return x + w / 2;
        }

        int centerY() {
            return y + h / 2;
        }

        boolean contains(double mx, double my) {
            return w > 0 && h > 0 && mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    record TextTarget(Object malilibWidget, EditBox editBox, Rect bounds, Object ownerListWidget) {
    }

    record ListViewport(int x, int y, int w, int h, int maxVisibleEntries, int maxScrollValue) {
    }

    private static volatile boolean initialized;
    private static Class<?> guiBaseClass;
    private static Class<?> guiListBaseClass;
    private static Class<?> guiConfigsBaseClass;
    private static Class<?> widgetBaseClass;
    private static Class<?> widgetContainerClass;
    private static Class<?> widgetListBaseClass;
    private static Class<?> buttonBaseClass;
    private static Class<?> widgetCheckBoxClass;
    private static Class<?> widgetSliderClass;
    private static Class<?> widgetSearchBarClass;
    private static Class<?> widgetDropDownListClass;
    private static Class<?> textFieldWrapperClass;

    // GuiBase
    private static Field guiBaseWidgetsField;
    private static Field guiBaseFocusedWidgetField;
    private static Method guiBaseCloseGuiMethod;
    private static Method guiBaseOpenGuiMethod;
    private static Method guiBaseSetFocusedWidgetMethod;

    // GuiListBase
    private static Field guiListWidgetField;

    // GuiConfigsBase
    private static Field guiConfigsActiveKeybindBtnField;

    // WidgetBase
    private static Field widgetXField;
    private static Field widgetYField;
    private static Field widgetWField;
    private static Field widgetHField;

    // WidgetContainer
    private static Field containerSubWidgetsField;

    // ButtonBase
    private static Field buttonEnabledField;
    private static Field buttonVisibleField;
    private static Field buttonActionListenerField;
    private static Method actionHandlerHandleActionMethod;

    // WidgetListBase
    private static Field listActiveWidgetsField;
    private static Field listScrollBarField;
    private static Field listSearchBarField;
    private static Field listPosXField;
    private static Field listPosYField;
    private static Field listBrowserWField;
    private static Field listBrowserHField;
    private static Field listMaxVisibleField;
    private static Method listOffsetScrollbarMethod;
    private static Method listRefreshEntriesMethod;

    // GuiScrollBar
    private static Method scrollBarOffsetValueMethod;
    private static Method scrollBarGetMaxValueMethod;
    private static Method scrollBarGetValueMethod;

    // TextFieldWrapper
    private static Method tfwTextFieldMethod;
    private static Method tfwListenerMethod;
    private static Method tfwSetFocusedMethod;
    private static Method tfwIsFocusedMethod;
    private static Method tfwOnKeyTypedMethod;
    private static Method tfwOnCharTypedMethod;
    private static Method textFieldListenerOnChangeMethod;

    // WidgetSearchBar
    private static Field searchBarBoxField;
    private static Method searchBarIsOpenMethod;
    private static Method searchBarSetOpenMethod;
    private static Method searchBarSetBoxFocusedMethod;
    private static Method searchBarIsBoxFocusedMethod;
    private static Method searchBarOnKeyTypedMethod;
    private static Method searchBarOnCharTypedImplMethod;

    // WidgetDropDownList
    private static Field ddIsOpenField;
    private static Field ddFilteredEntriesField;
    private static Field ddEntriesField;
    private static Field ddMaxVisibleField;
    private static Field ddScrollBarField;
    private static Field ddUseScrollbarField;
    private static Field ddScrollbarWidthField;
    private static Field ddSearchBarField;
    private static Method ddSetOpenMethod;

    private MalilibBridge() {
    }

    static boolean isAvailable() {
        ensureInit();
        return guiBaseClass != null;
    }

    static Class<?> getGuiBaseClass() {
        ensureInit();
        return guiBaseClass;
    }

    static boolean isMalilibScreen(Screen screen) {
        ensureInit();
        return screen != null && guiBaseClass != null && guiBaseClass.isInstance(screen);
    }

    private static void ensureInit() {
        if (initialized) {
            return;
        }
        synchronized (MalilibBridge.class) {
            if (initialized) {
                return;
            }
            try {
                guiBaseClass = Class.forName("fi.dy.masa.malilib.gui.GuiBase");
                guiListBaseClass = findClass("fi.dy.masa.malilib.gui.GuiListBase");
                guiConfigsBaseClass = findClass("fi.dy.masa.malilib.gui.GuiConfigsBase");
                widgetBaseClass = findClass("fi.dy.masa.malilib.gui.widgets.WidgetBase");
                widgetContainerClass = findClass("fi.dy.masa.malilib.gui.widgets.WidgetContainer");
                widgetListBaseClass = findClass("fi.dy.masa.malilib.gui.widgets.WidgetListBase");
                buttonBaseClass = findClass("fi.dy.masa.malilib.gui.button.ButtonBase");
                widgetCheckBoxClass = findClass("fi.dy.masa.malilib.gui.widgets.WidgetCheckBox");
                widgetSliderClass = findClass("fi.dy.masa.malilib.gui.widgets.WidgetSlider");
                widgetSearchBarClass = findClass("fi.dy.masa.malilib.gui.widgets.WidgetSearchBar");
                widgetDropDownListClass = findClass("fi.dy.masa.malilib.gui.widgets.WidgetDropDownList");
                textFieldWrapperClass = findClass("fi.dy.masa.malilib.gui.wrappers.TextFieldWrapper");

                guiBaseWidgetsField = findField(guiBaseClass, "widgets");
                guiBaseFocusedWidgetField = findField(guiBaseClass, "focusedWidget");
                guiBaseCloseGuiMethod = findMethod(guiBaseClass, "closeGui", boolean.class);
                guiBaseOpenGuiMethod = findMethod(guiBaseClass, "openGui", Screen.class);
                if (widgetBaseClass != null) {
                    guiBaseSetFocusedWidgetMethod = findMethod(guiBaseClass, "setFocusedWidget", widgetBaseClass);
                }

                if (guiListBaseClass != null) {
                    guiListWidgetField = findField(guiListBaseClass, "widget");
                }
                if (guiConfigsBaseClass != null) {
                    guiConfigsActiveKeybindBtnField = findField(guiConfigsBaseClass, "activeKeybindButton");
                }

                if (widgetBaseClass != null) {
                    widgetXField = findField(widgetBaseClass, "x");
                    widgetYField = findField(widgetBaseClass, "y");
                    widgetWField = findField(widgetBaseClass, "width");
                    widgetHField = findField(widgetBaseClass, "height");
                }
                if (widgetContainerClass != null) {
                    containerSubWidgetsField = findField(widgetContainerClass, "subWidgets");
                }
                if (buttonBaseClass != null) {
                    buttonEnabledField = findField(buttonBaseClass, "enabled");
                    buttonVisibleField = findField(buttonBaseClass, "visible");
                    buttonActionListenerField = findField(buttonBaseClass, "actionListener");
                    Class<?> handlerClass = findClass("fi.dy.masa.malilib.gui.button.IButtonActionHandler");
                    if (handlerClass != null) {
                        actionHandlerHandleActionMethod = findMethod(handlerClass, "handleAction", buttonBaseClass, int.class);
                    }
                }
                if (widgetListBaseClass != null) {
                    listActiveWidgetsField = findField(widgetListBaseClass, "activeListWidgets");
                    listScrollBarField = findField(widgetListBaseClass, "scrollBar");
                    listSearchBarField = findField(widgetListBaseClass, "widgetSearchBar");
                    listPosXField = findField(widgetListBaseClass, "posX");
                    listPosYField = findField(widgetListBaseClass, "posY");
                    listBrowserWField = findField(widgetListBaseClass, "browserWidth");
                    listBrowserHField = findField(widgetListBaseClass, "browserHeight");
                    listMaxVisibleField = findField(widgetListBaseClass, "maxVisibleBrowserEntries");
                    listOffsetScrollbarMethod = findMethod(widgetListBaseClass, "offsetSelectionOrScrollbar", int.class, boolean.class);
                    listRefreshEntriesMethod = findMethod(widgetListBaseClass, "refreshEntries");
                }
                Class<?> scrollBarClass = findClass("fi.dy.masa.malilib.gui.GuiScrollBar");
                if (scrollBarClass != null) {
                    scrollBarOffsetValueMethod = findMethod(scrollBarClass, "offsetValue", int.class);
                    scrollBarGetMaxValueMethod = findMethod(scrollBarClass, "getMaxValue");
                    scrollBarGetValueMethod = findMethod(scrollBarClass, "getValue");
                }
                if (textFieldWrapperClass != null) {
                    tfwTextFieldMethod = findMethod(textFieldWrapperClass, "textField");
                    tfwListenerMethod = findMethod(textFieldWrapperClass, "listener");
                    tfwSetFocusedMethod = findMethod(textFieldWrapperClass, "setFocused", boolean.class);
                    tfwIsFocusedMethod = findMethod(textFieldWrapperClass, "isFocused");
                    tfwOnKeyTypedMethod = findMethod(textFieldWrapperClass, "onKeyTyped", KeyEvent.class);
                    tfwOnCharTypedMethod = findMethod(textFieldWrapperClass, "onCharTyped", CharacterEvent.class);
                    Class<?> tfListenerClass = findClass("fi.dy.masa.malilib.gui.interfaces.ITextFieldListener");
                    if (tfListenerClass != null) {
                        textFieldListenerOnChangeMethod = findMethod(tfListenerClass, "onTextChange", EditBox.class);
                    }
                }
                if (widgetSearchBarClass != null) {
                    searchBarBoxField = findField(widgetSearchBarClass, "searchBox");
                    searchBarIsOpenMethod = findMethod(widgetSearchBarClass, "isSearchOpen");
                    searchBarSetOpenMethod = findMethod(widgetSearchBarClass, "setSearchOpen", boolean.class);
                    searchBarSetBoxFocusedMethod = findMethod(widgetSearchBarClass, "setSearchBoxFocused", boolean.class);
                    searchBarIsBoxFocusedMethod = findMethod(widgetSearchBarClass, "isSearchBoxFocused");
                    searchBarOnKeyTypedMethod = findMethod(widgetSearchBarClass, "onKeyTyped", KeyEvent.class);
                    searchBarOnCharTypedImplMethod = findMethod(widgetSearchBarClass, "onCharTypedImpl", CharacterEvent.class);
                }
                if (widgetDropDownListClass != null) {
                    ddIsOpenField = findField(widgetDropDownListClass, "isOpen");
                    ddFilteredEntriesField = findField(widgetDropDownListClass, "filteredEntries");
                    ddEntriesField = findField(widgetDropDownListClass, "entries");
                    ddMaxVisibleField = findField(widgetDropDownListClass, "maxVisibleEntries");
                    ddScrollBarField = findField(widgetDropDownListClass, "scrollBar");
                    ddUseScrollbarField = findField(widgetDropDownListClass, "useScrollbar");
                    ddScrollbarWidthField = findField(widgetDropDownListClass, "scrollbarWidth");
                    ddSearchBarField = findField(widgetDropDownListClass, "searchBar");
                    ddSetOpenMethod = findMethod(widgetDropDownListClass, "setOpen", boolean.class);
                }
            } catch (ClassNotFoundException ignored) {
                guiBaseClass = null;
            } catch (Throwable t) {
                ControllerQolEntrypoint.LOGGER.warn("Failed to initialize MaLiLib reflection bridge", t);
                guiBaseClass = null;
            } finally {
                initialized = true;
            }
        }
    }

    private static Class<?> findClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    private static Field findField(Class<?> owner, String name) {
        if (owner == null) {
            return null;
        }
        try {
            Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static Method findMethod(Class<?> owner, String name, Class<?>... params) {
        if (owner == null) {
            return null;
        }
        try {
            Method m = owner.getDeclaredMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    static void openGui(Screen gui) {
        ensureInit();
        if (gui == null) {
            return;
        }
        if (guiBaseOpenGuiMethod != null) {
            try {
                guiBaseOpenGuiMethod.invoke(null, gui);
                return;
            } catch (Throwable ignored) {
            }
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.gui != null) {
            mc.gui.setScreen(gui);
        }
    }

    static boolean closeGui(Screen screen, boolean showParent) {
        ensureInit();
        if (!isMalilibScreen(screen) || guiBaseCloseGuiMethod == null) {
            return false;
        }
        try {
            guiBaseCloseGuiMethod.invoke(screen, showParent);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static List<?> getTopLevelWidgets(Object guiBase) {
        if (guiBase == null || guiBaseWidgetsField == null) {
            return List.of();
        }
        try {
            Object v = guiBaseWidgetsField.get(guiBase);
            return v instanceof List<?> list ? list : List.of();
        } catch (Throwable ignored) {
            return List.of();
        }
    }

    static Object getListWidget(Screen screen) {
        ensureInit();
        if (screen == null || guiListBaseClass == null || !guiListBaseClass.isInstance(screen) || guiListWidgetField == null) {
            return null;
        }
        try {
            return guiListWidgetField.get(screen);
        } catch (Throwable ignored) {
            return null;
        }
    }

    static List<?> getActiveListEntries(Object listWidget) {
        if (listWidget == null || listActiveWidgetsField == null) {
            return List.of();
        }
        try {
            Object v = listActiveWidgetsField.get(listWidget);
            return v instanceof List<?> list ? list : List.of();
        } catch (Throwable ignored) {
            return List.of();
        }
    }

    static List<?> getSubWidgets(Object widget) {
        if (widget == null || widgetContainerClass == null || !widgetContainerClass.isInstance(widget) || containerSubWidgetsField == null) {
            return List.of();
        }
        try {
            Object v = containerSubWidgetsField.get(widget);
            return v instanceof List<?> list ? list : List.of();
        } catch (Throwable ignored) {
            return List.of();
        }
    }

    static Rect getBounds(Object widget) {
        if (widget == null || widgetBaseClass == null || !widgetBaseClass.isInstance(widget)) {
            return null;
        }
        try {
            int x = widgetXField.getInt(widget);
            int y = widgetYField.getInt(widget);
            int w = widgetWField.getInt(widget);
            int h = widgetHField.getInt(widget);
            if (w <= 0 || h <= 0) {
                return null;
            }
            return new Rect(x, y, w, h);
        } catch (Throwable ignored) {
            return null;
        }
    }

    static boolean isButton(Object widget) {
        return widget != null && buttonBaseClass != null && buttonBaseClass.isInstance(widget);
    }

    static boolean isButtonVisible(Object btn) {
        if (!isButton(btn) || buttonVisibleField == null) {
            return true;
        }
        try {
            return buttonVisibleField.getBoolean(btn);
        } catch (Throwable ignored) {
            return true;
        }
    }

    static boolean isButtonEnabled(Object btn) {
        if (!isButton(btn) || buttonEnabledField == null) {
            return true;
        }
        try {
            return buttonEnabledField.getBoolean(btn);
        } catch (Throwable ignored) {
            return true;
        }
    }

    static boolean invokeButtonAction(Object btn, int mouseButton) {
        if (!isButton(btn) || !isButtonVisible(btn) || !isButtonEnabled(btn)
                || buttonActionListenerField == null || actionHandlerHandleActionMethod == null) {
            return false;
        }
        try {
            Object listener = buttonActionListenerField.get(btn);
            if (listener == null) {
                return false;
            }
            actionHandlerHandleActionMethod.invoke(listener, btn, mouseButton);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isCheckBox(Object widget) {
        return widget != null && widgetCheckBoxClass != null && widgetCheckBoxClass.isInstance(widget);
    }

    static boolean isSlider(Object widget) {
        return widget != null && widgetSliderClass != null && widgetSliderClass.isInstance(widget);
    }

    static boolean isTextFieldWrapper(Object widget) {
        return widget != null && textFieldWrapperClass != null && textFieldWrapperClass.isInstance(widget);
    }

    static boolean isSearchBar(Object widget) {
        return widget != null && widgetSearchBarClass != null && widgetSearchBarClass.isInstance(widget);
    }

    static boolean isDropDown(Object widget) {
        return widget != null && widgetDropDownListClass != null && widgetDropDownListClass.isInstance(widget);
    }

    static boolean isDropDownOpen(Object dd) {
        if (!isDropDown(dd) || ddIsOpenField == null) {
            return false;
        }
        try {
            return ddIsOpenField.getBoolean(dd);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean closeDropDown(Object dd) {
        if (!isDropDown(dd) || ddSetOpenMethod == null) {
            return false;
        }
        try {
            ddSetOpenMethod.invoke(dd, false);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static Object findOpenDropDown(Screen screen) {
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Object> roots = new ArrayList<>(getTopLevelWidgets(screen));
        Object listWidget = getListWidget(screen);
        if (listWidget != null) {
            roots.addAll(getTopLevelWidgets(listWidget));
            roots.addAll(getActiveListEntries(listWidget));
        }
        return findOpenDropDownRecursive(roots, visited);
    }

    private static Object findOpenDropDownRecursive(List<?> widgets, Set<Object> visited) {
        for (Object w : widgets) {
            if (w == null || !visited.add(w)) {
                continue;
            }
            if (isDropDown(w) && isDropDownOpen(w)) {
                return w;
            }
            List<?> subs = getSubWidgets(w);
            if (!subs.isEmpty()) {
                Object nested = findOpenDropDownRecursive(subs, visited);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    static List<Rect> getOpenDropDownOptionRects(Object dd) {
        List<Rect> out = new ArrayList<>();
        if (!isDropDownOpen(dd)) {
            return out;
        }
        Rect base = getBounds(dd);
        if (base == null) {
            return out;
        }
        try {
            List<?> list = null;
            if (ddFilteredEntriesField != null) {
                Object v = ddFilteredEntriesField.get(dd);
                if (v instanceof List<?> fl && !fl.isEmpty()) {
                    list = fl;
                }
            }
            if (list == null && ddEntriesField != null) {
                Object v = ddEntriesField.get(dd);
                if (v instanceof List<?> el) {
                    list = el;
                }
            }
            if (list == null || list.isEmpty()) {
                return out;
            }
            int maxVis = ddMaxVisibleField != null ? ddMaxVisibleField.getInt(dd) : 8;
            int visibleCount = Math.min(list.size(), Math.max(1, maxVis));
            boolean useSb = ddUseScrollbarField != null && ddUseScrollbarField.getBoolean(dd);
            int sbW = (useSb && ddScrollbarWidthField != null) ? ddScrollbarWidthField.getInt(dd) : 0;
            int rowW = Math.max(16, base.w() - sbW);
            for (int i = 0; i < visibleCount; i++) {
                out.add(new Rect(base.x(), base.y() + base.h() + i * base.h(), rowW, base.h()));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    static boolean scrollDropDown(Object dd, int delta) {
        if (!isDropDownOpen(dd) || ddScrollBarField == null || scrollBarOffsetValueMethod == null || delta == 0) {
            return false;
        }
        try {
            Object sb = ddScrollBarField.get(dd);
            if (sb == null) {
                return false;
            }
            int max = scrollBarGetMaxValueMethod != null ? (int) scrollBarGetMaxValueMethod.invoke(sb) : 0;
            if (max <= 0) {
                return false;
            }
            int before = scrollBarGetValueMethod != null ? (int) scrollBarGetValueMethod.invoke(sb) : -1;
            scrollBarOffsetValueMethod.invoke(sb, delta);
            int after = scrollBarGetValueMethod != null ? (int) scrollBarGetValueMethod.invoke(sb) : -2;
            return before != after;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static ListViewport getListViewport(Object listWidget) {
        if (listWidget == null) {
            return null;
        }
        try {
            int x = listPosXField != null ? listPosXField.getInt(listWidget) : 0;
            int y = listPosYField != null ? listPosYField.getInt(listWidget) : 0;
            int w = listBrowserWField != null ? listBrowserWField.getInt(listWidget) : 0;
            int h = listBrowserHField != null ? listBrowserHField.getInt(listWidget) : 0;
            int maxVis = listMaxVisibleField != null ? listMaxVisibleField.getInt(listWidget) : 6;
            int maxScroll = 0;
            if (listScrollBarField != null && scrollBarGetMaxValueMethod != null) {
                Object sb = listScrollBarField.get(listWidget);
                if (sb != null) {
                    maxScroll = (int) scrollBarGetMaxValueMethod.invoke(sb);
                }
            }
            return new ListViewport(x, y, w, h, maxVis, maxScroll);
        } catch (Throwable ignored) {
            return null;
        }
    }

    static boolean scrollList(Object listWidget, int delta) {
        if (listWidget == null || delta == 0) {
            return false;
        }
        try {
            Object sb = listScrollBarField != null ? listScrollBarField.get(listWidget) : null;
            int max = (sb != null && scrollBarGetMaxValueMethod != null) ? (int) scrollBarGetMaxValueMethod.invoke(sb) : 0;
            if (max <= 0) {
                return false;
            }
            int before = (sb != null && scrollBarGetValueMethod != null) ? (int) scrollBarGetValueMethod.invoke(sb) : -1;
            if (listOffsetScrollbarMethod != null) {
                listOffsetScrollbarMethod.invoke(listWidget, delta, false);
            } else if (sb != null && scrollBarOffsetValueMethod != null) {
                scrollBarOffsetValueMethod.invoke(sb, delta);
            }
            int after = (sb != null && scrollBarGetValueMethod != null) ? (int) scrollBarGetValueMethod.invoke(sb) : -2;
            return before != after;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static void refreshListEntries(Object listWidget) {
        if (listWidget == null || listRefreshEntriesMethod == null) {
            return;
        }
        try {
            listRefreshEntriesMethod.invoke(listWidget);
        } catch (Throwable ignored) {
        }
    }

    static Object getSearchBar(Screen screen) {
        Object listWidget = getListWidget(screen);
        if (listWidget != null && listSearchBarField != null) {
            try {
                Object sb = listSearchBarField.get(listWidget);
                if (sb != null) {
                    return sb;
                }
            } catch (Throwable ignored) {
            }
        }
        for (Object w : getTopLevelWidgets(screen)) {
            if (isSearchBar(w)) {
                return w;
            }
        }
        return null;
    }

    static boolean isSearchBarOpen(Object searchBar) {
        if (!isSearchBar(searchBar) || searchBarIsOpenMethod == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(searchBarIsOpenMethod.invoke(searchBar));
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isSearchBarFocused(Object searchBar) {
        if (!isSearchBar(searchBar) || searchBarIsBoxFocusedMethod == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(searchBarIsBoxFocusedMethod.invoke(searchBar));
        } catch (Throwable ignored) {
            return false;
        }
    }

    static EditBox getSearchBarEditBox(Object searchBar) {
        if (!isSearchBar(searchBar) || searchBarBoxField == null) {
            return null;
        }
        try {
            Object box = searchBarBoxField.get(searchBar);
            return box instanceof EditBox eb ? eb : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static void openAndFocusSearchBar(Object searchBar) {
        if (!isSearchBar(searchBar)) {
            return;
        }
        try {
            if (searchBarSetOpenMethod != null) {
                searchBarSetOpenMethod.invoke(searchBar, true);
            }
            if (searchBarSetBoxFocusedMethod != null) {
                searchBarSetBoxFocusedMethod.invoke(searchBar, true);
            }
            EditBox box = getSearchBarEditBox(searchBar);
            if (box != null) {
                box.setFocused(true);
                box.setCanChangeValue(true);
            }
        } catch (Throwable ignored) {
        }
    }

    static void closeSearchBar(Object searchBar) {
        if (!isSearchBar(searchBar)) {
            return;
        }
        try {
            if (searchBarSetBoxFocusedMethod != null) {
                searchBarSetBoxFocusedMethod.invoke(searchBar, false);
            }
            if (searchBarSetOpenMethod != null) {
                searchBarSetOpenMethod.invoke(searchBar, false);
            }
        } catch (Throwable ignored) {
        }
    }

    static EditBox unwrapTextField(Object wrapper) {
        if (!isTextFieldWrapper(wrapper) || tfwTextFieldMethod == null) {
            return null;
        }
        try {
            Object tf = tfwTextFieldMethod.invoke(wrapper);
            return tf instanceof EditBox eb ? eb : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static void focusTextTarget(Screen screen, TextTarget target) {
        if (target == null) {
            return;
        }
        Object mw = target.malilibWidget();
        if (isSearchBar(mw)) {
            openAndFocusSearchBar(mw);
        } else if (isTextFieldWrapper(mw)) {
            try {
                if (tfwSetFocusedMethod != null) {
                    tfwSetFocusedMethod.invoke(mw, true);
                }
                if (guiBaseSetFocusedWidgetMethod != null && isMalilibScreen(screen)) {
                    guiBaseSetFocusedWidgetMethod.invoke(screen, mw);
                }
            } catch (Throwable ignored) {
            }
        }
        EditBox eb = target.editBox();
        if (eb != null) {
            eb.setFocused(true);
            eb.setCanChangeValue(true);
        }
    }

    static void dispatchCharToTarget(Screen screen, TextTarget target, char ch) {
        if (target == null || target.editBox() == null) {
            return;
        }
        focusTextTarget(screen, target);
        CharacterEvent ev = new CharacterEvent(ch);
        Object mw = target.malilibWidget();
        try {
            if (isSearchBar(mw)) {
                if (searchBarOnCharTypedImplMethod != null) {
                    searchBarOnCharTypedImplMethod.invoke(mw, ev);
                } else {
                    target.editBox().charTyped(ev);
                }
                refreshListEntries(target.ownerListWidget());
                return;
            }
            if (isTextFieldWrapper(mw) && tfwOnCharTypedMethod != null) {
                tfwOnCharTypedMethod.invoke(mw, ev);
                return;
            }
        } catch (Throwable ignored) {
        }
        target.editBox().charTyped(ev);
        notifyExternalEdit(target);
    }

    static void dispatchKeyToTarget(Screen screen, TextTarget target, KeyEvent ev) {
        if (target == null || target.editBox() == null || ev == null) {
            return;
        }
        focusTextTarget(screen, target);
        Object mw = target.malilibWidget();
        try {
            if (isSearchBar(mw)) {
                if (searchBarOnKeyTypedMethod != null) {
                    searchBarOnKeyTypedMethod.invoke(mw, ev);
                } else {
                    target.editBox().keyPressed(ev);
                }
                refreshListEntries(target.ownerListWidget());
                return;
            }
            if (isTextFieldWrapper(mw) && tfwOnKeyTypedMethod != null) {
                tfwOnKeyTypedMethod.invoke(mw, ev);
                return;
            }
        } catch (Throwable ignored) {
        }
        target.editBox().keyPressed(ev);
        notifyExternalEdit(target);
    }

    static void notifyExternalEdit(TextTarget target) {
        if (target == null) {
            return;
        }
        Object mw = target.malilibWidget();
        if (isSearchBar(mw)) {
            refreshListEntries(target.ownerListWidget());
            return;
        }
        if (isTextFieldWrapper(mw) && tfwListenerMethod != null && textFieldListenerOnChangeMethod != null) {
            try {
                Object listener = tfwListenerMethod.invoke(mw);
                if (listener != null && target.editBox() != null) {
                    textFieldListenerOnChangeMethod.invoke(listener, target.editBox());
                }
            } catch (Throwable ignored) {
            }
        }
    }

    static List<TextTarget> collectTextTargets(Screen screen) {
        List<TextTarget> out = new ArrayList<>();
        if (!isMalilibScreen(screen)) {
            return out;
        }
        Object listWidget = getListWidget(screen);
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());

        // Open dropdown's embedded search bar first if present
        Object openDd = findOpenDropDown(screen);
        if (openDd != null && ddSearchBarField != null) {
            try {
                Object ddSearch = ddSearchBarField.get(openDd);
                addTextTargetIfMatches(ddSearch, listWidget, out, seen);
            } catch (Throwable ignored) {
            }
        }

        // Top-level screen widgets
        collectTextTargetsRecursive(getTopLevelWidgets(screen), listWidget, out, seen);

        // List widget search bar, top-level widgets, and visible list entries
        if (listWidget != null) {
            Object sb = getSearchBar(screen);
            addTextTargetIfMatches(sb, listWidget, out, seen);
            collectTextTargetsRecursive(getTopLevelWidgets(listWidget), listWidget, out, seen);
            collectTextTargetsRecursive(getActiveListEntries(listWidget), listWidget, out, seen);
        }
        return out;
    }

    private static void collectTextTargetsRecursive(
            List<?> widgets, Object listWidget, List<TextTarget> out, Set<Object> seen) {
        for (Object w : widgets) {
            if (w == null || !seen.add(w)) {
                continue;
            }
            addTextTargetIfMatches(w, listWidget, out, seen);
            List<?> subs = getSubWidgets(w);
            if (!subs.isEmpty()) {
                collectTextTargetsRecursive(subs, listWidget, out, seen);
            }
        }
    }

    private static void addTextTargetIfMatches(
            Object w, Object listWidget, List<TextTarget> out, Set<Object> seen) {
        if (w == null) {
            return;
        }
        if (isTextFieldWrapper(w)) {
            EditBox eb = unwrapTextField(w);
            if (eb != null && eb.isVisible() && eb.active) {
                Rect r = new Rect(eb.getX(), eb.getY(), eb.getWidth(), eb.getHeight());
                out.add(new TextTarget(w, eb, r, listWidget));
            }
        } else if (isSearchBar(w)) {
            EditBox eb = getSearchBarEditBox(w);
            Rect r = getBounds(w);
            if (eb != null && r != null) {
                out.add(new TextTarget(w, eb, r, listWidget));
            }
        }
    }

    static TextTarget findHoveredTextTarget(Screen screen, double mx, double my) {
        for (TextTarget target : collectTextTargets(screen)) {
            if (target.bounds() != null && target.bounds().contains(mx, my)) {
                return target;
            }
        }
        return null;
    }

    /**
     * Used by MobileInputGameBridge so phone typing works seamlessly on MaLiLib screens too.
     */
    static TextTarget findPrimaryTextTarget(Screen screen) {
        if (!isMalilibScreen(screen)) {
            return null;
        }
        List<TextTarget> all = collectTextTargets(screen);
        if (all.isEmpty()) {
            return null;
        }
        // 0. Prefer GuiBase.focusedWidget if it directly matches a collected TextTarget
        if (guiBaseFocusedWidgetField != null) {
            try {
                Object focused = guiBaseFocusedWidgetField.get(screen);
                if (focused != null) {
                    for (TextTarget t : all) {
                        if (t.malilibWidget() == focused) {
                            return t;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        // 1. Prefer explicitly focused TextFieldWrapper or SearchBar
        for (TextTarget t : all) {
            if (isSearchBar(t.malilibWidget()) && isSearchBarOpen(t.malilibWidget()) && isSearchBarFocused(t.malilibWidget())) {
                return t;
            }
            if (isTextFieldWrapper(t.malilibWidget())) {
                try {
                    if (tfwIsFocusedMethod != null && Boolean.TRUE.equals(tfwIsFocusedMethod.invoke(t.malilibWidget()))) {
                        return t;
                    }
                } catch (Throwable ignored) {
                }
            }
            if (t.editBox() != null && t.editBox().isFocused()) {
                return t;
            }
        }
        // 2. Prefer open SearchBar
        for (TextTarget t : all) {
            if (isSearchBar(t.malilibWidget()) && isSearchBarOpen(t.malilibWidget())) {
                return t;
            }
        }
        // 3. Prefer any non-searchbar TextFieldWrapper (e.g. GuiSchematicSave / GuiTextInput / GuiShapeEditor)
        for (TextTarget t : all) {
            if (isTextFieldWrapper(t.malilibWidget())) {
                return t;
            }
        }
        // 4. Fallback to first SearchBar
        return all.get(0);
    }

    static boolean hasActiveKeybindButton(Screen screen) {
        if (screen == null || guiConfigsBaseClass == null || !guiConfigsBaseClass.isInstance(screen)
                || guiConfigsActiveKeybindBtnField == null) {
            return false;
        }
        try {
            return guiConfigsActiveKeybindBtnField.get(screen) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean cancelActiveKeybindButton(Screen screen) {
        if (!hasActiveKeybindButton(screen)) {
            return false;
        }
        try {
            guiConfigsActiveKeybindBtnField.set(screen, null);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
