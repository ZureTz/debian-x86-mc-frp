package com.zuretz.controllerqol;

import dev.isxander.controlify.api.screenop.SnapPoint;
import dev.terminalmc.clientsort.client.config.Vec2i;
import dev.terminalmc.clientsort.client.gui.TriggerButtonManager;
import dev.terminalmc.clientsort.client.gui.widget.MatchTransferButton;
import dev.terminalmc.clientsort.client.gui.widget.SortButton;
import dev.terminalmc.clientsort.client.gui.widget.StackFillButton;
import dev.terminalmc.clientsort.client.gui.widget.TransferButton;
import dev.terminalmc.clientsort.client.gui.widget.TriggerButton;
import java.lang.reflect.Field;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

final class ClientSortBridge {
    // Shift Tom's Storage player buttons inward (194 - 18 = 176..189), strictly inside Tom's 194px REI exclusion zone
    // and 8px to the right of the rightmost player inventory slot (152..168).
    private static final int TOMS_STORAGE_OFFSET_X = -18;
    private static final Field BUTTON_ON_PRESS_FIELD = findButtonOnPressField();

    private ClientSortBridge() {
    }

    private static Field findButtonOnPressField() {
        try {
            Field f = Button.class.getDeclaredField("onPress");
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException e) {
            ControllerQolEntrypoint.LOGGER.warn("Could not reflect Button.onPress", e);
            return null;
        }
    }

    static boolean hasAnyVisibleButton(AbstractContainerScreen<?> screen) {
        if (TriggerButtonManager.getScreen() != screen) {
            return false;
        }
        return hasVisibleInList(TriggerButtonManager.getPlayerButtons())
                || hasVisibleInList(TriggerButtonManager.getContainerButtons());
    }

    private static boolean hasVisibleInList(List<TriggerButton> list) {
        if (list == null) {
            return false;
        }
        for (TriggerButton btn : list) {
            if (btn != null && btn.isVisible() && btn.isActive()) {
                return true;
            }
        }
        return false;
    }

    static void adaptForTomsStorage(
            AbstractContainerScreen<?> screen,
            int leftPos,
            Runnable onMatchTransfer,
            Runnable onTransferAll) {
        if (TriggerButtonManager.getScreen() != screen) {
            return;
        }
        // Hide any stray container-side buttons that mistakenly target CraftingTerminalMenu's 3x3 crafting grid
        List<TriggerButton> containerBtns = TriggerButtonManager.getContainerButtons();
        if (containerBtns != null) {
            for (TriggerButton btn : containerBtns) {
                if (btn != null) {
                    btn.setVisible(false);
                    btn.active = false;
                }
            }
        }

        List<TriggerButton> playerBtns = TriggerButtonManager.getPlayerButtons();
        if (playerBtns == null) {
            return;
        }
        for (TriggerButton btn : playerBtns) {
            if (btn == null) {
                continue;
            }
            if (!btn.offsetFromSlot && btn.offset != null && btn.offset.x() > TOMS_STORAGE_OFFSET_X) {
                btn.offset = new Vec2i(TOMS_STORAGE_OFFSET_X, btn.offset.y());
                if (leftPos > 0) {
                    btn.setX(leftPos + 194 + TOMS_STORAGE_OFFSET_X);
                }
            }
            if (btn instanceof MatchTransferButton || btn instanceof StackFillButton) {
                installTomOverrideOnPress(btn, onMatchTransfer);
            } else if (btn instanceof TransferButton) {
                installTomOverrideOnPress(btn, onTransferAll);
            }
        }
    }

    private static void installTomOverrideOnPress(Button btn, Runnable action) {
        if (BUTTON_ON_PRESS_FIELD == null || action == null) {
            return;
        }
        try {
            Object existing = BUTTON_ON_PRESS_FIELD.get(btn);
            if (existing instanceof TomOverrideOnPress) {
                return;
            }
            BUTTON_ON_PRESS_FIELD.set(btn, new TomOverrideOnPress(action));
        } catch (ReflectiveOperationException ignored) {
        }
    }

    static void collectSnapPoints(
            AbstractContainerScreen<?> screen, boolean isTomsScreen, Consumer<SnapPoint> consumer) {
        if (TriggerButtonManager.getScreen() != screen) {
            return;
        }
        if (!isTomsScreen) {
            addSnapPoints(TriggerButtonManager.getContainerButtons(), consumer);
        }
        addSnapPoints(TriggerButtonManager.getPlayerButtons(), consumer);
    }

    private static void addSnapPoints(List<TriggerButton> buttons, Consumer<SnapPoint> consumer) {
        if (buttons == null) {
            return;
        }
        for (TriggerButton btn : buttons) {
            if (btn != null && btn.isVisible() && btn.isActive()) {
                int cx = btn.getX() + btn.getWidth() / 2;
                int cy = btn.getY() + btn.getHeight() / 2;
                consumer.accept(new SnapPoint(cx, cy, 8));
            }
        }
    }

    static Button findSortButton(AbstractContainerScreen<?> screen, boolean preferPlayer) {
        if (TriggerButtonManager.getScreen() != screen) {
            return null;
        }
        List<TriggerButton> first = preferPlayer
                ? TriggerButtonManager.getPlayerButtons()
                : TriggerButtonManager.getContainerButtons();
        List<TriggerButton> second = preferPlayer
                ? TriggerButtonManager.getContainerButtons()
                : TriggerButtonManager.getPlayerButtons();

        Button found = findButtonOfType(first, SortButton.class);
        return found != null ? found : findButtonOfType(second, SortButton.class);
    }

    static Button findMatchTransferButton(AbstractContainerScreen<?> screen) {
        if (TriggerButtonManager.getScreen() != screen) {
            return null;
        }
        // Prefer player-side MatchTransferButton (quick-stack matching items from inventory into chest)
        Button found = findButtonOfType(TriggerButtonManager.getPlayerButtons(), MatchTransferButton.class);
        return found != null ? found : findButtonOfType(TriggerButtonManager.getContainerButtons(), MatchTransferButton.class);
    }

    static Button findTransferToContainerButton(AbstractContainerScreen<?> screen) {
        if (TriggerButtonManager.getScreen() != screen) {
            return null;
        }
        // Player-side TransferButton transfers all 27 player backpack slots into the open container
        return findButtonOfType(TriggerButtonManager.getPlayerButtons(), TransferButton.class);
    }

    private static <T extends TriggerButton> Button findButtonOfType(List<TriggerButton> list, Class<T> type) {
        if (list == null) {
            return null;
        }
        for (TriggerButton btn : list) {
            if (type.isInstance(btn) && btn.isVisible() && btn.isActive()) {
                return btn;
            }
        }
        return null;
    }

    private static final class TomOverrideOnPress implements Button.OnPress {
        private final Runnable action;

        TomOverrideOnPress(Runnable action) {
            this.action = action;
        }

        @Override
        public void onPress(Button button) {
            action.run();
        }
    }
}
