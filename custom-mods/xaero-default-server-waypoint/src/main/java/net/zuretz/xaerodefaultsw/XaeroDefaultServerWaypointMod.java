package net.zuretz.xaerodefaultsw;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

public final class XaeroDefaultServerWaypointMod implements ClientModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("xaero-default-server-waypoint");
    private static final String XAERO_ADD_SCREEN = "xaero.common.gui.GuiAddWaypoint";
    private static final String SW_CLIENT_MOD = "_959.server_waypoint.common.client.WaypointClientMod";
    private static final String SW_ADD_SCREEN = "_959.server_waypoint.common.client.gui.screens.WaypointAddScreen";
    private static final String SW_WAYPOINT_POS = "_959.server_waypoint.core.waypoint.WaypointPos";
    private static final String SW_MC_HELPER = "_959.server_waypoint.common.client.util.MinecraftClientHelper";
    private static final String SW_XAERO_HELPER = "_959.server_waypoint.common.client.integrations.XaerosWorldMapWaypointHelper";

    private final Set<Screen> handledScreens = Collections.newSetFromMap(new WeakHashMap<>());
    private AutoWaypointConfig config;
    private volatile boolean reflectionFailedLogged = false;

    @Override
    public void onInitializeClient() {
        this.config = new AutoWaypointConfig(
                FabricLoader.getInstance().getConfigDir().resolve("xaero-default-server-waypoint.properties")
        );
        ScreenEvents.AFTER_INIT.register(this::onScreenAfterInit);
        LOGGER.info("[XaeroDefaultSW] Initialized zero-mixin Xaero -> Server Waypoint add-screen redirect.");
    }

    private void onScreenAfterInit(Minecraft client, Screen screen, int scaledWidth, int scaledHeight) {
        if (screen == null || !XAERO_ADD_SCREEN.equals(screen.getClass().getName())) {
            return;
        }
        if (!handledScreens.add(screen)) {
            return;
        }
        if (!config.isEnabled()) {
            return;
        }
        try {
            Object swMod = getServerWaypointClientInstance();
            if (swMod == null || !isServerWaypointReady(swMod)) {
                return;
            }

            boolean adding = getBooleanField(screen, "adding", false);
            List<?> waypointsEdited = (List<?>) getFieldValue(screen, "waypointsEdited");
            boolean editedEmpty = (waypointsEdited == null || waypointsEdited.isEmpty());

            int disabledOrTemp = 0;
            String xText = null;
            String yText = null;
            String zText = null;
            List<?> editForms = (List<?>) getFieldValue(screen, "editForms");
            if (editForms != null && !editForms.isEmpty()) {
                Object form = editForms.get(0);
                disabledOrTemp = getIntField(form, "disabledOrTemporary", 0);
                xText = (String) getFieldValue(form, "xText");
                yText = (String) getFieldValue(form, "yText");
                zText = (String) getFieldValue(form, "zText");
            }

            if (!CoordParser.shouldRedirect(
                    true,
                    true,
                    adding,
                    editedEmpty,
                    disabledOrTemp,
                    config.isSkipTemporaryWaypoints()
            )) {
                return;
            }

            boolean hasForced = getBooleanField(screen, "hasForcedPlayerPos", false);
            int forcedX = getIntField(screen, "forcedPlayerX", 0);
            int forcedY = getIntField(screen, "forcedPlayerY", Short.MAX_VALUE);
            int forcedZ = getIntField(screen, "forcedPlayerZ", 0);

            int[] fallbackPos = getFallbackBlockPos(client);
            int x = CoordParser.resolveCoord(xText, hasForced, forcedX, fallbackPos[0], false);
            int y = CoordParser.resolveCoord(yText, hasForced, forcedY, fallbackPos[1], true);
            int z = CoordParser.resolveCoord(zText, hasForced, forcedZ, fallbackPos[2], false);

            String dimName = resolveDimensionName(screen, swMod);
            Screen parent = (Screen) getFieldValue(screen, "parent");

            Class<?> posClass = Class.forName(SW_WAYPOINT_POS);
            Constructor<?> posCtor = posClass.getConstructor(int.class, int.class, int.class);
            Object waypointPos = posCtor.newInstance(x, y, z);

            Class<?> addScreenClass = Class.forName(SW_ADD_SCREEN);
            Constructor<?> addCtor = addScreenClass.getConstructor(
                    Screen.class, String.class, String.class, posClass
            );
            Screen serverAddScreen = (Screen) addCtor.newInstance(
                    parent, dimName, config.getDefaultList(), waypointPos
            );

            Class<?> mcHelperClass = Class.forName(SW_MC_HELPER);
            Method setScreenMethod = mcHelperClass.getMethod("setScreen", Minecraft.class, Screen.class);

            client.execute(() -> {
                try {
                    setScreenMethod.invoke(null, client, serverAddScreen);
                } catch (Throwable t) {
                    LOGGER.warn("[XaeroDefaultSW] Failed to open Server Waypoint screen: {}", t.toString());
                }
            });
        } catch (Throwable t) {
            if (!reflectionFailedLogged) {
                reflectionFailedLogged = true;
                LOGGER.warn("[XaeroDefaultSW] Redirect skipped due to reflection error (falling back to Xaero): {}", t.toString());
            }
        }
    }

    private static Object getServerWaypointClientInstance() throws ReflectiveOperationException {
        Class<?> modClass = Class.forName(SW_CLIENT_MOD);
        Method getInstance = modClass.getMethod("getInstance");
        return getInstance.invoke(null);
    }

    private static boolean isServerWaypointReady(Object swMod) throws ReflectiveOperationException {
        Method getNetworkState = swMod.getClass().getMethod("getNetworkState");
        Object state = getNetworkState.invoke(swMod);
        if (state == null || !CoordParser.isServerStateReady(state.toString())) {
            return false;
        }
        // Also ensure shared collection is ready on this server
        try {
            Method collectionsMethod = swMod.getClass().getMethod("collections");
            Object collections = collectionsMethod.invoke(swMod);
            if (collections != null) {
                Class<?> sourceClass = Class.forName("_959.server_waypoint.common.client.ClientWaypointSource");
                Object sharedEnum = sourceClass.getField("SHARED").get(null);
                Method readyMethod = collections.getClass().getMethod("ready", sourceClass);
                Object ready = readyMethod.invoke(collections, sharedEnum);
                if (ready instanceof Boolean && !((Boolean) ready)) {
                    return false;
                }
            }
        } catch (Throwable ignored) {
            // Network state check alone is sufficient fallback
        }
        return true;
    }

    private static String resolveDimensionName(Screen xaeroScreen, Object swMod) {
        try {
            Object defaultWorld = getFieldValue(xaeroScreen, "defaultWorld");
            if (defaultWorld != null) {
                Class<?> helper = Class.forName(SW_XAERO_HELPER);
                for (Method m : helper.getMethods()) {
                    if ("getWaypointDimensionName".equals(m.getName()) && m.getParameterCount() == 1) {
                        Object res = m.invoke(null, defaultWorld);
                        if (res instanceof String && !((String) res).isEmpty()) {
                            return (String) res;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            Method getDim = swMod.getClass().getMethod("getCurrentDimensionName");
            Object res = getDim.invoke(swMod);
            if (res instanceof String && !((String) res).isEmpty()) {
                return (String) res;
            }
        } catch (Throwable ignored) {
        }
        return "minecraft:overworld";
    }

    private static int[] getFallbackBlockPos(Minecraft client) {
        try {
            Method getCameraEntity = client.getClass().getMethod("getCameraEntity");
            Object entity = getCameraEntity.invoke(client);
            if (entity != null) {
                Object blockPos = entity.getClass().getMethod("blockPosition").invoke(entity);
                if (blockPos != null) {
                    int bx = (Integer) blockPos.getClass().getMethod("getX").invoke(blockPos);
                    int by = (Integer) blockPos.getClass().getMethod("getY").invoke(blockPos);
                    int bz = (Integer) blockPos.getClass().getMethod("getZ").invoke(blockPos);
                    return new int[]{bx, by, bz};
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            Class<?> helper = Class.forName(SW_MC_HELPER);
            Object cam = helper.getMethod("getMainCamera", Minecraft.class).invoke(null, client);
            if (cam != null) {
                Object blockPos = cam.getClass().getMethod("blockPosition").invoke(cam);
                if (blockPos != null) {
                    int bx = (Integer) blockPos.getClass().getMethod("getX").invoke(blockPos);
                    int by = (Integer) blockPos.getClass().getMethod("getY").invoke(blockPos);
                    int bz = (Integer) blockPos.getClass().getMethod("getZ").invoke(blockPos);
                    return new int[]{bx, by, bz};
                }
            }
        } catch (Throwable ignored) {
        }
        return new int[]{0, 64, 0};
    }

    private static Field findField(Class<?> cls, String name) throws NoSuchFieldException {
        Class<?> cur = cls;
        while (cur != null) {
            try {
                Field f = cur.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object getFieldValue(Object target, String name) {
        try {
            return findField(target.getClass(), name).get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean getBooleanField(Object target, String name, boolean def) {
        Object val = getFieldValue(target, name);
        return (val instanceof Boolean) ? (Boolean) val : def;
    }

    private static int getIntField(Object target, String name, int def) {
        Object val = getFieldValue(target, name);
        return (val instanceof Integer) ? (Integer) val : def;
    }
}
