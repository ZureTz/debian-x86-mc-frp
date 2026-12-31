package com.zuretz.tomsstoragecontrolify;

import com.tom.storagemod.inventory.TerminalItemStack;
import com.tom.storagemod.menu.StorageTerminalMenu;
import com.tom.storagemod.screen.AbstractStorageTerminalScreen;
import com.tom.storagemod.screen.CraftingTerminalScreen;
import com.tom.storagemod.screen.widget.CraftingTerminalRecipeBookWidget;
import com.tom.storagemod.util.PopupMenuManager;
import com.tom.storagemod.util.TerminalSyncManager;
import dev.isxander.controlify.api.action.ActionAccessor;
import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.screenop.ScreenBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.api.screenop.SnapPoint;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import dev.isxander.controlify.impl.virtualmouse.SnapUtils;
import dev.isxander.controlify.mixins.feature.virtualmouse.snapping.RecipeBookComponentAccessor;
import dev.isxander.controlify.mixins.feature.virtualmouse.snapping.RecipeBookPageAccessor;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

final class StorageTerminalScreenBehaviour implements ScreenBehaviour {
    private static final List<ActionAccessor> RECIPE_BOOK_PAGE_ACTIONS = List.of(
            ControlifyActions.VMOUSE_PAGE_NEXT,
            ControlifyActions.VMOUSE_PAGE_PREV,
            ControlifyActions.VMOUSE_PAGE_DOWN,
            ControlifyActions.VMOUSE_PAGE_UP
    );

    private final ScreenContext<? extends AbstractStorageTerminalScreen<?>> context;
    private final AbstractStorageTerminalScreen<?> screen;

    private int previousStorageSlotId = -1;
    private boolean previousHadFakeSlot = false;

    StorageTerminalScreenBehaviour(ScreenContext<? extends AbstractStorageTerminalScreen<?>> context) {
        this.context = context;
        this.screen = context.screen();
    }

    @Override
    public void collectSnapPoints(Consumer<SnapPoint> consumer, Runnable next) {
        PopupMenuManager popup = StorageTerminalReflection.getPopup(screen);
        List<?> popupEntries = StorageTerminalReflection.getPopupEntries(popup);
        if (popupEntries != null && !popupEntries.isEmpty()) {
            int popupX = StorageTerminalReflection.getPopupX(popup);
            int popupY = StorageTerminalReflection.getPopupY(popup);
            for (int i = 0; i < popupEntries.size(); i++) {
                consumer.accept(new SnapPoint(
                        TerminalGeometry.popupSnapX(popupX),
                        TerminalGeometry.popupSnapY(popupY, i),
                        TerminalGeometry.POPUP_SNAP_RANGE));
            }
            return;
        }

        boolean narrowRecipeBook = false;
        if (screen instanceof CraftingTerminalScreen crafting) {
            CraftingTerminalRecipeBookWidget recipeBook = StorageTerminalReflection.getRecipeBookGui(crafting);
            if (recipeBook != null && recipeBook.isVisible()) {
                SnapUtils.addRecipeSnapPoints(recipeBook, consumer);
                narrowRecipeBook = StorageTerminalReflection.isWidthTooNarrow(crafting);
            }
        }

        if (!narrowRecipeBook) {
            int leftPos = screen.getLeftPos();
            int topPos = screen.getTopPos();
            for (StorageTerminalMenu.SlotStorage slot : screen.getMenu().storageSlotList) {
                consumer.accept(new SnapPoint(
                        TerminalGeometry.slotSnapX(leftPos, slot.xDisplayPosition),
                        TerminalGeometry.slotSnapY(topPos, slot.yDisplayPosition),
                        TerminalGeometry.SLOT_SNAP_RANGE));
            }
            next.run();
        }
    }

