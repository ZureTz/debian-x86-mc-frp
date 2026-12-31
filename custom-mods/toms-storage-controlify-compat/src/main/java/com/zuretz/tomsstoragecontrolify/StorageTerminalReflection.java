package com.zuretz.tomsstoragecontrolify;

import com.tom.storagemod.screen.AbstractStorageTerminalScreen;
import com.tom.storagemod.screen.CraftingTerminalScreen;
import com.tom.storagemod.screen.FilingCabinetScreen;
import com.tom.storagemod.screen.widget.CraftingTerminalRecipeBookWidget;
import com.tom.storagemod.util.PopupMenuManager;
import java.lang.reflect.Field;
import java.util.List;

final class StorageTerminalReflection {
    private static final Field POPUP_FIELD = findField(AbstractStorageTerminalScreen.class, "popup");
    private static final Field CURRENT_SCROLL_FIELD = findField(AbstractStorageTerminalScreen.class, "currentScroll");
    private static final Field POPUP_MENU_FIELD = findField(PopupMenuManager.class, "menu");
    private static final Field POPUP_X_FIELD = findField(PopupMenuManager.class, "x");
    private static final Field POPUP_Y_FIELD = findField(PopupMenuManager.class, "y");
    private static final Field RECIPE_BOOK_FIELD = findField(CraftingTerminalScreen.class, "recipeBookGui");
    private static final Field WIDTH_TOO_NARROW_FIELD = findField(CraftingTerminalScreen.class, "widthTooNarrow");
    private static final Field FILING_SCROLL_FIELD = findField(FilingCabinetScreen.class, "currentScroll");
    private static final Field FILING_ROWS_FIELD = findField(FilingCabinetScreen.class, "containerRows");

    private StorageTerminalReflection() {
    }

    private static Field findField(Class<?> owner, String name) {
        try {
            Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException e) {
            TomsStorageControlifyEntrypoint.LOGGER.warn("Could not access field {}.{}", owner.getName(), name, e);
            return null;
        }
    }

    static PopupMenuManager getPopup(AbstractStorageTerminalScreen<?> screen) {
        if (POPUP_FIELD == null) {
            return null;
        }
        try {
            return (PopupMenuManager) POPUP_FIELD.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    static List<?> getPopupEntries(PopupMenuManager popup) {
        if (popup == null || POPUP_MENU_FIELD == null) {
            return null;
        }
        try {
            return (List<?>) POPUP_MENU_FIELD.get(popup);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    static boolean isPopupOpen(AbstractStorageTerminalScreen<?> screen) {
        List<?> entries = getPopupEntries(getPopup(screen));
        return entries != null && !entries.isEmpty();
    }

    static int getPopupX(PopupMenuManager popup) {
        if (popup == null || POPUP_X_FIELD == null) {
            return 0;
        }
        try {
            return POPUP_X_FIELD.getInt(popup);
        } catch (ReflectiveOperationException e) {
            return 0;
        }
    }

    static int getPopupY(PopupMenuManager popup) {
        if (popup == null || POPUP_Y_FIELD == null) {
            return 0;
        }
        try {
            return POPUP_Y_FIELD.getInt(popup);
        } catch (ReflectiveOperationException e) {
            return 0;
        }
    }

    static float getCurrentScroll(AbstractStorageTerminalScreen<?> screen) {
        if (CURRENT_SCROLL_FIELD == null) {
            return 0.0f;
        }
        try {
            return CURRENT_SCROLL_FIELD.getFloat(screen);
        } catch (ReflectiveOperationException e) {
            return 0.0f;
        }
    }

    static void setCurrentScroll(AbstractStorageTerminalScreen<?> screen, float value) {
        if (CURRENT_SCROLL_FIELD == null) {
            return;
        }
        try {
            CURRENT_SCROLL_FIELD.setFloat(screen, value);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    static CraftingTerminalRecipeBookWidget getRecipeBookGui(CraftingTerminalScreen screen) {
        if (RECIPE_BOOK_FIELD == null) {
            return null;
        }
        try {
            return (CraftingTerminalRecipeBookWidget) RECIPE_BOOK_FIELD.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    static boolean isWidthTooNarrow(CraftingTerminalScreen screen) {
        if (WIDTH_TOO_NARROW_FIELD == null) {
            return false;
        }
        try {
            return WIDTH_TOO_NARROW_FIELD.getBoolean(screen);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    static float getFilingCabinetScroll(FilingCabinetScreen screen) {
        if (FILING_SCROLL_FIELD == null) {
            return 0.0f;
        }
        try {
            return FILING_SCROLL_FIELD.getFloat(screen);
        } catch (ReflectiveOperationException e) {
            return 0.0f;
        }
    }

    static void setFilingCabinetScroll(FilingCabinetScreen screen, float value) {
        if (FILING_SCROLL_FIELD == null) {
            return;
        }
        try {
            FILING_SCROLL_FIELD.setFloat(screen, value);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    static int getFilingCabinetRows(FilingCabinetScreen screen) {
        if (FILING_ROWS_FIELD == null) {
            return screen.getMenu().getRowCount();
        }
        try {
            return FILING_ROWS_FIELD.getInt(screen);
        } catch (ReflectiveOperationException e) {
            return screen.getMenu().getRowCount();
        }
    }
}
