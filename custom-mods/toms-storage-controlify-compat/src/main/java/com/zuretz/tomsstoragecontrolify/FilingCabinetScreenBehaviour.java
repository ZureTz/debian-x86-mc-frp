package com.zuretz.tomsstoragecontrolify;

import com.tom.storagemod.menu.FilingCabinetMenu;
import com.tom.storagemod.screen.FilingCabinetScreen;
import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.screenop.ScreenBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.impl.action.ControlifyActions;

final class FilingCabinetScreenBehaviour implements ScreenBehaviour {
    private final ScreenContext<? extends FilingCabinetScreen> context;
    private final FilingCabinetScreen screen;

    FilingCabinetScreenBehaviour(ScreenContext<? extends FilingCabinetScreen> context) {
        this.context = context;
        this.screen = context.screen();
    }

    @Override
    public void handleInteraction(Controller controller, Runnable next) {
        if (context.isVirtualMouseEnabled()) {
            FilingCabinetMenu menu = screen.getMenu();
            int totalSlots = menu.getContainerSize();
            int visibleRows = StorageTerminalReflection.getFilingCabinetRows(screen);
            if (totalSlots > visibleRows * TerminalGeometry.TERMINAL_COLUMNS) {
                while (ControlifyActions.VMOUSE_PAGE_NEXT.on(controller).pulse().consumePulse()) {
                    applyPageScroll(totalSlots, visibleRows, true, controller);
                }
                while (ControlifyActions.VMOUSE_PAGE_PREV.on(controller).pulse().consumePulse()) {
                    applyPageScroll(totalSlots, visibleRows, false, controller);
                }
            }
        }
        next.run();
    }

    private void applyPageScroll(int totalSlots, int visibleRows, boolean down, Controller controller) {
        float current = StorageTerminalReflection.getFilingCabinetScroll(screen);
        float next = TerminalGeometry.computePageScroll(
                current, totalSlots, visibleRows, TerminalGeometry.TERMINAL_COLUMNS, down);
        if (Float.compare(current, next) != 0) {
            StorageTerminalReflection.setFilingCabinetScroll(screen, next);
            context.playNavigationHaptic(controller);
        }
    }
}