    @Override
    public void handleInteraction(Controller controller, Runnable next) {
        if (!context.isVirtualMouseEnabled()) {
            next.run();
            return;
        }

        PopupMenuManager popup = StorageTerminalReflection.getPopup(screen);
        List<?> popupEntries = StorageTerminalReflection.getPopupEntries(popup);
        if (popup != null && popupEntries != null && !popupEntries.isEmpty()) {
            handlePopupInteraction(controller, popup);
            return;
        }

        boolean recipeBookVisible = false;
        if (screen instanceof CraftingTerminalScreen crafting) {
            CraftingTerminalRecipeBookWidget recipeBook = StorageTerminalReflection.getRecipeBookGui(crafting);
            if (recipeBook != null && recipeBook.isVisible()) {
                recipeBookVisible = true;
                handleRecipeBookPaging(controller, recipeBook);
                if (StorageTerminalReflection.isWidthTooNarrow(crafting)) {
                    if (ControlifyActions.GUI_BACK.on(controller).pulse().consumeAllPulses()) {
                        recipeBook.toggleVisibility();
                        context.playClickSound();
                        return;
                    }
                    context.virtualMouse().emulateClicks(controller);
                    drainInventoryActions(controller);
                    return;
                }
            }
        }

        if (!recipeBookVisible) {
            handleTerminalPageScroll(controller);
        }

        int hoveredIndex = findHoveredStorageSlotIndex();
        if (hoveredIndex >= 0) {
            handleStorageSlotInteraction(controller, hoveredIndex);
        }

        next.run();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, float partialTick, Controller controller, Runnable next) {
        next.run();

        if (MinecraftUtil.getScreen() != screen || !context.inputMode().isController()) {
            previousStorageSlotId = -1;
            previousHadFakeSlot = false;
            return;
        }

        if (StorageTerminalReflection.isPopupOpen(screen)) {
            previousStorageSlotId = -1;
            previousHadFakeSlot = false;
            return;
        }

        int currentIndex = findHoveredStorageSlotIndex();
        boolean currentHasFakeSlot = false;
        if (currentIndex >= 0) {
            StorageTerminalMenu.SlotStorage slot = screen.getMenu().storageSlotList.get(currentIndex);
            currentHasFakeSlot = slot.stack != null;
        }

        if (TerminalGeometry.shouldPlayStorageSlotHaptic(
                previousStorageSlotId, currentIndex, previousHadFakeSlot, currentHasFakeSlot)) {
            context.playNavigationHaptic(controller);
        }

        previousStorageSlotId = currentIndex;
        previousHadFakeSlot = currentHasFakeSlot;
    }

    private void handlePopupInteraction(Controller controller, PopupMenuManager popup) {
        if (ControlifyActions.GUI_BACK.on(controller).pulse().consumeAllPulses()) {
            popup.close();
            context.playClickSound();
            drainInventoryActions(controller);
            drainVmouseClicks(controller);
            return;
        }
        context.virtualMouse().emulateClicks(controller);
        drainInventoryActions(controller);
    }

    private void handleRecipeBookPaging(Controller controller, RecipeBookComponent<?> recipeBook) {
        if (!(recipeBook instanceof RecipeBookComponentAccessor bookAccessor)) {
            return;
        }
        RecipeBookPageAccessor pageAccessor = (RecipeBookPageAccessor) bookAccessor.controlify$getRecipeBookPage();
        for (ActionAccessor action : RECIPE_BOOK_PAGE_ACTIONS) {
            while (action.on(controller).pulse().consumePulse()) {
                List<? extends AbstractWidget> tabs = SnapUtils.getVisibleRecipeTabs(bookAccessor);
                int selectedTab = tabs.indexOf(SnapUtils.getSelectedRecipeTab(bookAccessor));
                AbstractWidget target = null;
                if (action == ControlifyActions.VMOUSE_PAGE_NEXT) {
                    target = pageAccessor.controlify$getForwardButton();
                } else if (action == ControlifyActions.VMOUSE_PAGE_PREV) {
                    target = pageAccessor.controlify$getBackButton();
                } else if (action == ControlifyActions.VMOUSE_PAGE_DOWN) {
                    if (selectedTab >= 0 && selectedTab + 1 < tabs.size()) {
                        target = tabs.get(selectedTab + 1);
                    }
                } else if (action == ControlifyActions.VMOUSE_PAGE_UP) {
                    if (selectedTab > 0) {
                        target = tabs.get(selectedTab - 1);
                    }
                }
                if (target != null && target.isVisible()) {
                    recipeBook.mouseClicked(
                            new MouseButtonEvent(target.getX(), target.getY(), new MouseButtonInfo(1, 0)),
                            false);
                    context.playNavigationHaptic(controller);
                }
            }
        }
    }

