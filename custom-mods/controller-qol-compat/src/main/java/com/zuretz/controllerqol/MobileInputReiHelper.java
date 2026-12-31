package com.zuretz.controllerqol;

import me.shedaniel.rei.api.client.REIRuntime;
import me.shedaniel.rei.api.client.gui.widgets.TextField;

/**
 * Isolated optional REI search box bridge, loaded only when roughlyenoughitems is present.
 */
final class MobileInputReiHelper {
    private MobileInputReiHelper() {
    }

    static boolean isSearchAvailable() {
        try {
            REIRuntime runtime = REIRuntime.getInstance();
            return runtime != null && runtime.isOverlayVisible() && runtime.getSearchTextField() != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static String getSearchText() {
        try {
            REIRuntime runtime = REIRuntime.getInstance();
            if (runtime == null || !runtime.isOverlayVisible()) {
                return "";
            }
            TextField field = runtime.getSearchTextField();
            return field != null && field.getText() != null ? field.getText() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    static boolean setSearchText(String text) {
        try {
            REIRuntime runtime = REIRuntime.getInstance();
            if (runtime == null || !runtime.isOverlayVisible()) {
                return false;
            }
            TextField field = runtime.getSearchTextField();
            if (field == null) {
                return false;
            }
            String safe = text != null ? text : "";
            field.setText(safe);
            field.moveCursorToEnd();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
