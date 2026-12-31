package com.zuretz.controllerqol;

import dev.isxander.controlify.api.ControlifyApi;
import dev.isxander.controlify.api.action.ActionAccessor;
import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.screenop.ScreenBehaviour;
import dev.isxander.controlify.api.screenop.ScreenContext;
import dev.isxander.controlify.api.screenop.SnapPoint;
import dev.isxander.controlify.api.screenop.VirtualMouseMode;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import xaero.lib.client.gui.widget.dropdown.DropDownWidget;
import xaero.map.MapProcessor;
import xaero.map.element.HoveredMapElementHolder;
import xaero.map.gui.GuiMap;
import xaero.map.gui.dropdown.rightclick.GuiRightClickMenu;
import xaero.map.gui.dropdown.rightclick.RightClickOption;
import xaero.map.mods.SupportMods;
import xaero.map.mods.gui.Waypoint;
import xaero.map.teleport.MapTeleporter;

final class XaeroWorldMapBehaviour implements ScreenBehaviour {
    private static final float PAN_DEADZONE = 0.16f;
    private static final double PAN_BASE_BLOCKS_PER_SEC = 460.0;
    private static final int RIGHT_CLICK_SNAP_RANGE = 5;

    private static final Field CAMERA_X = findField(GuiMap.class, "cameraX");
    private static final Field CAMERA_Z = findField(GuiMap.class, "cameraZ");
    private static final Field SCALE = findField(GuiMap.class, "scale");
    private static final Field ATTACHED_CAMERA = findField(GuiMap.class, "attachedCamera");
    private static final Field CAM_ANIM_X = findField(GuiMap.class, "cameraDestinationAnimX");
    private static final Field CAM_ANIM_Z = findField(GuiMap.class, "cameraDestinationAnimZ");
    private static final Field VIEWED = findField(GuiMap.class, "viewed");
    private static final Field MOUSE_BLOCK_X = findField(GuiMap.class, "mouseBlockPosX");
    private static final Field MOUSE_BLOCK_Y = findField(GuiMap.class, "mouseBlockPosY");
    private static final Field MOUSE_BLOCK_Z = findField(GuiMap.class, "mouseBlockPosZ");
    private static final Field MOUSE_BLOCK_DIM = findField(GuiMap.class, "mouseBlockDim");
    private static final Field MOUSE_BLOCK_SCALE = findField(GuiMap.class, "mouseBlockCoordinateScale");
    private static final Field MAP_PROCESSOR = findField(GuiMap.class, "mapProcessor");
    private static final Field RIGHT_CLICK_MENU = findField(GuiMap.class, "rightClickMenu");
    private static final Field DIM_TOGGLE_BTN = findField(GuiMap.class, "dimensionToggleButton");
    private static final Field WAYPOINTS_BTN = findField(GuiMap.class, "waypointsButton");
    private static final Field ATTACHED_CAM_BTN = findField(GuiMap.class, "attachedCameraButton");
    private static final Field ZOOM_IN_BTN = findField(GuiMap.class, "zoomInButton");
    private static final Field ZOOM_OUT_BTN = findField(GuiMap.class, "zoomOutButton");
    private static final Field RCLICK_NAME = findField(RightClickOption.class, "name");

    private final ScreenContext<? extends GuiMap> context;
    private final GuiMap screen;
    private final ControllerQolMath.SmoothMapZoomState zoomState = new ControllerQolMath.SmoothMapZoomState();
    private long lastUpdateNanos = System.nanoTime();

