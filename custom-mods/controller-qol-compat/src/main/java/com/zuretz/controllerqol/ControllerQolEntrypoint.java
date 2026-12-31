package com.zuretz.controllerqol;

import dev.isxander.controlify.api.ControlifyEntrypoint;
import dev.isxander.controlify.api.screenop.ScreenopEvents;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ControllerQolEntrypoint implements ControlifyEntrypoint {
    static final Logger LOGGER = LoggerFactory.getLogger("controller_qol_compat");

    @Override
    public void onControlifyInitialize() {
        ControllerQolActions.register();
        EditBoxKeyboardFixRegistrar.register();
        HudHotbarWheelManager.registerLookLock();
        AimFrictionManager.register();

        FabricLoader loader = FabricLoader.getInstance();
        boolean hasWorldMap = loader.isModLoaded("xaeroworldmap");
        boolean hasMinimap = loader.isModLoaded("xaerominimap");
        boolean hasServerWaypoint = loader.isModLoaded("server_waypoint");
        boolean hasRei = loader.isModLoaded("roughlyenoughitems");
        boolean hasClientSort = loader.isModLoaded("clientsort");
        boolean hasTomsStorage = loader.isModLoaded("toms_storage");
        boolean hasMalilib = loader.isModLoaded("malilib");

        ScreenopEvents.REGISTER_SCREEN_BEHAVIOURS.subscribe(registry -> {
            KeyboardScreenQolRegistrar.register(registry);
            VanillaWorkstationRegistrar.register(registry, hasRei);
            ContainerQolRegistrar.register(registry, hasClientSort, hasRei, hasTomsStorage);
            registry.<TechQuickMenuScreen>register(TechQuickMenuScreen.class, 20, TechQuickMenuBehaviour::new);
            if (hasWorldMap) {
                XaeroWorldMapRegistrar.register(registry);
            }
            if (hasMinimap) {
                XaeroWaypointsRegistrar.register(registry);
            }
            if (hasServerWaypoint) {
                ServerWaypointRegistrar.register(registry);
            }
            if (hasRei) {
                ReiDisplayRegistrar.register(registry);
            }
            if (hasMalilib) {
                MalilibScreenRegistrar.register(registry);
            }
        });

        LOGGER.info(
                "Registered Controlify QoL screen behaviours (worldMap={}, minimap={}, serverWaypoint={}, rei={}, clientSort={}, malilib={}).",
                hasWorldMap, hasMinimap, hasServerWaypoint, hasRei, hasClientSort, hasMalilib);
    }
}
