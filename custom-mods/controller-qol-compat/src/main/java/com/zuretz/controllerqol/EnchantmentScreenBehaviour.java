package com.zuretz.controllerqol;

import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.screenop.ScreenBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.api.screenop.SnapPoint;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.screenop.VirtualMouseState;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.inventory.EnchantmentOptionButton;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import net.minecraft.client.input.MouseButtonInfo;
import org.joml.Vector2d;

final class EnchantmentScreenBehaviour implements ScreenBehaviour {
    private static final Vector2d ZERO_VEC = new Vector2d(0.0, 0.0);
    private static final Field OPTIONS_FIELD = findField(EnchantmentScreen.class, "enchantmentOptions");

    private final ScreenContext<? extends EnchantmentScreen> context;
    private final EnchantmentScreen screen;
    private final boolean hasRei;
    private int selectedTier = 2;

    EnchantmentScreenBehaviour(ScreenContext<? extends EnchantmentScreen> context, boolean hasRei) {
        this.context = context;
        this.screen = context.screen();
        this.hasRei = hasRei;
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

    @Override
    public void handleInteraction(Controller controller, Runnable next) {
        if (!context.isVirtualMouseEnabled()) {
            next.run();
            return;
        }

        EnchantmentOptionButton[] options = getOptions();
        boolean hasAnyOption = hasAnyActiveOption(options);

        // Start: trigger Easy Magic's RerollButton if present & active
        Button rerollBtn = findEasyMagicRerollButton();
        if (rerollBtn != null
                && rerollBtn.isVisible()
                && rerollBtn.isActive()
                && ControlifyActions.GUI_DONE.on(controller).pulse().consumeAllPulses()) {
            rerollBtn.onPress(new MouseButtonInfo(1, 0));
            context.playClickSound();
            context.playNavigationHaptic(controller);
            return;
        }

        if (options != null && options.length == 3 && hasAnyOption) {
            ensureValidSelectedTier(options);

            // LB / RB (when cursor is not over REI): cycle between the 3 enchantment tiers and snap cursor to show Easy Magic preview tooltip!
            boolean reiHovered = isReiPaginatedHovered();
            boolean prev = !reiHovered && ControlifyActions.VMOUSE_PAGE_PREV.on(controller).pulse().consumeAllPulses();
            boolean nextOpt = !reiHovered && ControlifyActions.VMOUSE_PAGE_NEXT.on(controller).pulse().consumeAllPulses();
            if (prev || nextOpt) {
                int step = nextOpt ? 1 : -1;
                for (int tries = 0; tries < 3; tries++) {
                    selectedTier = Math.floorMod(selectedTier + step, 3);
                    if (options[selectedTier] != null && options[selectedTier].isActive()) {
                        break;
                    }
                }
                EnchantmentOptionButton targetBtn = options[selectedTier];
                if (targetBtn != null && context.virtualMouse() instanceof VirtualMouseState vms) {
                    vms.snapToPoint(
                            new SnapPoint(
                                    targetBtn.getX() + targetBtn.getWidth() / 2,
                                    targetBtn.getY() + targetBtn.getHeight() / 2,
                                    10),
                            ZERO_VEC);
                }
                context.playNavigationHaptic(controller);
                return;
            }

            // RT: confirm enchanting the selected tier!
            EnchantmentOptionButton chosen = options[selectedTier];
            if (chosen != null
                    && chosen.isVisible()
                    && chosen.isActive()
                    && ControlifyActions.VMOUSE_PAGE_DOWN.on(controller).pulse().consumeAllPulses()) {
                chosen.onPress(new MouseButtonInfo(1, 0));
                context.playNavigationHaptic(controller);
                return;
            }
        }

        next.run();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, float partialTick, Controller controller, Runnable next) {
        next.run();
        if (MinecraftUtil.getScreen() != screen || !GuideOverlayHelper.shouldRenderGuides(context, controller)) {
            return;
        }

        EnchantmentOptionButton[] options = getOptions();
        boolean hasAny = hasAnyActiveOption(options);
        Button rerollBtn = findEasyMagicRerollButton();

        if (rerollBtn != null && rerollBtn.isVisible() && rerollBtn.isActive()) {
            GuideOverlayHelper.drawWidgetBadge(
                    graphics, rerollBtn, ControlifyActions.GUI_DONE, GuideOverlayHelper.BadgeSide.ABOVE);
        }

        boolean reiHovered = isReiPaginatedHovered();
        List<GuideOverlayHelper.GuideEntry> leftGuides = new ArrayList<>(3);
        if (options != null && options.length == 3 && hasAny) {
            ensureValidSelectedTier(options);
            EnchantmentOptionButton topBtn = options[0];
            if (!reiHovered && topBtn != null) {
                GuideOverlayHelper.drawRectBadge(
                        graphics, topBtn.getX(), topBtn.getY(), topBtn.getWidth(), topBtn.getHeight(),
                        ControlifyActions.VMOUSE_PAGE_PREV, GuideOverlayHelper.BadgeSide.ABOVE);
                GuideOverlayHelper.drawRectBadge(
                        graphics, topBtn.getX() + 18, topBtn.getY(), topBtn.getWidth(), topBtn.getHeight(),
                        ControlifyActions.VMOUSE_PAGE_NEXT, GuideOverlayHelper.BadgeSide.ABOVE);
            }
            EnchantmentOptionButton selBtn = options[selectedTier];
            if (selBtn != null && selBtn.isVisible() && selBtn.isActive()) {
                GuideOverlayHelper.drawWidgetBadge(
                        graphics, selBtn, ControlifyActions.VMOUSE_PAGE_DOWN, GuideOverlayHelper.BadgeSide.RIGHT);
            }
            if (!reiHovered) {
                leftGuides.add(GuideOverlayHelper.GuideEntry.ofTwo(
                        ControlifyActions.VMOUSE_PAGE_PREV, ControlifyActions.VMOUSE_PAGE_NEXT, "选附魔档位"));
            }
            leftGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_PAGE_DOWN, "确认附魔"));
        }
        if (rerollBtn != null && rerollBtn.isVisible() && rerollBtn.isActive()) {
            leftGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.GUI_DONE, "刷新附魔词条"));
        }
        if (!leftGuides.isEmpty()) {
            GuideOverlayHelper.drawCornerGuides(graphics, leftGuides, List.of(), 8, 8, 86);
        }
    }

    private void ensureValidSelectedTier(EnchantmentOptionButton[] options) {
        if (selectedTier >= 0 && selectedTier < 3 && options[selectedTier] != null && options[selectedTier].isActive()) {
            return;
        }
        for (int i = 2; i >= 0; i--) {
            if (options[i] != null && options[i].isActive()) {
                selectedTier = i;
                return;
            }
        }
    }

    private static boolean hasAnyActiveOption(EnchantmentOptionButton[] options) {
        if (options == null) {
            return false;
        }
        for (EnchantmentOptionButton btn : options) {
            if (btn != null && btn.isVisible() && btn.isActive()) {
                return true;
            }
        }
        return false;
    }

    private Button findEasyMagicRerollButton() {
        for (GuiEventListener child : screen.children()) {
            if (child instanceof ImageButton btn && child.getClass().getName().endsWith(".RerollButton")) {
                return btn;
            }
        }
        return null;
    }

    private boolean isReiPaginatedHovered() {
        if (!hasRei) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        return ReiOverlayBridge.isPaginatedOverlayHovered(
                mc.mouseHandler.getScaledXPos(mc.getWindow()),
                mc.mouseHandler.getScaledYPos(mc.getWindow()));
    }

    private EnchantmentOptionButton[] getOptions() {
        if (OPTIONS_FIELD == null) {
            return null;
        }
        try {
            return (EnchantmentOptionButton[]) OPTIONS_FIELD.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
