package com.zuretz.controllerqol;

import dev.isxander.controlify.api.screenop.ScreenBehaviourRegistry;
import dev.isxander.controlify.api.screenop.ScreenContext;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

final class ContainerQolRegistrar {
    // Priority 15: REI overlay paging; Priority 12: Crafting & Container QoL (above Tom's 10 & vanilla 0)
    private static final int REI_OVERLAY_PRIORITY = 15;
    private static final int CONTAINER_QOL_PRIORITY = 12;

    private ContainerQolRegistrar() {
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    static void register(
            ScreenBehaviourRegistry registry,
            boolean hasClientSort,
            boolean hasRei,
            boolean hasTomsStorage) {
        if (hasRei) {
            registry.<AbstractContainerScreen>register(
                    AbstractContainerScreen.class,
                    REI_OVERLAY_PRIORITY,
                    ctx -> new ReiOverlayContainerBehaviour(
                            (ScreenContext<? extends AbstractContainerScreen<?>>) (ScreenContext<?>) ctx,
                            hasClientSort));
        }
        registry.<AbstractContainerScreen>register(
                AbstractContainerScreen.class,
                CONTAINER_QOL_PRIORITY,
                ctx -> new CraftingAndContainerQolBehaviour(
                        (ScreenContext<? extends AbstractContainerScreen<?>>) (ScreenContext<?>) ctx,
                        hasClientSort,
                        hasRei,
                        hasTomsStorage));
    }
}
