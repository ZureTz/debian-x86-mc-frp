package com.zuretz.controllerqol;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * Reflection bridge to Litematica, Syncmatica, MiniHUD, and Tweakeroo so controller actions,
 * the Tech Quick Menu, and the Easy Place / Stick Tool trigger bridge work with zero compile-time
 * dependency on those optional mods and zero Mixins.
 */
final class TechModBridge {
    private static volatile Method worldUtilsDoEasyPlaceMethod;
    private static volatile boolean worldUtilsDoEasyPlaceResolved;

    private TechModBridge() {
    }

    static boolean isModLoaded(String modId) {
        try {
            return FabricLoader.getInstance().isModLoaded(modId);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean hasMalilib() {
        return isModLoaded("malilib") && MalilibBridge.isAvailable();
    }

    static boolean hasLitematica() {
        return isModLoaded("litematica");
    }

    static boolean hasSyncmatica() {
        return isModLoaded("syncmatica");
    }

    static boolean hasMiniHud() {
        return isModLoaded("minihud");
    }

    static boolean hasTweakeroo() {
        return isModLoaded("tweakeroo");
    }

    static boolean hasAnyTechMod() {
        return hasLitematica() || hasMiniHud() || hasSyncmatica() || hasTweakeroo();
    }

    // ==================== Litematica Configs & Actions ====================

    static boolean isLitematicaRenderingEnabled() {
        return getBooleanConfig("fi.dy.masa.litematica.config.Configs$Visuals", "ENABLE_RENDERING");
    }

    static boolean toggleLitematicaRendering() {
        boolean v = toggleBooleanConfig("fi.dy.masa.litematica.config.Configs$Visuals", "ENABLE_RENDERING", "litematica");
        showOverlayToast(v ? "§a[Litematica] 投影渲染：已开启" : "§7[Litematica] 投影渲染：已关闭");
        return v;
    }

    static boolean isEasyPlaceEnabled() {
        return getBooleanConfig("fi.dy.masa.litematica.config.Configs$Generic", "EASY_PLACE_MODE");
    }

    static boolean isEntityDataSyncEnabled() {
        return getBooleanConfig("fi.dy.masa.litematica.config.Configs$Generic", "ENTITY_DATA_SYNC");
    }

    /**
     * Ensures Litematica's entityDataSync is enabled on multiplayer servers so EntityDataManager
     * handshakes Servux and PlacementHandler's "auto" mode negotiates V3 instead of falling back
     * to Carpet V2 (which Servux does not decode).
     */
    static boolean ensureServuxEntityDataSyncEnabled(Minecraft mc) {
        if (!hasLitematica() || mc == null || mc.level == null || mc.isLocalServer()) {
            return false;
        }
        if (isEntityDataSyncEnabled()) {
            return false;
        }
        try {
            Class<?> cls = Class.forName("fi.dy.masa.litematica.config.Configs$Generic");
            Object cfg = cls.getField("ENTITY_DATA_SYNC").get(null);
            if (cfg == null) {
                return false;
            }
            cfg.getClass().getMethod("setBooleanValue", boolean.class).invoke(cfg, true);
            notifyConfigChanged("litematica");
            return true;
        } catch (Throwable e) {
            ControllerQolEntrypoint.LOGGER.warn("Failed to enable Litematica ENTITY_DATA_SYNC for Servux V3", e);
            return false;
        }
    }

    static String getEffectiveEasyPlaceProtocol() {
        if (!hasLitematica()) {
            return "-";
        }
        try {
            Object protocol = invokeStatic("fi.dy.masa.litematica.util.PlacementHandler", "getEffectiveProtocolVersion");
            return protocol != null ? protocol.toString() : "-";
        } catch (Throwable ignored) {
            return "-";
        }
    }

    static String getEffectiveEasyPlaceProtocolShortLabel() {
        return switch (getEffectiveEasyPlaceProtocol()) {
            case "V3" -> "V3";
            case "V2" -> "V2";
            case "SLAB_ONLY" -> "Slab";
            case "NONE" -> "无";
            default -> "-";
        };
    }

    static boolean toggleEasyPlace() {
        boolean v = toggleBooleanConfig("fi.dy.masa.litematica.config.Configs$Generic", "EASY_PLACE_MODE", "litematica");
        if (v) {
            boolean enabledSync = ensureServuxEntityDataSyncEnabled(Minecraft.getInstance());
            if (enabledSync) {
                showOverlayToast("§a[Litematica] 轻松放置：已开启 §b(已自动启用 Servux V3 同步，按 LT 精准放置)");
            } else {
                String proto = getEffectiveEasyPlaceProtocolShortLabel();
                showOverlayToast("§a[Litematica] 轻松放置 [" + proto + "]：已开启（按 LT 精准放置）");
            }
        } else {
            showOverlayToast("§7[Litematica] 轻松放置 (Easy Place)：已关闭");
        }
        return v;
    }

    static boolean isEasyPlaceHoldEnabled() {
        return getBooleanConfig("fi.dy.masa.litematica.config.Configs$Generic", "EASY_PLACE_HOLD_ENABLED");
    }

    static boolean isEasyPlacePostRewrite() {
        return getBooleanConfig("fi.dy.masa.litematica.config.Configs$Generic", "EASY_PLACE_POST_REWRITE");
    }

    static boolean isToolItemEnabled() {
        return getBooleanConfig("fi.dy.masa.litematica.config.Configs$Generic", "TOOL_ITEM_ENABLED");
    }

    static boolean toggleToolItemEnabled() {
        boolean v = toggleBooleanConfig("fi.dy.masa.litematica.config.Configs$Generic", "TOOL_ITEM_ENABLED", "litematica");
        showOverlayToast(v ? "§a[Litematica] 木棍选区工具：已开启（RT 选点1 / LT 选点2）" : "§7[Litematica] 木棍选区工具：已关闭");
        return v;
    }

    static boolean isHoldingLitematicaTool(Minecraft mc) {
        if (!hasLitematica() || mc == null || mc.player == null) {
            return false;
        }
        if (!isLitematicaRenderingEnabled() || !isToolItemEnabled()) {
            return false;
        }
        try {
            Class<?> eu = Class.forName("fi.dy.masa.litematica.util.EntityUtils");
            Method m = eu.getMethod("hasToolItem", LivingEntity.class);
            return Boolean.TRUE.equals(m.invoke(null, mc.player));
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isRebuildToolMode() {
        if (!hasLitematica()) {
            return false;
        }
        try {
            Object mode = invokeStatic("fi.dy.masa.litematica.data.DataManager", "getToolMode");
            return mode != null && "REBUILD".equals(mode.toString());
        } catch (Throwable ignored) {
            return false;
        }
    }

    static String getToolModeDisplayName() {
        if (!hasLitematica()) {
            return "-";
        }
        try {
            Object mode = invokeStatic("fi.dy.masa.litematica.data.DataManager", "getToolMode");
            if (mode == null) {
                return "-";
            }
            Method getName = mode.getClass().getMethod("getName");
            Object name = getName.invoke(mode);
            return name != null ? name.toString() : mode.toString();
        } catch (Throwable ignored) {
            return "-";
        }
    }

    static String cycleToolMode(Minecraft mc, boolean reverse) {
        if (!hasLitematica() || mc == null || mc.player == null) {
            return "-";
        }
        try {
            Class<?> dm = Class.forName("fi.dy.masa.litematica.data.DataManager");
            Object mode = dm.getMethod("getToolMode").invoke(null);
            if (mode == null) {
                return "-";
            }
            Method cycle = mode.getClass().getMethod("cycle", Player.class, boolean.class);
            Object nextMode = cycle.invoke(mode, mc.player, reverse);
            dm.getMethod("setToolMode", mode.getClass()).invoke(null, nextMode);
            String display = getToolModeDisplayName();
            showOverlayToast("§b[Litematica] 工具模式：" + display);
            return display;
        } catch (Throwable e) {
            ControllerQolEntrypoint.LOGGER.warn("Failed to cycle Litematica ToolMode", e);
            return "-";
        }
    }

    static boolean nudgeSelection(Minecraft mc, int amount) {
        if (!hasLitematica() || mc == null || mc.player == null) {
            return false;
        }
        try {
            Class<?> dm = Class.forName("fi.dy.masa.litematica.data.DataManager");
            Object mode = dm.getMethod("getToolMode").invoke(null);
            Entity cam = mc.getCameraEntity() != null ? mc.getCameraEntity() : mc.player;
            Class<?> ih = Class.forName("fi.dy.masa.litematica.event.InputHandler");
            Method nudge = ih.getMethod("nudgeSelection", int.class, mode.getClass(), Entity.class);
            boolean ok = Boolean.TRUE.equals(nudge.invoke(null, amount, mode, cam));
            if (ok) {
                showOverlayToast("§b[Litematica] 选区/投影已沿视线微调 " + (amount > 0 ? "+" + amount : amount) + " 格");
            }
            return ok;
        } catch (Throwable e) {
            ControllerQolEntrypoint.LOGGER.warn("Failed to nudge Litematica selection", e);
            return false;
        }
    }

    static String getLayerSummary() {
        if (!hasLitematica()) {
            return "-";
        }
        try {
            Object range = invokeStatic("fi.dy.masa.litematica.data.DataManager", "getRenderLayerRange");
            if (range == null) {
                return "-";
            }
            Object mode = range.getClass().getMethod("getLayerMode").invoke(range);
            String modeName = mode != null ? mode.toString() : "ALL";
            return switch (modeName) {
                case "ALL" -> "全部层";
                case "SINGLE_LAYER" -> "单层 Y=" + range.getClass().getMethod("getLayerSingle").invoke(range);
                case "ALL_BELOW" -> "以下 Y≤" + range.getClass().getMethod("getLayerBelow").invoke(range);
                case "ALL_ABOVE" -> "以上 Y≥" + range.getClass().getMethod("getLayerAbove").invoke(range);
                case "LAYER_RANGE" -> "范围 " + range.getClass().getMethod("getLayerRangeMin").invoke(range)
                        + "~" + range.getClass().getMethod("getLayerRangeMax").invoke(range);
                default -> modeName;
            };
        } catch (Throwable ignored) {
            return "-";
        }
    }

    static boolean moveLayer(int delta) {
        if (!hasLitematica() || delta == 0) {
            return false;
        }
        try {
            Object range = invokeStatic("fi.dy.masa.litematica.data.DataManager", "getRenderLayerRange");
            if (range == null) {
                return false;
            }
            // If currently on ALL, switch automatically to ALL_BELOW at player's Y so layer stepping immediately works!
            Object mode = range.getClass().getMethod("getLayerMode").invoke(range);
            if (mode != null && "ALL".equals(mode.toString())) {
                Minecraft mc = Minecraft.getInstance();
                Class<?> layerModeClass = Class.forName("fi.dy.masa.malilib.util.LayerMode");
                Object allBelow = getEnumConstant("fi.dy.masa.malilib.util.LayerMode", "ALL_BELOW");
                range.getClass().getMethod("setLayerMode", layerModeClass).invoke(range, allBelow);
                if (mc != null && mc.player != null) {
                    range.getClass().getMethod("setLayerBelow", int.class).invoke(range, mc.player.getBlockY());
                }
            }
            range.getClass().getMethod("moveLayer", int.class).invoke(range, delta);
            showOverlayToast("§b[Litematica] 渲染层：" + getLayerSummary());
            return true;
        } catch (Throwable e) {
            ControllerQolEntrypoint.LOGGER.warn("Failed to move Litematica render layer", e);
            return false;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static boolean cycleLayerMode(boolean reverse) {
        if (!hasLitematica()) {
            return false;
        }
        try {
            Object range = invokeStatic("fi.dy.masa.litematica.data.DataManager", "getRenderLayerRange");
            if (range == null) {
                return false;
            }
            Class<?> layerModeClass = Class.forName("fi.dy.masa.malilib.util.LayerMode");
            Object cur = range.getClass().getMethod("getLayerMode").invoke(range);
            Method cycle = cur.getClass().getMethod("cycle", boolean.class);
            Object next = cycle.invoke(cur, !reverse);
            range.getClass().getMethod("setLayerMode", layerModeClass).invoke(range, next);
            showOverlayToast("§b[Litematica] 分层模式：" + getLayerSummary());
            return true;
        } catch (Throwable e) {
            ControllerQolEntrypoint.LOGGER.warn("Failed to cycle Litematica layer mode", e);
            return false;
        }
    }

    /**
     * Triggers Litematica Easy Place from a controller LT press or hold, supporting both pre-rewrite
     * and post-rewrite modes. On hold-repeat ticks in pre-rewrite mode, invokes doEasyPlaceAction
     * directly (matching Litematica's own easyPlaceOnUseTick) to avoid spamming fail actionbars.
     */
    static boolean triggerEasyPlace(Minecraft mc, boolean isFirstPress) {
        if (!hasLitematica() || mc == null || mc.player == null || mc.level == null) {
            return false;
        }
        if (!isEasyPlaceEnabled() || isRebuildToolMode()) {
            return false;
        }
        try {
            if (isEasyPlacePostRewrite()) {
                Class<?> epu = Class.forName("fi.dy.masa.litematica.util.EasyPlaceUtils");
                if (isFirstPress) {
                    epu.getMethod("setIsFirstClick").invoke(null);
                }
                Method handle = epu.getMethod("handleEasyPlaceWithMessage");
                return Boolean.TRUE.equals(handle.invoke(null));
            } else {
                if (!isFirstPress) {
                    Method doAction = resolveWorldUtilsDoEasyPlace();
                    if (doAction != null) {
                        Object res = doAction.invoke(null, mc);
                        return res != null && res != net.minecraft.world.InteractionResult.PASS;
                    }
                }
                Class<?> wu = Class.forName("fi.dy.masa.litematica.util.WorldUtils");
                Method handle = wu.getMethod("handleEasyPlace", Minecraft.class);
                return Boolean.TRUE.equals(handle.invoke(null, mc));
            }
        } catch (Throwable e) {
            ControllerQolEntrypoint.LOGGER.warn("Failed to trigger Litematica Easy Place", e);
            return false;
        }
    }

    private static Method resolveWorldUtilsDoEasyPlace() {
        if (!worldUtilsDoEasyPlaceResolved) {
            worldUtilsDoEasyPlaceResolved = true;
            try {
                Class<?> wu = Class.forName("fi.dy.masa.litematica.util.WorldUtils");
                Method m = wu.getDeclaredMethod("doEasyPlaceAction", Minecraft.class);
                m.setAccessible(true);
                worldUtilsDoEasyPlaceMethod = m;
            } catch (Throwable ignored) {
                worldUtilsDoEasyPlaceMethod = null;
            }
        }
        return worldUtilsDoEasyPlaceMethod;
    }

    static boolean triggerLitematicaHotkey(String hotkeyFieldName) {
        if (!hasLitematica()) {
            return false;
        }
        return invokeHotkeyCallback("fi.dy.masa.litematica.config.Hotkeys", hotkeyFieldName);
    }

    // ==================== Litematica / Syncmatica / MiniHUD / Tweakeroo GUIs ====================

    static boolean openLitematicaMainMenu() {
        return openScreenByClassName("fi.dy.masa.litematica.gui.GuiMainMenu");
    }

    static boolean openLitematicaPlacements() {
        return openScreenByClassName("fi.dy.masa.litematica.gui.GuiSchematicPlacementsList");
    }

    static boolean openLitematicaMaterialList() {
        return triggerLitematicaHotkey("OPEN_GUI_MATERIAL_LIST");
    }

    static boolean openLitematicaVerifier() {
        return triggerLitematicaHotkey("OPEN_GUI_SCHEMATIC_VERIFIER");
    }

    static boolean openLitematicaRenderLayer() {
        return openScreenByClassName("fi.dy.masa.litematica.gui.GuiRenderLayer");
    }

    static boolean openLitematicaConfigs() {
        return openScreenByClassName("fi.dy.masa.litematica.gui.GuiConfigs");
    }

    static boolean openSyncmaticaServerPlacements() {
        if (!hasSyncmatica()) {
            showOverlayToast("§c未安装 Syncmatica");
            return false;
        }
        return openScreenByClassName("ch.endte.syncmatica.litematica.gui.GuiSyncmaticaServerPlacementList");
    }

    static boolean isMiniHudMainEnabled() {
        return getBooleanConfig("fi.dy.masa.minihud.config.Configs$Generic", "MAIN_RENDERING_TOGGLE");
    }

    static boolean toggleMiniHudMain() {
        boolean v = toggleBooleanConfig("fi.dy.masa.minihud.config.Configs$Generic", "MAIN_RENDERING_TOGGLE", "minihud");
        showOverlayToast(v ? "§a[MiniHUD] 总显示：已开启" : "§7[MiniHUD] 总显示：已关闭");
        return v;
    }

    static boolean isMiniHudRendererEnabled(String enumName) {
        if (!hasMiniHud()) {
            return false;
        }
        try {
            Object toggle = getEnumConstant("fi.dy.masa.minihud.config.RendererToggle", enumName);
            if (toggle == null) {
                return false;
            }
            return Boolean.TRUE.equals(toggle.getClass().getMethod("getBooleanValue").invoke(toggle));
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean toggleMiniHudRenderer(String enumName, String label) {
        if (!hasMiniHud()) {
            return false;
        }
        try {
            Object toggle = getEnumConstant("fi.dy.masa.minihud.config.RendererToggle", enumName);
            if (toggle == null) {
                return false;
            }
            toggle.getClass().getMethod("toggleBooleanValue").invoke(toggle);
            boolean v = Boolean.TRUE.equals(toggle.getClass().getMethod("getBooleanValue").invoke(toggle));
            // Auto-enable MiniHUD main toggle if user turned on an overlay while main toggle was off
            if (v && !isMiniHudMainEnabled()) {
                toggleBooleanConfig("fi.dy.masa.minihud.config.Configs$Generic", "MAIN_RENDERING_TOGGLE", "minihud");
            }
            notifyConfigChanged("minihud");
            showOverlayToast((v ? "§a[MiniHUD] " : "§7[MiniHUD] ") + label + (v ? "：已开启" : "：已关闭"));
            return v;
        } catch (Throwable e) {
            ControllerQolEntrypoint.LOGGER.warn("Failed to toggle MiniHUD renderer {}", enumName, e);
            return false;
        }
    }

    static boolean openMiniHudConfigs() {
        return openScreenByClassName("fi.dy.masa.minihud.gui.GuiConfigs");
    }

    static boolean openMiniHudShapeManager() {
        return openScreenByClassName("fi.dy.masa.minihud.gui.GuiShapeManager");
    }

    static boolean openTweakerooConfigs() {
        return openScreenByClassName("fi.dy.masa.tweakeroo.gui.GuiConfigs");
    }

    static boolean isTweakerooToolSwitchEnabled() {
        if (!hasTweakeroo()) {
            return false;
        }
        try {
            Object toggle = getEnumConstant("fi.dy.masa.tweakeroo.config.FeatureToggle", "TWEAK_TOOL_SWITCH");
            if (toggle == null) {
                return false;
            }
            return Boolean.TRUE.equals(toggle.getClass().getMethod("getBooleanValue").invoke(toggle));
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean toggleTweakerooToolSwitch() {
        if (!hasTweakeroo()) {
            showOverlayToast("§c未安装 Tweakeroo");
            return false;
        }
        try {
            Object toggle = getEnumConstant("fi.dy.masa.tweakeroo.config.FeatureToggle", "TWEAK_TOOL_SWITCH");
            if (toggle == null) {
                return false;
            }
            toggle.getClass().getMethod("toggleBooleanValue").invoke(toggle);
            boolean v = Boolean.TRUE.equals(toggle.getClass().getMethod("getBooleanValue").invoke(toggle));
            notifyConfigChanged("tweakeroo");
            showOverlayToast(v ? "§a[Tweakeroo] 自动切换工具：已开启" : "§7[Tweakeroo] 自动切换工具：已关闭");
            return v;
        } catch (Throwable e) {
            ControllerQolEntrypoint.LOGGER.warn("Failed to toggle Tweakeroo TWEAK_TOOL_SWITCH", e);
            return false;
        }
    }

    // ==================== Internal Reflection Helpers ====================

    private static boolean openScreenByClassName(String className) {
        try {
            Class<?> cls = Class.forName(className);
            Object inst = cls.getDeclaredConstructor().newInstance();
            if (inst instanceof Screen s) {
                MalilibBridge.openGui(s);
                return true;
            }
        } catch (Throwable e) {
            ControllerQolEntrypoint.LOGGER.warn("Failed to open MaLiLib GUI {}", className, e);
        }
        return false;
    }

    private static boolean getBooleanConfig(String className, String fieldName) {
        try {
            Class<?> cls = Class.forName(className);
            Object cfg = cls.getField(fieldName).get(null);
            if (cfg == null) {
                return false;
            }
            return Boolean.TRUE.equals(cfg.getClass().getMethod("getBooleanValue").invoke(cfg));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean toggleBooleanConfig(String className, String fieldName, String modId) {
        try {
            Class<?> cls = Class.forName(className);
            Object cfg = cls.getField(fieldName).get(null);
            if (cfg == null) {
                return false;
            }
            cfg.getClass().getMethod("toggleBooleanValue").invoke(cfg);
            boolean v = Boolean.TRUE.equals(cfg.getClass().getMethod("getBooleanValue").invoke(cfg));
            notifyConfigChanged(modId);
            return v;
        } catch (Throwable e) {
            ControllerQolEntrypoint.LOGGER.warn("Failed to toggle config {}.{}", className, fieldName, e);
            return false;
        }
    }

    private static void notifyConfigChanged(String modId) {
        try {
            Class<?> cm = Class.forName("fi.dy.masa.malilib.config.ConfigManager");
            Object inst = cm.getMethod("getInstance").invoke(null);
            inst.getClass().getMethod("onConfigsChanged", String.class).invoke(inst, modId);
        } catch (Throwable ignored) {
        }
    }

    private static boolean invokeHotkeyCallback(String hotkeysClassName, String fieldName) {
        try {
            Class<?> hkCls = Class.forName(hotkeysClassName);
            Object hotkey = hkCls.getField(fieldName).get(null);
            if (hotkey == null) {
                return false;
            }
            Object keybind = hotkey.getClass().getMethod("getKeybind").invoke(hotkey);
            if (keybind == null) {
                return false;
            }
            Field cbField = keybind.getClass().getDeclaredField("callback");
            cbField.setAccessible(true);
            Object cb = cbField.get(keybind);
            if (cb == null) {
                return false;
            }
            Class<?> keyActionClass = Class.forName("fi.dy.masa.malilib.hotkeys.KeyAction");
            Class<?> iKeybindClass = Class.forName("fi.dy.masa.malilib.hotkeys.IKeybind");
            Object press = getEnumConstant("fi.dy.masa.malilib.hotkeys.KeyAction", "PRESS");
            Method onKeyAction = cb.getClass().getMethod("onKeyAction", keyActionClass, iKeybindClass);
            onKeyAction.setAccessible(true);
            return Boolean.TRUE.equals(onKeyAction.invoke(cb, press, keybind));
        } catch (Throwable e) {
            ControllerQolEntrypoint.LOGGER.warn("Failed to invoke hotkey callback {}.{}", hotkeysClassName, fieldName, e);
            return false;
        }
    }

    private static Object invokeStatic(String className, String methodName) throws ReflectiveOperationException {
        Class<?> cls = Class.forName(className);
        return cls.getMethod(methodName).invoke(null);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object getEnumConstant(String enumClassName, String constName) throws ReflectiveOperationException {
        Class<? extends Enum> cls = Class.forName(enumClassName).asSubclass(Enum.class);
        return Enum.valueOf(cls, constName);
    }

    static void showOverlayToast(String message) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.player != null && message != null) {
            mc.player.sendOverlayMessage(Component.literal(message));
        }
    }
}
