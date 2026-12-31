package com.zuretz.controllerqol;

import dev.isxander.controlify.api.screenop.ScreenBehaviourRegistry;
import dev.isxander.controlify.api.screenop.ScreenContext;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;

final class VanillaWorkstationRegistrar {
    private static final int PRIORITY = 10;

    private VanillaWorkstationRegistrar() {
    }

    @SuppressWarnings("unchecked")
    static void register(ScreenBehaviourRegistry registry, boolean hasRei) {
        registry.register(
                MerchantScreen.class,
                PRIORITY,
                ctx -> new MerchantScreenBehaviour((ScreenContext<? extends MerchantScreen>) ctx, hasRei));
        registry.register(
                StonecutterScreen.class,
                PRIORITY,
                ctx -> new StonecutterScreenBehaviour((ScreenContext<? extends StonecutterScreen>) ctx, hasRei));
        registry.register(
                EnchantmentScreen.class,
                PRIORITY,
                ctx -> new EnchantmentScreenBehaviour((ScreenContext<? extends EnchantmentScreen>) ctx, hasRei));
    }
}
