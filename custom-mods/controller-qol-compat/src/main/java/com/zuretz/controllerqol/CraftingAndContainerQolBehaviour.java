package com.zuretz.controllerqol;

import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.screenop.ScreenBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.api.screenop.SnapPoint;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.screenop.behaviours.vanilla.ContainerScreenBehaviour;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AbstractRecipeBookScreen;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

final class CraftingAndContainerQolBehaviour implements ScreenBehaviour {
    private static final Field RECIPE_BOOK_FIELD = findField(AbstractRecipeBookScreen.class, "recipeBookComponent");
    private static final Field LEFT_POS_FIELD = findField(AbstractContainerScreen.class, "leftPos");
    private static final Field TOP_POS_FIELD = findField(AbstractContainerScreen.class, "topPos");
    private static final Field TOMS_RECIPE_BOOK_FIELD = findOptionalField(
            "com.tom.storagemod.screen.CraftingTerminalScreen", "recipeBookGui");

    private final ScreenContext<? extends AbstractContainerScreen<?>> context;
    private final AbstractContainerScreen<?> screen;
    private final boolean hasClientSort;
    private final boolean hasRei;
    private final boolean hasTomsStorage;
    private final boolean isTomsScreen;
    private final boolean isWorkstationWithOwnPaging;
    private final ControllerQolMath.CraftingDragPaintState dragPaint = new ControllerQolMath.CraftingDragPaintState();
    private final GameplayQolMath.L3LookupGestureState l3Lookup = new GameplayQolMath.L3LookupGestureState();