    private void handleTerminalPageScroll(Controller controller) {
        StorageTerminalMenu menu = screen.getMenu();
        int totalItems = menu.itemListClientSorted.size();
        int rowCount = screen.getRowCount();
        if (totalItems <= rowCount * TerminalGeometry.TERMINAL_COLUMNS) {
            ControlifyActions.VMOUSE_PAGE_NEXT.on(controller).pulse().consumeAllPulses();
            ControlifyActions.VMOUSE_PAGE_PREV.on(controller).pulse().consumeAllPulses();
            return;
        }

        while (ControlifyActions.VMOUSE_PAGE_NEXT.on(controller).pulse().consumePulse()) {
            applyPageScroll(menu, totalItems, rowCount, true, controller);
        }
        while (ControlifyActions.VMOUSE_PAGE_PREV.on(controller).pulse().consumePulse()) {
            applyPageScroll(menu, totalItems, rowCount, false, controller);
        }
    }

    private void applyPageScroll(
            StorageTerminalMenu menu, int totalItems, int rowCount, boolean down, Controller controller) {
        float current = StorageTerminalReflection.getCurrentScroll(screen);
        float next = TerminalGeometry.computePageScroll(
                current, totalItems, rowCount, TerminalGeometry.TERMINAL_COLUMNS, down);
        if (Float.compare(current, next) != 0) {
            StorageTerminalReflection.setCurrentScroll(screen, next);
            menu.scrollTo(next);
            context.playNavigationHaptic(controller);
        }
    }

