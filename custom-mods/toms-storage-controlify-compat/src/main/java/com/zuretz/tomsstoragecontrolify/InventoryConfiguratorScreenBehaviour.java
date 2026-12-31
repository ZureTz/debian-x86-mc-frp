package com.zuretz.tomsstoragecontrolify;

import com.tom.storagemod.item.IItemFilter;
import com.tom.storagemod.menu.slot.ItemFilterSlot;
import com.tom.storagemod.screen.InventoryConfiguratorScreen;
import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.screenop.ScreenBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.impl.action.ControlifyActions;
import net.minecraft.client.Minecraft;
import net.minecraft.world.inventory.Slot;

final class InventoryConfiguratorScreenBehaviour implements ScreenBehaviour {
    private final ScreenContext<? extends InventoryConfiguratorScreen> context;
    private final InventoryConfiguratorScreen screen;

    InventoryConfiguratorScreenBehaviour(ScreenContext<? extends InventoryConfiguratorScreen> context) {
        this.context = context;
        this.screen = context.screen();
    }

    @Override
    public void handleInteraction(Controller controller, Runnable next) {
        if (!context.isVirtualMouseEnabled()) {
            next.run();
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        double mouseX = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double mouseY = mc.mouseHandler.getScaledYPos(mc.getWindow());
        int leftPos = screen.getLeftPos();
        int topPos = screen.getTopPos();

        for (Slot slot : screen.getMenu().slots) {
            if (slot.isActive()
                    && slot instanceof ItemFilterSlot
                    && slot.getItem().getItem() instanceof IItemFilter
                    && TerminalGeometry.isPointInSlot(mouseX, mouseY, leftPos, topPos, slot.x, slot.y)) {
                if (ControlifyActions.INV_SELECT.on(controller).pulse().consumeAllPulses()) {
                    ControlifyActions.VMOUSE_LCLICK.on(controller).pulse().consumeAllPulses();
                    if (mc.gameMode != null) {
                        mc.gameMode.handleInventoryButtonClick(screen.getMenu().containerId, (slot.index << 3) | 6);
                    }
                    context.playClickSound();
                    context.playNavigationHaptic(controller);
                }
                break;
            }
        }

        next.run();
    }
}
