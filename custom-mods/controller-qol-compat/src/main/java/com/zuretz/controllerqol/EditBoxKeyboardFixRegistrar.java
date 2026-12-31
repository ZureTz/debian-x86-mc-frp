package com.zuretz.controllerqol;

import dev.isxander.controlify.api.gui.keyboard.InputTarget;
import dev.isxander.controlify.api.gui.keyboard.KeyboardLayouts;
import dev.isxander.controlify.api.gui.keyboard.KeyboardPositioner;
import dev.isxander.controlify.api.screenop.ElementBehaviour;
import dev.isxander.controlify.api.screenop.ElementKeyboardBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.api.screenop.ScreenopEvents;
import dev.isxander.controlify.impl.screenop.behaviours.vanilla.ServerAddressScreenAccess;
import dev.isxander.controlify.impl.utils.KeyEvents;
import dev.isxander.controlify.mixins.feature.screenop.impl.container.CreativeModeInventoryScreenMixin;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;

/**
 * Global fix for Controlify 4.1.0 + Minecraft 26.4.1 virtual keyboard input into all EditBox widgets
 * (including Server Waypoint's TranslucentTextField / SuggestingTextInput, Xaero's GuiAddWaypoint & GuiWaypoints,
 * Tom's Storage search box, Anvil, Creative search, etc.).
 *
 * In MC 26.4.1, Gui.setScreen(new KeyboardOverlayScreen(...)) sees oldScreen.isInputCaptured() == true
 * and calls oldScreen.clearFocus(), which flips editBox.isFocused() to false. Controlify's DefaultEditBoxBehaviour
 * EditBoxInputTarget only called setCanChangeValue(true) (a no-op when unfocused!) without restoring setFocused(true),
 * causing EditBox.canConsumeInput() and EditBox.keyPressed() to silently drop every character and backspace.
 */
final class EditBoxKeyboardFixRegistrar {
    private static final int PRIORITY = 50;

    private EditBoxKeyboardFixRegistrar() {
    }

    static void register() {
        ScreenopEvents.REGISTER_ELEMENT_BEHAVIOURS.subscribe(event -> {
            // ChatScreen uses Controlify's inline ChatKeyboardDucky rather than KeyboardOverlayScreen.
            if (event.screenContext().screen() instanceof ChatScreen) {
                return;
            }
            event.registry().register(EditBox.class, PRIORITY, FocusedEditBoxBehaviour::new);
        });
    }

    static final class FocusedEditBoxBehaviour implements ElementBehaviour {
        private final EditBox editBox;

        FocusedEditBoxBehaviour(EditBox editBox) {
            this.editBox = editBox;
        }

        @Override
        public Optional<ElementKeyboardBehaviour> keyboardBehaviour(ScreenContext<?> context) {
            Screen ownerScreen = context.screen();
            String currentVal = editBox.getValue() != null ? editBox.getValue() : "";
            int savedCursor = editBox.isFocused() ? editBox.getCursorPosition() : currentVal.length();
            if (savedCursor == 0 && !currentVal.isEmpty()) {
                savedCursor = currentVal.length();
            }

            FocusingEditBoxInputTarget target = new FocusingEditBoxInputTarget(ownerScreen, editBox, savedCursor);

            // Restore focus on next client tick right after Gui.setScreen(KeyboardOverlayScreen) finishes clearFocus(),
            // so the text box immediately renders its active border & blinking caret while the keyboard is open.
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) {
                try {
                    mc.execute(target::ensureFocusedAndEditable);
                } catch (RuntimeException ignored) {
                }
            }

            Identifier layout = (ownerScreen instanceof ServerAddressScreenAccess access
                    && access.controlify$getAddressField() == editBox)
                    ? KeyboardLayouts.SERVER_IP
                    : KeyboardLayouts.SIMPLE;