    private void handleStorageSlotInteraction(Controller controller, int slotIndex) {
        StorageTerminalMenu menu = screen.getMenu();
        StorageTerminalMenu.SlotStorage storageSlot = menu.storageSlotList.get(slotIndex);
        TerminalItemStack stack = storageSlot.stack;
        boolean hasItem = stack != null && stack.getQuantity() > 0;
        ItemStack carried = menu.getCarried();
        boolean shiftHeld = ControlifyActions.VMOUSE_SHIFT.on(controller).latch().isLatchActive();

        // Always prevent emulated mouse clicks from firing twice on empty storage slots.
        drainVmouseClicks(controller);

        if (ControlifyActions.INV_SELECT.on(controller).pulse().consumeAllPulses()) {
            if (!carried.isEmpty()) {
                menu.sync.sendInteract(null, TerminalSyncManager.SlotAction.PULL_OR_PUSH_STACK, false);
                context.playNavigationHaptic(controller);
            } else if (hasItem) {
                TerminalSyncManager.SlotAction action = shiftHeld
                        ? TerminalSyncManager.SlotAction.SHIFT_PULL
                        : TerminalSyncManager.SlotAction.PULL_OR_PUSH_STACK;
                menu.sync.sendInteract(stack, action, false);
                context.playNavigationHaptic(controller);
            }
        }

        if (carried.isEmpty()) {
            while (MinecraftUtil.getScreen() == screen
                    && ControlifyActions.INV_QUICK_MOVE.on(controller).pulse().consumePulse()) {
                if (hasItem) {
                    if (shiftHeld) {
                        menu.sync.sendInteract(stack, TerminalSyncManager.SlotAction.PULL_ONE, true);
                    } else {
                        menu.sync.sendInteract(stack, TerminalSyncManager.SlotAction.SHIFT_PULL, false);
                    }
                    context.playNavigationHaptic(controller);
                }
            }
            // Empty hand on a storage slot cannot drop anything; drain DROP_INVENTORY unconditionally
            // (shares button/north with INV_QUICK_MOVE by default) so ContainerScreenBehaviour never
            // emits a bogus THROW click on fakeSlotUnderMouse (slot index 0).
            ControlifyActions.DROP_INVENTORY.on(controller).pulse().consumeAllPulses();
        } else {
            // Holding an item: consume INV_QUICK_MOVE so ContainerScreenBehaviour does not click vanilla slot 0,
            // while preserving DROP_INVENTORY so pressing Y still drops the held stack as shown in the button guide.
            ControlifyActions.INV_QUICK_MOVE.on(controller).pulse().consumeAllPulses();
        }

        if (ControlifyActions.INV_TAKE_HALF.on(controller).pulse().consumeAllPulses()) {
            if (!carried.isEmpty()) {
                if (shiftHeld && hasItem && ItemStack.isSameItemSameComponents(carried, stack.getStack())) {
                    menu.sync.sendInteract(stack, TerminalSyncManager.SlotAction.PULL_ONE, false);
                } else {
                    menu.sync.sendInteract(null, TerminalSyncManager.SlotAction.GET_HALF, false);
                }
                context.playNavigationHaptic(controller);
            } else if (hasItem) {
                TerminalSyncManager.SlotAction action = shiftHeld
                        ? TerminalSyncManager.SlotAction.PULL_ONE
                        : TerminalSyncManager.SlotAction.GET_HALF;
                menu.sync.sendInteract(stack, action, false);
                context.playNavigationHaptic(controller);
            }
        }

        // Prevent ContainerScreenBehaviour from sending a bogus SWAP click on fakeSlotUnderMouse (slot index 0).
        ControlifyActions.INV_SWAP_OFFHAND.on(controller).pulse().consumeAllPulses();
    }

    private int findHoveredStorageSlotIndex() {
        Minecraft mc = Minecraft.getInstance();
        double mouseX = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double mouseY = mc.mouseHandler.getScaledYPos(mc.getWindow());

        int leftPos = screen.getLeftPos();
        int topPos = screen.getTopPos();
        StorageTerminalMenu menu = screen.getMenu();

        for (Slot vanillaSlot : menu.slots) {
            if (vanillaSlot.isActive()
                    && TerminalGeometry.isPointInSlot(mouseX, mouseY, leftPos, topPos, vanillaSlot.x, vanillaSlot.y)) {
                return -1;
            }
        }

        int found = -1;
        List<StorageTerminalMenu.SlotStorage> slots = menu.storageSlotList;
        for (int i = 0; i < slots.size(); i++) {
            StorageTerminalMenu.SlotStorage slot = slots.get(i);
            if (TerminalGeometry.isPointInSlot(mouseX, mouseY, leftPos, topPos, slot.xDisplayPosition, slot.yDisplayPosition)) {
                found = i;
            }
        }
        return found;
    }

    private static void drainInventoryActions(Controller controller) {
        ControlifyActions.INV_SELECT.on(controller).pulse().consumeAllPulses();
        ControlifyActions.INV_QUICK_MOVE.on(controller).pulse().consumeAllPulses();
        ControlifyActions.INV_TAKE_HALF.on(controller).pulse().consumeAllPulses();
        ControlifyActions.INV_SWAP_OFFHAND.on(controller).pulse().consumeAllPulses();
        ControlifyActions.DROP_INVENTORY.on(controller).pulse().consumeAllPulses();
    }

    private static void drainVmouseClicks(Controller controller) {
        ControlifyActions.VMOUSE_LCLICK.on(controller).pulse().consumeAllPulses();
        ControlifyActions.VMOUSE_RCLICK.on(controller).pulse().consumeAllPulses();
        ControlifyActions.VMOUSE_SHIFT_CLICK.on(controller).pulse().consumeAllPulses();
    }
}