    XaeroWorldMapBehaviour(ScreenContext<? extends GuiMap> context) {
        this.context = context;
        this.screen = context.screen();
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
    public void onScreenActiveChanged(boolean active) {
        if (active) {
            // ENABLED activates native CursorClickBehaviour (A = left-click buttons, X = right-click menu);
            // right-stick mouse-wheel scroll is suppressed via preventScrollingThisTick() so right stick pans 360°!
            context.virtualMouse().setMode(VirtualMouseMode.ENABLED);
            context.virtualMouse().preventScrollingThisTick();
            lastUpdateNanos = System.nanoTime();
            zoomState.reset();
        } else {
            zoomState.reset();
        }
    }

    @Override
    public void handleNavigation(Controller controller, Runnable next) {
        next.run();
        if (context.isVirtualMouseEnabled()) {
            context.virtualMouse().preventScrollingThisTick();
        }
    }

    @Override
    public void update(float partialTick, Runnable next) {
        if (context.isVirtualMouseEnabled()) {
            context.virtualMouse().preventScrollingThisTick();
        }
        long now = System.nanoTime();
        double dtSeconds = Math.min(0.1, Math.max(0.0, (now - lastUpdateNanos) / 1_000_000_000.0));
        lastUpdateNanos = now;

        if (context.isVirtualMouseEnabled() && MinecraftUtil.getScreen() == screen) {
            GuiRightClickMenu menu = getRightClickMenu();
            if (menu != null && !menu.isClosed()) {
                zoomState.reset();
            } else {
                ControlifyApi api = ControlifyApi.get();
                if (api.currentInputMode().isController()) {
                    api.getCurrentController().ifPresent(controller -> {
                        // Run both 360° right-stick pan AND continuous fractional LT/RT zoom at full render FPS!
                        handleMapPan(controller, dtSeconds);
                        handleMapZoom(controller, dtSeconds);
                    });
                } else {
                    zoomState.reset();
                }
            }
        }
        next.run();
    }

    @Override
    public void collectSnapPoints(Consumer<SnapPoint> consumer, Runnable next) {
        GuiRightClickMenu menu = getRightClickMenu();
        if (menu != null && !menu.isClosed()) {
            int count = menu.size();
            int baseX = menu.getXWithOffset() + Math.max(20, menu.getWidth() / 2);
            int baseY = menu.getRenderYWithOffset();
            int lineH = DropDownWidget.LINE_HEIGHT;
            for (int i = 0; i < count; i++) {
                consumer.accept(new SnapPoint(baseX, baseY + i * lineH + lineH / 2, RIGHT_CLICK_SNAP_RANGE));
            }
            return;
        }
        next.run();
    }

    @Override
    public void handleInteraction(Controller controller, Runnable next) {
        if (!context.isVirtualMouseEnabled()) {
            next.run();
            return;
        }

        GuiRightClickMenu menu = getRightClickMenu();
        if (menu != null && !menu.isClosed()) {
            handleRightClickMenu(controller, menu);
            return;
        }

        // Drain discrete LT/RT page pulses so analog frame-rate zoom in update() is never interrupted by ±1.0 steps
        ControlifyActions.VMOUSE_PAGE_DOWN.on(controller).pulse().consumeAllPulses();
        ControlifyActions.VMOUSE_PAGE_UP.on(controller).pulse().consumeAllPulses();

        // Y: direct 1-press teleport to hovered waypoint / player / cursor block
        if (ControlifyActions.VMOUSE_SHIFT_CLICK.on(controller).pulse().consumeAllPulses()) {
            performDirectTeleport(controller);
            return;
        }

        // RB: 1-press create shared waypoint at cursor
        if (ControlifyActions.VMOUSE_PAGE_NEXT.on(controller).pulse().consumeAllPulses()) {
            performCreateWaypoint(controller);
            return;
        }

        // LB: cycle dimension
        if (ControlifyActions.VMOUSE_PAGE_PREV.on(controller).pulse().consumeAllPulses()) {
            Button dimBtn = getButton(DIM_TOGGLE_BTN);
            if (dimBtn != null && dimBtn.isActive()) {
                dimBtn.onPress(new MouseButtonInfo(1, 0));
                context.playClickSound();
                context.playNavigationHaptic(controller);
            }
            return;
        }

        // RS (R3): recenter camera onto player (via ANY_SCREEN action layer!)
        if (consumeRsAction(controller)) {
            recenterOnPlayer(controller);
            return;
        }

        // Start: open Xaero Waypoints / Teleport list
        if (ControlifyActions.GUI_DONE.on(controller).pulse().consumeAllPulses()) {
            if (SupportMods.minimap()) {
                SupportMods.xaeroMinimap.openWaypointsMenu(Minecraft.getInstance(), screen);
                context.playClickSound();
            }
            return;
        }

        // CursorClickBehaviour (-100) natively handles A (left-click buttons/drag) and X (open right-click menu)!
        next.run();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, float partialTick, Controller controller, Runnable next) {
        next.run();
        if (MinecraftUtil.getScreen() != screen || !GuideOverlayHelper.shouldRenderGuides(context, controller)) {
            return;
        }

        GuiRightClickMenu menu = getRightClickMenu();
        if (menu != null && !menu.isClosed()) {
            GuideOverlayHelper.drawCornerGuides(
                    graphics,
                    List.of(GuideOverlayHelper.GuideEntry.of(ControlifyActions.GUI_BACK, "关闭菜单")),
                    List.of(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_LCLICK, "确认")),
                    28,
                    28,
                    6);
            return;
        }

        ActionAccessor rsAction = ControllerQolActions.SCREEN_RS_ACTION != null
                ? ControllerQolActions.SCREEN_RS_ACTION
                : ControlifyActions.INV_SWAP_OFFHAND;
        ActionAccessor zoomOutAction = ControllerQolActions.MAP_ZOOM_OUT != null
                ? ControllerQolActions.MAP_ZOOM_OUT
                : ControlifyActions.VMOUSE_PAGE_UP;
        ActionAccessor zoomInAction = ControllerQolActions.MAP_ZOOM_IN != null
                ? ControllerQolActions.MAP_ZOOM_IN
                : ControlifyActions.VMOUSE_PAGE_DOWN;
        ActionAccessor panAction = ControllerQolActions.MAP_PAN_RIGHT != null
                ? ControllerQolActions.MAP_PAN_RIGHT
                : ControlifyActions.GUI_SECONDARY_NAVI_RIGHT;

        int screenW = graphics.guiWidth();
        // On-button glyphs directly on Xaero's corner icon buttons
        drawToolbarBadge(graphics, getButton(DIM_TOGGLE_BTN), ControlifyActions.VMOUSE_PAGE_PREV, screenW);
        drawToolbarBadge(graphics, getButton(WAYPOINTS_BTN), ControlifyActions.GUI_DONE, screenW);
        drawToolbarBadge(graphics, getButton(ATTACHED_CAM_BTN), rsAction, screenW);
        drawToolbarBadge(graphics, getButton(ZOOM_OUT_BTN), zoomOutAction, screenW);
        drawToolbarBadge(graphics, getButton(ZOOM_IN_BTN), zoomInAction, screenW);

        // Bottom-left / bottom-right corner prompts for shortcuts without dedicated buttons
        List<GuideOverlayHelper.GuideEntry> leftGuides = List.of(
                GuideOverlayHelper.GuideEntry.of(ControlifyActions.GUI_BACK, "退出地图"),
                GuideOverlayHelper.GuideEntry.of(panAction, "右摇杆平移")
        );

        String tpLabel = resolveTeleportGuideLabel();
        List<GuideOverlayHelper.GuideEntry> rightGuides = new ArrayList<>(3);
        rightGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_SHIFT_CLICK, tpLabel));
        if (SupportMods.minimap()) {
            rightGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_PAGE_NEXT, "新建标点"));
        }
        rightGuides.add(GuideOverlayHelper.GuideEntry.of(ControlifyActions.VMOUSE_RCLICK, "右键菜单"));

        GuideOverlayHelper.drawCornerGuides(graphics, leftGuides, rightGuides, 28, 28, 6);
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

    private void drawToolbarBadge(
            GuiGraphicsExtractor graphics, Button btn, ActionAccessor action, int screenW) {
        if (btn == null || !btn.isVisible() || !btn.isActive()) {
            return;
        }
        GuideOverlayHelper.BadgeSide side = btn.getX() < screenW / 2
                ? GuideOverlayHelper.BadgeSide.RIGHT
                : GuideOverlayHelper.BadgeSide.LEFT;
        GuideOverlayHelper.drawWidgetBadge(graphics, btn, action, side);
    }

    private void handleRightClickMenu(Controller controller, GuiRightClickMenu menu) {
        if (ControlifyActions.GUI_BACK.on(controller).pulse().consumeAllPulses()) {
            menu.setClosed(true);
            context.playClickSound();
            return;
        }
        // Drain map-only shortcuts while menu is open
        ControlifyActions.VMOUSE_SHIFT_CLICK.on(controller).pulse().consumeAllPulses();
        ControlifyActions.VMOUSE_PAGE_NEXT.on(controller).pulse().consumeAllPulses();
        ControlifyActions.VMOUSE_PAGE_PREV.on(controller).pulse().consumeAllPulses();
        ControlifyActions.GUI_DONE.on(controller).pulse().consumeAllPulses();
        consumeRsAction(controller);
        context.virtualMouse().emulateClicks(controller);
    }

    private void handleMapPan(Controller controller, double dtSeconds) {
        if (CAMERA_X == null || CAMERA_Z == null || SCALE == null) {
            return;
        }
        float right = ControllerQolActions.MAP_PAN_RIGHT != null
                ? ControllerQolActions.MAP_PAN_RIGHT.on(controller).continuous().getContinuous()
                : 0.0f;
        float left = ControllerQolActions.MAP_PAN_LEFT != null
                ? ControllerQolActions.MAP_PAN_LEFT.on(controller).continuous().getContinuous()
                : 0.0f;
        float down = ControllerQolActions.MAP_PAN_DOWN != null
                ? ControllerQolActions.MAP_PAN_DOWN.on(controller).continuous().getContinuous()
                : 0.0f;
        float up = ControllerQolActions.MAP_PAN_UP != null
                ? ControllerQolActions.MAP_PAN_UP.on(controller).continuous().getContinuous()
                : 0.0f;
        float axisX = right - left;
        float axisY = down - up;

        try {
            double currentScale = SCALE.getDouble(screen);
            double dx = ControllerQolMath.computeMapPanDelta(axisX, PAN_DEADZONE, PAN_BASE_BLOCKS_PER_SEC, currentScale, dtSeconds);
            double dz = ControllerQolMath.computeMapPanDelta(axisY, PAN_DEADZONE, PAN_BASE_BLOCKS_PER_SEC, currentScale, dtSeconds);
            if (dx != 0.0 || dz != 0.0) {
                if (ATTACHED_CAMERA != null && ATTACHED_CAMERA.getBoolean(null)) {
                    ATTACHED_CAMERA.setBoolean(null, false);
                }
                if (CAM_ANIM_X != null) {
                    CAM_ANIM_X.set(screen, null);
                }
                if (CAM_ANIM_Z != null) {
                    CAM_ANIM_Z.set(screen, null);
                }
                CAMERA_X.setDouble(screen, CAMERA_X.getDouble(screen) + dx);
                CAMERA_Z.setDouble(screen, CAMERA_Z.getDouble(screen) + dz);
            }
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private void handleMapZoom(Controller controller, double dtSeconds) {
        float zoomIn = ControllerQolActions.MAP_ZOOM_IN != null
                ? ControllerQolActions.MAP_ZOOM_IN.on(controller).continuous().getContinuous()
                : (ControlifyActions.VMOUSE_PAGE_DOWN.on(controller).latch().isLatchActive() ? 1.0f : 0.0f);
        float zoomOut = ControllerQolActions.MAP_ZOOM_OUT != null
                ? ControllerQolActions.MAP_ZOOM_OUT.on(controller).continuous().getContinuous()
                : (ControlifyActions.VMOUSE_PAGE_UP.on(controller).latch().isLatchActive() ? 1.0f : 0.0f);

        double frameDelta = zoomState.onFrame(zoomIn, zoomOut, dtSeconds);
        if (frameDelta != 0.0) {
            Minecraft mc = Minecraft.getInstance();
            double mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
            double my = mc.mouseHandler.getScaledYPos(mc.getWindow());
            screen.mouseScrolled(mx, my, 0.0, frameDelta);
        }
    }

    @SuppressWarnings("unchecked")
    private void performDirectTeleport(Controller controller) {
        HoveredMapElementHolder<?, ?> hovered = getViewed();
        if (hovered != null) {
            Object elem = hovered.getElement();
            if (elem instanceof Waypoint wp && SupportMods.minimap()) {
                SupportMods.xaeroMinimap.teleportToWaypoint(screen, wp);
                context.playClickSound();
                context.playNavigationHaptic(controller);
                return;
            }
            if (hovered.isRightClickValid()) {
                ArrayList<RightClickOption> options = hovered.getRightClickOptions();
                if (options != null) {
                    for (RightClickOption opt : options) {
                        if (opt != null && opt.isActive() && isTeleportOption(opt)) {
                            opt.onAction(screen);
                            context.playClickSound();
                            context.playNavigationHaptic(controller);
                            return;
                        }
                    }
                }
            }
        }

        // Fallback: direct teleport to hovered map coordinates
        if (MAP_PROCESSOR == null || MOUSE_BLOCK_X == null || MOUSE_BLOCK_Y == null || MOUSE_BLOCK_Z == null || MOUSE_BLOCK_DIM == null) {
            return;
        }
        try {
            MapProcessor processor = (MapProcessor) MAP_PROCESSOR.get(screen);
            if (processor == null || processor.getMapWorld() == null) {
                return;
            }
            int x = MOUSE_BLOCK_X.getInt(screen);
            int y = MOUSE_BLOCK_Y.getInt(screen);
            int z = MOUSE_BLOCK_Z.getInt(screen);
            ResourceKey<Level> dim = (ResourceKey<Level>) MOUSE_BLOCK_DIM.get(screen);
            new MapTeleporter().teleport(screen, processor.getMapWorld(), x, y, z, dim);
            context.playClickSound();
            context.playNavigationHaptic(controller);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private void performCreateWaypoint(Controller controller) {
        if (!SupportMods.minimap() || MOUSE_BLOCK_X == null || MOUSE_BLOCK_Y == null || MOUSE_BLOCK_Z == null || MOUSE_BLOCK_SCALE == null) {
            return;
        }
        try {
            int x = MOUSE_BLOCK_X.getInt(screen);
            int y = MOUSE_BLOCK_Y.getInt(screen);
            int z = MOUSE_BLOCK_Z.getInt(screen);
            double coordScale = MOUSE_BLOCK_SCALE.getDouble(screen);
            int yVal = (y == 32767) ? 32767 : y + 1;
            SupportMods.xaeroMinimap.createWaypoint(screen, x, yVal, z, coordScale, false);
            context.playClickSound();
            context.playNavigationHaptic(controller);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private void recenterOnPlayer(Controller controller) {
        Button attachBtn = getButton(ATTACHED_CAM_BTN);
        if (attachBtn != null && attachBtn.isActive()) {
            try {
                boolean wasAttached = ATTACHED_CAMERA != null && ATTACHED_CAMERA.getBoolean(null);
                if (wasAttached && ATTACHED_CAMERA != null) {
                    ATTACHED_CAMERA.setBoolean(null, false);
                }
            } catch (ReflectiveOperationException ignored) {
            }
            attachBtn.onPress(new MouseButtonInfo(1, 0));
            context.playClickSound();
            context.playNavigationHaptic(controller);
        }
    }

    private String resolveTeleportGuideLabel() {
        HoveredMapElementHolder<?, ?> hovered = getViewed();
        if (hovered != null) {
            if (hovered.getElement() instanceof Waypoint) {
                return "传送到此标点";
            }
            if (hovered.isRightClickValid()) {
                ArrayList<RightClickOption> options = hovered.getRightClickOptions();
                if (options != null) {
                    for (RightClickOption opt : options) {
                        if (opt != null && opt.isActive() && isTeleportOption(opt)) {
                            return "传送到此目标";
                        }
                    }
                }
            }
        }
        return "传送到光标";
    }

    private boolean isTeleportOption(RightClickOption opt) {
        try {
            if (RCLICK_NAME != null) {
                String raw = (String) RCLICK_NAME.get(opt);
                if (ControllerQolMath.isTeleportOptionText(raw)) {
                    return true;
                }
            }
        } catch (ReflectiveOperationException ignored) {
        }
        var comp = opt.getDisplayName();
        return comp != null && ControllerQolMath.isTeleportOptionText(comp.getString());
    }

    private GuiRightClickMenu getRightClickMenu() {
        if (RIGHT_CLICK_MENU == null) {
            return null;
        }
        try {
            return (GuiRightClickMenu) RIGHT_CLICK_MENU.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private HoveredMapElementHolder<?, ?> getViewed() {
        if (VIEWED == null) {
            return null;
        }
        try {
            return (HoveredMapElementHolder<?, ?>) VIEWED.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private Button getButton(Field f) {
        if (f == null) {
            return null;
        }
        try {
            return (Button) f.get(screen);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