            KeyboardPositioner positioner = KeyboardPositioner.aboveOrBelowWidgetPositioner(
                    (int) (ownerScreen.width * 0.8f),
                    (int) (ownerScreen.height * 0.4f),
                    1,
                    editBox::getRectangle);
            return Optional.of(new ElementKeyboardBehaviour.Handled(layout, target, positioner));
        }
    }

    static final class FocusingEditBoxInputTarget implements InputTarget {
        private final Screen ownerScreen;
        private final EditBox editBox;
        private final int initialCursor;
        private boolean cursorRestored;

        FocusingEditBoxInputTarget(Screen ownerScreen, EditBox editBox, int initialCursor) {
            this.ownerScreen = ownerScreen;
            this.editBox = editBox;
            this.initialCursor = initialCursor;
        }

        void ensureFocusedAndEditable() {
            if (!editBox.isFocused()) {
                if (ownerScreen != null && ownerScreen.getFocused() != editBox) {
                    ownerScreen.setFocused(editBox);
                }
                editBox.setFocused(true);
                int len = editBox.getValue() != null ? editBox.getValue().length() : 0;
                int pos = cursorRestored
                        ? Math.clamp(editBox.getCursorPosition(), 0, len)
                        : Math.clamp(initialCursor, 0, len);
                editBox.setCursorPosition(pos);
                editBox.setHighlightPos(pos);
                cursorRestored = true;
            } else if (ownerScreen != null && ownerScreen.getFocused() != editBox) {
                ownerScreen.setFocused(editBox);
            }
            editBox.setCanChangeValue(true);
        }

        private void refreshCreativeSearchIfApplicable() {
            if (ownerScreen instanceof CreativeModeInventoryScreenMixin creative
                    && creative.controlify$getSearchBox() == editBox) {
                creative.controlify$refreshSearchResults();
            }
        }

        @Override
        public boolean supportsCharInput() {
            return true;
        }

        @Override
        public boolean acceptChar(char ch, int modifiers) {
            ensureFocusedAndEditable();
            editBox.charTyped(new CharacterEvent(ch));
            refreshCreativeSearchIfApplicable();
            return true;
        }

        @Override
        public boolean supportsKeyCodeInput() {
            return true;
        }

        @Override
        public boolean acceptKeyCode(int scancode, int keycode, int modifiers) {
            ensureFocusedAndEditable();
            KeyEvent event = buildKeyEvent(scancode, modifiers);
            editBox.keyPressed(event);
            refreshCreativeSearchIfApplicable();
            return true;
        }

        @Override
        public boolean supportsCursorMovement() {
            return true;
        }

        @Override
        public boolean moveCursor(int amount) {
            ensureFocusedAndEditable();
            editBox.moveCursor(amount, false);
            return true;
        }

        @Override
        public boolean supportsCopying() {
            return true;
        }

        @Override
        public boolean copy() {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.keyboardHandler != null) {
                mc.keyboardHandler.setClipboard(editBox.getValue());
                return true;
            }
            return false;
        }

        static KeyEvent buildKeyEvent(int scancode, int modifiers) {
            try {
                KeyEvent ev = KeyEvents.of(scancode, 0, modifiers);
                if (ev.keycode() != 0) {
                    return ev;
                }
            } catch (Throwable ignored) {
            }
            int fallbackKeycode = switch (scancode) {
                case 40, 88 -> 13;          // Enter / KP_Enter -> '\r'
                case 41 -> 27;              // Escape
                case 42 -> 8;               // Backspace -> '\b'
                case 43 -> 9;               // Tab -> '\t'
                case 74 -> 1073741898;      // Home -> SDLK_HOME
                case 76 -> 127;             // Delete -> SDLK_DELETE
                case 77 -> 1073741901;      // End -> SDLK_END
                case 79 -> 1073741903;      // Right -> SDLK_RIGHT
                case 80 -> 1073741904;      // Left -> SDLK_LEFT
                case 81 -> 1073741905;      // Down -> SDLK_DOWN
                case 82 -> 1073741906;      // Up -> SDLK_UP
                default -> 0;
            };
            return new KeyEvent(scancode, fallbackKeycode, modifiers, false);
        }
    }
}