    CraftingAndContainerQolBehaviour(
            ScreenContext<? extends AbstractContainerScreen<?>> context,
            boolean hasClientSort,
            boolean hasRei,
            boolean hasTomsStorage) {
        this.context = context;
        this.screen = context.screen();
        this.hasClientSort = hasClientSort;
        this.hasRei = hasRei;
        this.hasTomsStorage = hasTomsStorage;
        this.isTomsScreen = screen.getClass().getName().startsWith("com.tom.storagemod.screen.");
        this.isWorkstationWithOwnPaging = screen instanceof MerchantScreen
                || screen instanceof StonecutterScreen
                || screen instanceof EnchantmentScreen;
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

    private static Field findOptionalField(String className, String fieldName) {
        try {
            Class<?> cls = Class.forName(className);
            Field f = cls.getDeclaredField(fieldName);
            f.setAccessible(true);
            return f;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Override
    public void onScreenActiveChanged(boolean active) {
        if (!active) {
            dragPaint.reset();
            l3Lookup.reset();
        }
    }

    @Override
    public void onWidgetRebuild(Runnable next) {
        next.run();
        adaptTomsClientSortButtonsIfNeeded();
    }

    @Override
    public void collectSnapPoints(Consumer<SnapPoint> consumer, Runnable next) {
        if (hasClientSort) {
            adaptTomsClientSortButtonsIfNeeded();
            ClientSortBridge.collectSnapPoints(screen, isTomsScreen, consumer);
        }
        if (hasRei) {
            ReiOverlayBridge.collectSnapPoints(consumer);
        }
        next.run();
    }

    @Override
    public void handleInteraction(Controller controller, Runnable next) {
        if (!context.isVirtualMouseEnabled() || !(screen instanceof ContainerScreenBehaviour.Access access)) {
            dragPaint.reset();
            l3Lookup.reset();
            next.run();
            return;
        }

        // 0. L3 Tap = REI Recipe Lookup (R) / Hold L3 = REI Usage Lookup (U) on ANY hovered item
        //    (vanilla slot, Tom's Storage virtual slot, or REI side overlay!) without breaking L3+A/X/Y chords!
        if (hasRei) {
            ItemStack hoveredItem = resolveHoveredItemForRei(access);
            boolean l3Held = ControlifyActions.VMOUSE_SHIFT.on(controller).latch().isLatchActive();
            boolean chordPressed = ControlifyActions.INV_SELECT.on(controller).latch().isLatchActive()
                    || ControlifyActions.INV_QUICK_MOVE.on(controller).latch().isLatchActive()
                    || ControlifyActions.INV_TAKE_HALF.on(controller).latch().isLatchActive()
                    || ControlifyActions.VMOUSE_LCLICK.on(controller).latch().isLatchActive()
                    || ControlifyActions.VMOUSE_RCLICK.on(controller).latch().isLatchActive();
            GameplayQolMath.LookupOutcome lookup = l3Lookup.onTick(
                    l3Held, chordPressed, !hoveredItem.isEmpty(), System.nanoTime());
            if (lookup != GameplayQolMath.LookupOutcome.NONE) {
                boolean usages = (lookup == GameplayQolMath.LookupOutcome.OPEN_USAGES);
                if (ReiOverlayBridge.openLookup(hoveredItem, usages)) {
                    context.playClickSound();
                    context.playNavigationHaptic(controller);
                    return;
                }
            }
        }

        AbstractContainerMenu menu = screen.getMenu();
        Slot resultSlot = findResultSlot(menu);
        boolean isCraftingScreen = resultSlot != null;
        boolean cursorInRecipeBook = isCursorInOpenRecipeBook(screen);
        boolean craftingGridNonEmpty = isCraftingScreen && hasCraftingGridItems(menu);

        // 1. Tom's Storage Terminal R3 Quick-Search: focus searchField + open Controlify virtual keyboard!
        if (hasTomsStorage && isTomsScreen && !craftingGridNonEmpty) {
            Slot hovered = access.controlify$getHoveredSlot();
            boolean overPlayerInv = hovered != null && hovered.container instanceof Inventory;
            if (!overPlayerInv) {
                EditBox searchBox = TomStorageQolBridge.getSearchField(screen);
                if (searchBox != null && searchBox.isVisible() && consumeRsAction(controller)) {
                    screen.setFocused(searchBox);
                    searchBox.setFocused(true);
                    context.tryOpenKeyboard(controller, searchBox);
                    context.playClickSound();
                    context.playNavigationHaptic(controller);
                    return;
                }
            }
        }

        // 2. Hold-X sweep paint across 3x3 / 2x2 crafting grid slots (places 1 item per swept slot)
        if (isCraftingScreen) {
            handleCraftingDragPaint(controller, access, menu);
        } else {
            dragPaint.reset();
        }

        // 3. Start: toggle Recipe Book button from anywhere in Crafting Table / Inventory / Crafting Terminal
        ImageButton recipeBookBtn = isCraftingScreen ? findRecipeBookToggleButton() : null;
        if (recipeBookBtn != null
                && recipeBookBtn.isVisible()
                && recipeBookBtn.isActive()
                && ControlifyActions.GUI_DONE.on(controller).pulse().consumeAllPulses()) {
            recipeBookBtn.onPress(new MouseButtonInfo(1, 0));
            context.playClickSound();
            context.playNavigationHaptic(controller);
            return;
        }

        // 4. One-press Craft All (RT) and Craft 1 straight to inventory (LT) whenever crafting output is ready
        //    (works immediately even while the cursor is still inside the Left Recipe Book or holding ingredients!)
        boolean canQuickCraft = isCraftingScreen && resultSlot.hasItem();
        if (canQuickCraft) {
            if (ControlifyActions.VMOUSE_PAGE_DOWN.on(controller).pulse().consumeAllPulses()) {
                access.controlify$clickSlot(resultSlot, resultSlot.index, 0, ContainerInput.QUICK_MOVE);
                context.playNavigationHaptic(controller);
                return;
            }
            if (ControlifyActions.VMOUSE_PAGE_UP.on(controller).pulse().consumeAllPulses()) {
                if (craftOneToInventory(access, menu, resultSlot)) {
                    context.playNavigationHaptic(controller);
                }
                return;
            }
        }

        // 5. R3: clear crafting grid back to inventory when grid has items and cursor is NOT on a player slot
        if (craftingGridNonEmpty) {
            Slot hovered = access.controlify$getHoveredSlot();
            boolean overPlayerInv = hovered != null && hovered.container instanceof Inventory;
            if (!overPlayerInv && consumeRsAction(controller)) {
                clearCraftingGrid(access, menu);
                context.playClickSound();
                context.playNavigationHaptic(controller);
                return;
            }
        }

        // 6. Storage & Backpack Sort (LB), Deposit Matching (RB), and Deposit All (RT when not quick-crafting)
        //    Works across ALL containers (Chests, Barrels, Shulker Boxes, Player Inventory, Crafting Table, Furnace)
        //    AND Tom's Simple Storage (Storage Terminal & Crafting Terminal)!
        adaptTomsClientSortButtonsIfNeeded();
        boolean reiClaimsLbRb = hasRei && ReiOverlayContainerBehaviour.shouldClaimLbRbForReiPaging(
                screen, hasClientSort, isTomsScreen, isWorkstationWithOwnPaging, cursorInRecipeBook);
        if (hasTomsStorage && isTomsScreen && !cursorInRecipeBook) {
            if (!reiClaimsLbRb) {
                if (hasClientSort) {
                    Button sortBtn = ClientSortBridge.findSortButton(screen, true);
                    if (sortBtn != null && ControlifyActions.VMOUSE_PAGE_PREV.on(controller).pulse().consumeAllPulses()) {
                        sortBtn.onPress(new MouseButtonInfo(1, 0));
                        context.playClickSound();
                        context.playNavigationHaptic(controller);
                        return;
                    }
                }
                if (ControlifyActions.VMOUSE_PAGE_NEXT.on(controller).pulse().consumeAllPulses()) {
                    TomStorageQolBridge.depositMatchingToTerminal(screen, access);
                    context.playClickSound();
                    context.playNavigationHaptic(controller);
                    return;
                }
            }
            if (!canQuickCraft && ControlifyActions.VMOUSE_PAGE_DOWN.on(controller).pulse().consumeAllPulses()) {
                if (TomStorageQolBridge.depositAllToTerminal(screen)) {
                    context.playClickSound();
                    context.playNavigationHaptic(controller);
                }
                return;
            }
        } else if (hasClientSort && !isTomsScreen && !isWorkstationWithOwnPaging && !cursorInRecipeBook) {
            if (!reiClaimsLbRb) {
                boolean preferPlayer = shouldPreferPlayerSort(access);
                Button sortBtn = ClientSortBridge.findSortButton(screen, preferPlayer);
                if (sortBtn != null && ControlifyActions.VMOUSE_PAGE_PREV.on(controller).pulse().consumeAllPulses()) {
                    sortBtn.onPress(new MouseButtonInfo(1, 0));
                    context.playClickSound();
                    context.playNavigationHaptic(controller);
                    return;
                }
                Button matchBtn = ClientSortBridge.findMatchTransferButton(screen);
                if (matchBtn != null && ControlifyActions.VMOUSE_PAGE_NEXT.on(controller).pulse().consumeAllPulses()) {
                    matchBtn.onPress(new MouseButtonInfo(1, 0));
                    context.playClickSound();
                    context.playNavigationHaptic(controller);
                    return;
                }
            }
            if (!canQuickCraft) {
                Button transferAllBtn = ClientSortBridge.findTransferToContainerButton(screen);
                if (transferAllBtn != null && ControlifyActions.VMOUSE_PAGE_DOWN.on(controller).pulse().consumeAllPulses()) {
                    transferAllBtn.onPress(new MouseButtonInfo(1, 0));
                    context.playClickSound();
                    context.playNavigationHaptic(controller);
                    return;
                }
            }
        }

        next.run();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, float partialTick, Controller controller, Runnable next) {
        next.run();
        if (MinecraftUtil.getScreen() != screen
                || !GuideOverlayHelper.shouldRenderGuides(context, controller)
                || !(screen instanceof ContainerScreenBehaviour.Access access)) {
            return;
        }

        AbstractContainerMenu menu = screen.getMenu();
        Slot resultSlot = findResultSlot(menu);
        boolean isCraftingScreen = resultSlot != null;
        boolean cursorInRecipeBook = isCursorInOpenRecipeBook(screen);
        boolean craftingGridNonEmpty = isCraftingScreen && hasCraftingGridItems(menu);
        boolean canQuickCraft = isCraftingScreen && resultSlot.hasItem();

        // 1. On-button / on-slot glyphs (highest priority!)
        if (hasTomsStorage && isTomsScreen && !craftingGridNonEmpty) {
            EditBox searchBox = TomStorageQolBridge.getSearchField(screen);
            if (searchBox != null && searchBox.isVisible()) {
                GuideOverlayHelper.drawWidgetBadge(
                        graphics, searchBox, ControlifyActions.INV_SWAP_OFFHAND, GuideOverlayHelper.BadgeSide.ABOVE);
            }
        }

        if (isCraftingScreen) {
            ImageButton recipeBtn = findRecipeBookToggleButton();
            if (recipeBtn != null && recipeBtn.isVisible() && recipeBtn.isActive()) {
                GuideOverlayHelper.drawWidgetBadge(
                        graphics, recipeBtn, ControlifyActions.GUI_DONE, GuideOverlayHelper.BadgeSide.ABOVE);
            }
            if (canQuickCraft) {
                int leftPos = getIntField(LEFT_POS_FIELD, 0);
                int topPos = getIntField(TOP_POS_FIELD, 0);
                GuideOverlayHelper.drawRectBadge(
                        graphics,
                        leftPos + resultSlot.x,
                        topPos + resultSlot.y,
                        16,
                        16,
                        ControlifyActions.VMOUSE_PAGE_DOWN,
                        GuideOverlayHelper.BadgeSide.TOP_RIGHT_CORNER);
            }
        }

        adaptTomsClientSortButtonsIfNeeded();
        boolean reiClaimsLbRb = hasRei && ReiOverlayContainerBehaviour.shouldClaimLbRbForReiPaging(
                screen, hasClientSort, isTomsScreen, isWorkstationWithOwnPaging, cursorInRecipeBook);
        Button activeSortBtn = null;
        Button activeMatchBtn = null;
        Button activeTransferAllBtn = null;
        boolean clientSortBadgesFallbackToCorner = false;
        if (hasClientSort && !isTomsScreen && !isWorkstationWithOwnPaging && !cursorInRecipeBook) {
            if (!reiClaimsLbRb) {
                boolean preferPlayer = shouldPreferPlayerSort(access);
                activeSortBtn = ClientSortBridge.findSortButton(screen, preferPlayer);
                activeMatchBtn = ClientSortBridge.findMatchTransferButton(screen);
            }
            if (!canQuickCraft) {
                activeTransferAllBtn = ClientSortBridge.findTransferToContainerButton(screen);
            }
            Button sampleBtn = activeSortBtn != null ? activeSortBtn
                    : (activeMatchBtn != null ? activeMatchBtn : activeTransferAllBtn);
            if (sampleBtn != null && hasRei && ReiOverlayBridge.isMouseOverOverlay(
                    sampleBtn.getX() + sampleBtn.getWidth() + 10, sampleBtn.getY() + 6)) {
                clientSortBadgesFallbackToCorner = true;
            } else {
                if (activeSortBtn != null) {
                    GuideOverlayHelper.drawWidgetBadge(
                            graphics, activeSortBtn, ControlifyActions.VMOUSE_PAGE_PREV, GuideOverlayHelper.BadgeSide.RIGHT);
                }
                if (activeMatchBtn != null) {
                    GuideOverlayHelper.drawWidgetBadge(
                            graphics, activeMatchBtn, ControlifyActions.VMOUSE_PAGE_NEXT, GuideOverlayHelper.BadgeSide.RIGHT);
                }
                if (activeTransferAllBtn != null) {
                    GuideOverlayHelper.drawWidgetBadge(
                            graphics, activeTransferAllBtn, ControlifyActions.VMOUSE_PAGE_DOWN, GuideOverlayHelper.BadgeSide.RIGHT);
                }
            }
        }

        // 2. Compact bottom-left corner guide for actions without a dedicated button (or when REI sits flush adjacent)
        List<GuideOverlayHelper.GuideEntry> leftGuides = new ArrayList<>(6);
        if (hasRei && !resolveHoveredItemForRei(access).isEmpty()) {
            leftGuides.add(GuideOverlayHelper.GuideEntry.of(
                    ControlifyActions.VMOUSE_SHIFT, "查合成 / 长按查用途"));
        }
        if (clientSortBadgesFallbackToCorner) {
            if (activeSortBtn != null) {
                leftGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_PAGE_PREV, "整理"));
            }
            if (activeMatchBtn != null) {
                leftGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_PAGE_NEXT, "放入同类"));
            }
            if (activeTransferAllBtn != null) {
                leftGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_PAGE_DOWN, "全部放入"));
            }
        }
        if (hasTomsStorage && isTomsScreen && !cursorInRecipeBook) {
            if (!reiClaimsLbRb) {
                if (hasClientSort && ClientSortBridge.findSortButton(screen, true) != null) {
                    leftGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_PAGE_PREV, "整理背包"));
                }
                leftGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_PAGE_NEXT, "放入同类"));
            }
            if (!canQuickCraft) {
                leftGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_PAGE_DOWN, "全部放入终端"));
            }
        }
        if (isCraftingScreen) {
            if (canQuickCraft) {
                leftGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_PAGE_DOWN, "一键全合"));
                leftGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_PAGE_UP, "合成1个"));
            }
            if (craftingGridNonEmpty) {
                leftGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.INV_SWAP_OFFHAND, "清空合成格"));
            }
            if (menu.getCarried().getCount() > 1) {
                leftGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.INV_TAKE_HALF, "按住划过铺1格"));
            }
        }
        if (!leftGuides.isEmpty()) {
            GuideOverlayHelper.drawCornerGuides(graphics, leftGuides, List.of(), 8, 8, 58);
        }
    }

    private void adaptTomsClientSortButtonsIfNeeded() {
        if (!hasClientSort || !hasTomsStorage || !isTomsScreen || !(screen instanceof ContainerScreenBehaviour.Access access)) {
            return;
        }
        int leftPos = getIntField(LEFT_POS_FIELD, 0);
        ClientSortBridge.adaptForTomsStorage(
                screen,
                leftPos,
                () -> {
                    TomStorageQolBridge.depositMatchingToTerminal(screen, access);
                    context.playClickSound();
                },
                () -> {
                    if (TomStorageQolBridge.depositAllToTerminal(screen)) {
                        context.playClickSound();
                    }
                });
    }

    private ItemStack resolveHoveredItemForRei(ContainerScreenBehaviour.Access access) {
        Slot hovered = access.controlify$getHoveredSlot();
        if (hovered != null && hovered.hasItem()) {
            return hovered.getItem();
        }
        if (hasTomsStorage && isTomsScreen) {
            ItemStack tomStack = TomStorageQolBridge.getHoveredStorageStack(screen);
            if (!tomStack.isEmpty()) {
                return tomStack;
            }
        }
        return ReiOverlayBridge.getFocusedOverlayItemStack();
    }

    private void handleCraftingDragPaint(
            Controller controller, ContainerScreenBehaviour.Access access, AbstractContainerMenu menu) {
        Slot hovered = access.controlify$getHoveredSlot();
        boolean isCraftingSlot = hovered != null && hovered.container instanceof CraftingContainer;
        boolean xHeld = ControlifyActions.INV_TAKE_HALF.on(controller).latch().isLatchActive();
        ItemStack carried = menu.getCarried();

        boolean newlyEntered = dragPaint.onTick(xHeld, !carried.isEmpty(), isCraftingSlot ? hovered.index : -1);
        if (newlyEntered && isCraftingSlot) {
            boolean canPlaceOne = !hovered.hasItem()
                    || (ItemStack.isSameItemSameComponents(hovered.getItem(), carried)
                    && hovered.getItem().getCount() < hovered.getMaxStackSize(carried));
            if (canPlaceOne) {
                access.controlify$clickSlot(hovered, hovered.index, 1, ContainerInput.PICKUP);
                context.playNavigationHaptic(controller);
            }
        }
        if (dragPaint.isActive()) {
            ControlifyActions.INV_TAKE_HALF.on(controller).pulse().consumeAllPulses();
            ControlifyActions.VMOUSE_RCLICK.on(controller).pulse().consumeAllPulses();
        }
    }

    private static Slot findResultSlot(AbstractContainerMenu menu) {
        for (Slot slot : menu.slots) {
            if (slot instanceof ResultSlot && slot.isActive()) {
                return slot;
            }
        }
        return null;
    }

    private static boolean hasCraftingGridItems(AbstractContainerMenu menu) {
        for (Slot slot : menu.slots) {
            if (slot.container instanceof CraftingContainer && slot.hasItem()) {
                return true;
            }
        }
        return false;
    }

    private static void clearCraftingGrid(ContainerScreenBehaviour.Access access, AbstractContainerMenu menu) {
        for (Slot slot : menu.slots) {
            if (slot.container instanceof CraftingContainer && slot.hasItem()) {
                access.controlify$clickSlot(slot, slot.index, 0, ContainerInput.QUICK_MOVE);
            }
        }
    }

    static boolean isCursorInOpenRecipeBook(AbstractContainerScreen<?> screen) {
        RecipeBookComponent<?> comp = getRecipeBookComponent(screen);
        if (comp == null || !comp.isVisible()) {
            return false;
        }
        if (comp.isWidthTooNarrow()) {
            return true;
        }
        int leftPos = getStaticIntField(screen, LEFT_POS_FIELD, 0);
        Minecraft mc = Minecraft.getInstance();
        double mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
        return mx < leftPos;
    }

    private static RecipeBookComponent<?> getRecipeBookComponent(AbstractContainerScreen<?> screen) {
        try {
            if (screen instanceof AbstractRecipeBookScreen<?> && RECIPE_BOOK_FIELD != null) {
                return (RecipeBookComponent<?>) RECIPE_BOOK_FIELD.get(screen);
            }
            if (TOMS_RECIPE_BOOK_FIELD != null && TOMS_RECIPE_BOOK_FIELD.getDeclaringClass().isInstance(screen)) {
                return (RecipeBookComponent<?>) TOMS_RECIPE_BOOK_FIELD.get(screen);
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return null;
    }

    private ImageButton findRecipeBookToggleButton() {
        for (GuiEventListener child : screen.children()) {
            if (child instanceof ImageButton imgBtn
                    && imgBtn.getWidth() == 20
                    && imgBtn.getHeight() == 18) {
                return imgBtn;
            }
        }
        return null;
    }

    private boolean shouldPreferPlayerSort(ContainerScreenBehaviour.Access access) {
        Slot hovered = access.controlify$getHoveredSlot();
        if (hovered != null) {
            return hovered.container instanceof Inventory;
        }
        Minecraft mc = Minecraft.getInstance();
        double my = mc.mouseHandler.getScaledYPos(mc.getWindow());
        int topPos = getIntField(TOP_POS_FIELD, 0);
        return my > topPos + 82;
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

    static boolean craftOneToInventory(
            ContainerScreenBehaviour.Access access, AbstractContainerMenu menu, Slot resultSlot) {
        if (resultSlot == null || !resultSlot.hasItem()) {
            return false;
        }
        ItemStack outputPreview = resultSlot.getItem().copy();
        if (outputPreview.isEmpty()) {
            return false;
        }

        ItemStack initialCarried = menu.getCarried();
        if (initialCarried.isEmpty()) {
            if (!canFitEntireStack(menu, outputPreview, null)) {
                // Inventory full: fall back to picking 1 crafted batch onto cursor
                access.controlify$clickSlot(resultSlot, resultSlot.index, 0, ContainerInput.PICKUP);
                return true;
            }
            access.controlify$clickSlot(resultSlot, resultSlot.index, 0, ContainerInput.PICKUP);
            depositCarriedIntoPlayerInventory(access, menu, null);
            return true;
        }

        // Player is holding items on the cursor (e.g. remaining ingredients while manual-crafting!):
        // 1) If holding the exact same item with room on cursor and room in inventory:
        if (ItemStack.isSameItemSameComponents(initialCarried, outputPreview)
                && initialCarried.getCount() + outputPreview.getCount() <= initialCarried.getMaxStackSize()) {
            ItemStack combined = initialCarried.copyWithCount(initialCarried.getCount() + outputPreview.getCount());
            if (canFitEntireStack(menu, combined, null)) {
                access.controlify$clickSlot(resultSlot, resultSlot.index, 0, ContainerInput.PICKUP);
                depositCarriedIntoPlayerInventory(access, menu, null);
                return true;
            }
        }

        // 2) Temporarily park carried item into the last empty backpack slot, craft 1 batch into inventory,
        //    then restore the player's carried item back to their cursor (leaves no gap in hotbar)!
        Slot tempSlot = findLastEmptyPlayerSlot(menu);
        if (tempSlot == null || !tempSlot.mayPlace(initialCarried) || !canFitEntireStack(menu, outputPreview, tempSlot)) {
            return false;
        }
        access.controlify$clickSlot(tempSlot, tempSlot.index, 0, ContainerInput.PICKUP);
        if (!menu.getCarried().isEmpty()) {
            return false;
        }
        access.controlify$clickSlot(resultSlot, resultSlot.index, 0, ContainerInput.PICKUP);
        depositCarriedIntoPlayerInventory(access, menu, tempSlot);
        if (menu.getCarried().isEmpty() && tempSlot.hasItem()) {
            access.controlify$clickSlot(tempSlot, tempSlot.index, 0, ContainerInput.PICKUP);
        }
        return true;
    }

    private static void depositCarriedIntoPlayerInventory(
            ContainerScreenBehaviour.Access access, AbstractContainerMenu menu, Slot excludedSlot) {
        // At most 4 clicks handles partial stack top-ups followed by an empty slot
        for (int step = 0; step < 4 && !menu.getCarried().isEmpty(); step++) {
            Slot dest = findBestDepositSlot(menu, menu.getCarried(), excludedSlot);
            if (dest == null) {
                break;
            }
            int beforeCount = menu.getCarried().getCount();
            access.controlify$clickSlot(dest, dest.index, 0, ContainerInput.PICKUP);
            if (!menu.getCarried().isEmpty() && menu.getCarried().getCount() >= beforeCount) {
                break;
            }
        }
    }

    private static boolean canFitEntireStack(
            AbstractContainerMenu menu, ItemStack stackToStore, Slot excludedSlot) {
        int remaining = stackToStore.getCount();
        for (Slot slot : menu.slots) {
            if (slot == excludedSlot || !isNormalPlayerInventorySlot(slot) || !slot.mayPlace(stackToStore)) {
                continue;
            }
            int max = Math.min(slot.getMaxStackSize(stackToStore), stackToStore.getMaxStackSize());
            if (!slot.hasItem()) {
                remaining -= max;
            } else if (ItemStack.isSameItemSameComponents(slot.getItem(), stackToStore)) {
                remaining -= Math.max(0, max - slot.getItem().getCount());
            }
            if (remaining <= 0) {
                return true;
            }
        }
        return false;
    }

    private static Slot findBestDepositSlot(
            AbstractContainerMenu menu, ItemStack stackToStore, Slot excludedSlot) {
        // 1. Existing matching non-full stack in hotbar (0..8), then main inventory (9..35)
        for (int pass = 0; pass < 2; pass++) {
            boolean hotbarPass = (pass == 0);
            for (Slot slot : menu.slots) {
                if (slot == excludedSlot || !isNormalPlayerInventorySlot(slot) || !slot.hasItem()) {
                    continue;
                }
                if ((slot.getContainerSlot() < 9) != hotbarPass || !slot.mayPlace(stackToStore)) {
                    continue;
                }
                int max = Math.min(slot.getMaxStackSize(stackToStore), stackToStore.getMaxStackSize());
                if (ItemStack.isSameItemSameComponents(slot.getItem(), stackToStore)
                        && slot.getItem().getCount() < max) {
                    return slot;
                }
            }
        }
        // 2. Empty slot in hotbar (0..8), then main inventory (9..35)
        return findEmptyPlayerSlot(menu, excludedSlot);
    }

    private static Slot findEmptyPlayerSlot(AbstractContainerMenu menu, Slot excludedSlot) {
        for (int pass = 0; pass < 2; pass++) {
            boolean hotbarPass = (pass == 0);
            for (Slot slot : menu.slots) {
                if (slot == excludedSlot || !isNormalPlayerInventorySlot(slot) || slot.hasItem()) {
                    continue;
                }
                if ((slot.getContainerSlot() < 9) == hotbarPass) {
                    return slot;
                }
            }
        }
        return null;
    }

    private static Slot findLastEmptyPlayerSlot(AbstractContainerMenu menu) {
        // Prefer main backpack (35 down to 9) over hotbar (8 down to 0) so temporary parking never leaves a hotbar gap
        for (int pass = 0; pass < 2; pass++) {
            boolean backpackPass = (pass == 0);
            for (int i = menu.slots.size() - 1; i >= 0; i--) {
                Slot slot = menu.slots.get(i);
                if (!isNormalPlayerInventorySlot(slot) || slot.hasItem()) {
                    continue;
                }
                if ((slot.getContainerSlot() >= 9) == backpackPass) {
                    return slot;
                }
            }
        }
        return null;
    }

    private static boolean isNormalPlayerInventorySlot(Slot slot) {
        return slot != null
                && slot.isActive()
                && !slot.isFake()
                && slot.container instanceof Inventory
                && slot.getContainerSlot() >= 0
                && slot.getContainerSlot() < 36;
    }

    private int getIntField(Field f, int fallback) {
        return getStaticIntField(screen, f, fallback);
    }

    private static int getStaticIntField(AbstractContainerScreen<?> target, Field f, int fallback) {
        if (f == null || target == null) {
            return fallback;
        }
        try {
            return f.getInt(target);
        } catch (ReflectiveOperationException e) {
            return fallback;
        }
    }
}
