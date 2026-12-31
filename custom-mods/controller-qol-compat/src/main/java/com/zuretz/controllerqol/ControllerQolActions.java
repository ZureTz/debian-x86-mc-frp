package com.zuretz.controllerqol;

import dev.isxander.controlify.api.action.ActionAccessor;
import dev.isxander.controlify.api.action.ActionEvents;
import dev.isxander.controlify.api.action.ActionSpec;
import dev.isxander.controlify.api.action.BuiltinActionLayers;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

final class ControllerQolActions {
    static final Identifier HOTBAR_WHEEL_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "hotbar_wheel");
    static final Identifier LAST_HOTBAR_SLOT_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "last_hotbar_slot");
    static final Identifier TOGGLE_SPRINT_MODE_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "toggle_sprint_mode");

    static final Identifier MAP_PAN_UP_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "map_pan_up");
    static final Identifier MAP_PAN_DOWN_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "map_pan_down");
    static final Identifier MAP_PAN_LEFT_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "map_pan_left");
    static final Identifier MAP_PAN_RIGHT_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "map_pan_right");
    static final Identifier MAP_ZOOM_IN_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "map_zoom_in");
    static final Identifier MAP_ZOOM_OUT_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "map_zoom_out");
    static final Identifier SCREEN_RS_ACTION_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "screen_rs_action");

    static final Identifier TECH_QUICK_MENU_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "tech_quick_menu");
    static final Identifier LITEMATICA_MAIN_MENU_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "litematica_main_menu");
    static final Identifier SYNCMATICA_SHARED_LIST_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "syncmatica_shared_list");
    static final Identifier LITEMATICA_TOGGLE_RENDER_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "litematica_toggle_render");
    static final Identifier LITEMATICA_TOGGLE_EASY_PLACE_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "litematica_toggle_easy_place");
    static final Identifier LITEMATICA_LAYER_UP_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "litematica_layer_up");
    static final Identifier LITEMATICA_LAYER_DOWN_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "litematica_layer_down");
    static final Identifier MINIHUD_TOGGLE_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "minihud_toggle");

    static volatile ActionAccessor HOTBAR_WHEEL;
    static volatile ActionAccessor LAST_HOTBAR_SLOT;
    static volatile ActionAccessor TOGGLE_SPRINT_MODE;

    static volatile ActionAccessor MAP_PAN_UP;
    static volatile ActionAccessor MAP_PAN_DOWN;
    static volatile ActionAccessor MAP_PAN_LEFT;
    static volatile ActionAccessor MAP_PAN_RIGHT;
    static volatile ActionAccessor MAP_ZOOM_IN;
    static volatile ActionAccessor MAP_ZOOM_OUT;
    static volatile ActionAccessor SCREEN_RS_ACTION;

    static volatile ActionAccessor TECH_QUICK_MENU;
    static volatile ActionAccessor LITEMATICA_MAIN_MENU;
    static volatile ActionAccessor SYNCMATICA_SHARED_LIST;
    static volatile ActionAccessor LITEMATICA_TOGGLE_RENDER;
    static volatile ActionAccessor LITEMATICA_TOGGLE_EASY_PLACE;
    static volatile ActionAccessor LITEMATICA_LAYER_UP;
    static volatile ActionAccessor LITEMATICA_LAYER_DOWN;
    static volatile ActionAccessor MINIHUD_TOGGLE;

    private ControllerQolActions() {
    }

    static void register() {
        Component hotbarCategory = Component.translatable("controller_qol_compat.category.hotbar");
        Component guiCategory = Component.translatable("controller_qol_compat.category.gui");
        Component techCategory = Component.translatable("controller_qol_compat.category.tech");

        ActionEvents.REGISTER_ACTIONS.subscribe(registry -> {
            HOTBAR_WHEEL = registry.register(ActionSpec.builder()
                    .id(HOTBAR_WHEEL_ID)
                    .name(Component.translatable("controller_qol_compat.action.hotbar_wheel"))
                    .description(Component.translatable("controller_qol_compat.action.hotbar_wheel.desc"))
                    .category(hotbarCategory)
                    .layer(BuiltinActionLayers.IN_GAME)
                    .build());

            LAST_HOTBAR_SLOT = registry.register(ActionSpec.builder()
                    .id(LAST_HOTBAR_SLOT_ID)
                    .name(Component.translatable("controller_qol_compat.action.last_hotbar_slot"))
                    .description(Component.translatable("controller_qol_compat.action.last_hotbar_slot.desc"))
                    .category(hotbarCategory)
                    .layer(BuiltinActionLayers.IN_GAME)
                    .build());

            TOGGLE_SPRINT_MODE = registry.register(ActionSpec.builder()
                    .id(TOGGLE_SPRINT_MODE_ID)
                    .name(Component.translatable("controller_qol_compat.action.toggle_sprint_mode"))
                    .description(Component.translatable("controller_qol_compat.action.toggle_sprint_mode.desc"))
                    .category(hotbarCategory)
                    .layer(BuiltinActionLayers.IN_GAME)
                    .build());

            MAP_PAN_UP = registry.register(ActionSpec.builder()
                    .id(MAP_PAN_UP_ID)
                    .name(Component.translatable("controller_qol_compat.action.map_pan_up"))
                    .description(Component.translatable("controller_qol_compat.action.map_pan.desc"))
                    .category(guiCategory)
                    .layer(BuiltinActionLayers.V_MOUSE_CURSOR)
                    .build());

            MAP_PAN_DOWN = registry.register(ActionSpec.builder()
                    .id(MAP_PAN_DOWN_ID)
                    .name(Component.translatable("controller_qol_compat.action.map_pan_down"))
                    .description(Component.translatable("controller_qol_compat.action.map_pan.desc"))
                    .category(guiCategory)
                    .layer(BuiltinActionLayers.V_MOUSE_CURSOR)
                    .build());

            MAP_PAN_LEFT = registry.register(ActionSpec.builder()
                    .id(MAP_PAN_LEFT_ID)
                    .name(Component.translatable("controller_qol_compat.action.map_pan_left"))
                    .description(Component.translatable("controller_qol_compat.action.map_pan.desc"))
                    .category(guiCategory)
                    .layer(BuiltinActionLayers.V_MOUSE_CURSOR)
                    .build());

            MAP_PAN_RIGHT = registry.register(ActionSpec.builder()
                    .id(MAP_PAN_RIGHT_ID)
                    .name(Component.translatable("controller_qol_compat.action.map_pan_right"))
                    .description(Component.translatable("controller_qol_compat.action.map_pan.desc"))
                    .category(guiCategory)
                    .layer(BuiltinActionLayers.V_MOUSE_CURSOR)
                    .build());

            MAP_ZOOM_IN = registry.register(ActionSpec.builder()
                    .id(MAP_ZOOM_IN_ID)
                    .name(Component.translatable("controller_qol_compat.action.map_zoom_in"))
                    .description(Component.translatable("controller_qol_compat.action.map_zoom.desc"))
                    .category(guiCategory)
                    .layer(BuiltinActionLayers.V_MOUSE_CURSOR)
                    .build());

            MAP_ZOOM_OUT = registry.register(ActionSpec.builder()
                    .id(MAP_ZOOM_OUT_ID)
                    .name(Component.translatable("controller_qol_compat.action.map_zoom_out"))
                    .description(Component.translatable("controller_qol_compat.action.map_zoom.desc"))
                    .category(guiCategory)
                    .layer(BuiltinActionLayers.V_MOUSE_CURSOR)
                    .build());

            SCREEN_RS_ACTION = registry.register(ActionSpec.builder()
                    .id(SCREEN_RS_ACTION_ID)
                    .name(Component.translatable("controller_qol_compat.action.screen_rs_action"))
                    .description(Component.translatable("controller_qol_compat.action.screen_rs_action.desc"))
                    .category(guiCategory)
                    .layer(BuiltinActionLayers.ANY_SCREEN)
                    .build());

            if (TechModBridge.hasAnyTechMod()) {
                TECH_QUICK_MENU = registry.register(ActionSpec.builder()
                        .id(TECH_QUICK_MENU_ID)
                        .name(Component.translatable("controller_qol_compat.action.tech_quick_menu"))
                        .description(Component.translatable("controller_qol_compat.action.tech_quick_menu.desc"))
                        .category(techCategory)
                        .layer(BuiltinActionLayers.IN_GAME)
                        .build());

                if (TechModBridge.hasLitematica()) {
                    LITEMATICA_MAIN_MENU = registry.register(ActionSpec.builder()
                            .id(LITEMATICA_MAIN_MENU_ID)
                            .name(Component.translatable("controller_qol_compat.action.litematica_main_menu"))
                            .description(Component.translatable("controller_qol_compat.action.litematica_main_menu.desc"))
                            .category(techCategory)
                            .layer(BuiltinActionLayers.IN_GAME)
                            .build());

                    LITEMATICA_TOGGLE_RENDER = registry.register(ActionSpec.builder()
                            .id(LITEMATICA_TOGGLE_RENDER_ID)
                            .name(Component.translatable("controller_qol_compat.action.litematica_toggle_render"))
                            .description(Component.translatable("controller_qol_compat.action.litematica_toggle_render.desc"))
                            .category(techCategory)
                            .layer(BuiltinActionLayers.IN_GAME)
                            .build());

                    LITEMATICA_TOGGLE_EASY_PLACE = registry.register(ActionSpec.builder()
                            .id(LITEMATICA_TOGGLE_EASY_PLACE_ID)
                            .name(Component.translatable("controller_qol_compat.action.litematica_toggle_easy_place"))
                            .description(Component.translatable("controller_qol_compat.action.litematica_toggle_easy_place.desc"))
                            .category(techCategory)
                            .layer(BuiltinActionLayers.IN_GAME)
                            .build());

                    LITEMATICA_LAYER_UP = registry.register(ActionSpec.builder()
                            .id(LITEMATICA_LAYER_UP_ID)
                            .name(Component.translatable("controller_qol_compat.action.litematica_layer_up"))
                            .description(Component.translatable("controller_qol_compat.action.litematica_layer_up.desc"))
                            .category(techCategory)
                            .layer(BuiltinActionLayers.IN_GAME)
                            .build());

                    LITEMATICA_LAYER_DOWN = registry.register(ActionSpec.builder()
                            .id(LITEMATICA_LAYER_DOWN_ID)
                            .name(Component.translatable("controller_qol_compat.action.litematica_layer_down"))
                            .description(Component.translatable("controller_qol_compat.action.litematica_layer_down.desc"))
                            .category(techCategory)
                            .layer(BuiltinActionLayers.IN_GAME)
                            .build());
                }

                if (TechModBridge.hasSyncmatica()) {
                    SYNCMATICA_SHARED_LIST = registry.register(ActionSpec.builder()
                            .id(SYNCMATICA_SHARED_LIST_ID)
                            .name(Component.translatable("controller_qol_compat.action.syncmatica_shared_list"))
                            .description(Component.translatable("controller_qol_compat.action.syncmatica_shared_list.desc"))
                            .category(techCategory)
                            .layer(BuiltinActionLayers.IN_GAME)
                            .build());
                }

                if (TechModBridge.hasMiniHud()) {
                    MINIHUD_TOGGLE = registry.register(ActionSpec.builder()
                            .id(MINIHUD_TOGGLE_ID)
                            .name(Component.translatable("controller_qol_compat.action.minihud_toggle"))
                            .description(Component.translatable("controller_qol_compat.action.minihud_toggle.desc"))
                            .category(techCategory)
                            .layer(BuiltinActionLayers.IN_GAME)
                            .build());
                }
            }
        });
    }
}
