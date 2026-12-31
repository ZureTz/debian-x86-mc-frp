package com.zuretz.controllerqol;

import com.tom.storagemod.inventory.TerminalItemStack;
import com.tom.storagemod.menu.StorageTerminalMenu;
import com.tom.storagemod.screen.AbstractStorageTerminalScreen;
import com.tom.storagemod.util.TerminalSyncManager;
import dev.isxander.controlify.impl.screenop.behaviours.vanilla.ContainerScreenBehaviour;
import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

final class TomStorageQolBridge {
    private static final Field SEARCH_FIELD = findField(AbstractStorageTerminalScreen.class, "searchField");

    private TomStorageQolBridge() {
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

    static EditBox getSearchField(AbstractContainerScreen<?> screen) {
        if (!(screen instanceof AbstractStorageTerminalScreen<?>) || SEARCH_FIELD == null) {
            return null;
        }
        try {
            return (EditBox) SEARCH_FIELD.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    static boolean depositAllToTerminal(AbstractContainerScreen<?> screen) {
        if (!(screen instanceof AbstractStorageTerminalScreen<?> term)) {
            return false;
        }
        StorageTerminalMenu menu = term.getMenu();
        if (menu == null || menu.sync == null) {
            return false;
        }
        // Tom's built-in server action: quick-moves all 27 player backpack slots (excluding hotbar) into the terminal!
        menu.sync.sendInteract(null, TerminalSyncManager.SlotAction.SPACE_CLICK, false);
        return true;
    }

    static boolean depositMatchingToTerminal(
            AbstractContainerScreen<?> screen, ContainerScreenBehaviour.Access access) {
        if (!(screen instanceof AbstractStorageTerminalScreen<?> term) || access == null) {
            return false;
        }
        StorageTerminalMenu menu = term.getMenu();
        if (menu == null) {
            return false;
        }
        List<TerminalItemStack> storedList = (menu.itemListClient != null && !menu.itemListClient.isEmpty())
                ? menu.itemListClient
                : menu.itemListClientSorted;
        if (storedList == null || storedList.isEmpty()) {
            return false;
        }

        boolean movedAny = false;
        // Scan player's 27 main backpack slots (9..35, keeping hotbar 0..8 untouched just like SPACE_CLICK)
        for (Slot slot : menu.slots) {
            if (slot == null
                    || !slot.isActive()
                    || slot.isFake()
                    || !(slot.container instanceof Inventory)
                    || slot.getContainerSlot() < 9
                    || slot.getContainerSlot() >= 36
                    || !slot.hasItem()) {
                continue;
            }
            ItemStack invStack = slot.getItem();
            if (containsMatchingItem(storedList, invStack)) {
                access.controlify$clickSlot(slot, slot.index, 0, ContainerInput.QUICK_MOVE);
                movedAny = true;
            }
        }
        return movedAny;
    }

    private static boolean containsMatchingItem(List<TerminalItemStack> storedList, ItemStack candidate) {
        for (TerminalItemStack ts : storedList) {
            if (ts != null
                    && ts.getQuantity() > 0
                    && ts.getStack() != null
                    && !ts.getStack().isEmpty()
                    && ItemStack.isSameItemSameComponents(ts.getStack(), candidate)) {
                return true;
            }
        }
        return false;
    }

    static ItemStack getHoveredStorageStack(AbstractContainerScreen<?> screen) {
        if (!(screen instanceof AbstractStorageTerminalScreen<?> term)) {
            return ItemStack.EMPTY;
        }
        Minecraft mc = Minecraft.getInstance();
        double mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double my = mc.mouseHandler.getScaledYPos(mc.getWindow());
        int leftPos = term.getLeftPos();
        int topPos = term.getTopPos();
        StorageTerminalMenu menu = term.getMenu();

        for (Slot vanillaSlot : menu.slots) {
            if (vanillaSlot.isActive() && isPointInSlot(mx, my, leftPos, topPos, vanillaSlot.x, vanillaSlot.y)) {
                return ItemStack.EMPTY;
            }
        }

        List<StorageTerminalMenu.SlotStorage> slots = menu.storageSlotList;
        for (int i = slots.size() - 1; i >= 0; i--) {
            StorageTerminalMenu.SlotStorage slot = slots.get(i);
            if (isPointInSlot(mx, my, leftPos, topPos, slot.xDisplayPosition, slot.yDisplayPosition)) {
                TerminalItemStack ts = slot.stack;
                if (ts != null && ts.getQuantity() > 0 && ts.getStack() != null) {
                    return ts.getStack();
                }
                return ItemStack.EMPTY;
            }
        }
        return ItemStack.EMPTY;
    }

    private static boolean isPointInSlot(double mx, double my, int leftPos, int topPos, int sx, int sy) {
        double x0 = leftPos + sx - 1;
        double y0 = topPos + sy - 1;
        return mx >= x0 && mx < x0 + 18 && my >= y0 && my < y0 + 18;
    }
}
