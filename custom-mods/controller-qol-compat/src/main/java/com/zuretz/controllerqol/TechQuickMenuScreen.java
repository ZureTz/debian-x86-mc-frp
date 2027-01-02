package com.zuretz.controllerqol;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Controller-first quick command panel unifying Litematica, Syncmatica, MiniHUD, and Tweakeroo
 * into a single zero-friction screen reachable from 1 slot in Controlify's Radial Menu.
 */
public final class TechQuickMenuScreen extends Screen {
    private static final int PANEL_W = 348;
    private static final int GAP = 4;
    private static final int ROW_H = 20;

    Button toggleRenderBtn;
    Button toggleEasyPlaceBtn;
    Button layerDownBtn;
    Button layerModeBtn;
    Button layerUpBtn;
    Button toolToggleBtn;
    Button toolModeBtn;
    Button miniHudMainBtn;
    Button lightLevelBtn;
    Button slimeBtn;
    Button structureBtn;
    Button shapeRenderBtn;
    Button tweakToolSwitchBtn;
    Button closeBtn;

    private int panelLeft;
    private int panelTop;
    private int panelHeight;
    private int section1Y;
    private int section2Y;

    public TechQuickMenuScreen() {
        super(Component.literal("生电快捷面板 (Litematica / Syncmatica / MiniHUD)"));
    }

    @Override
    protected void init() {
        int col3W = (PANEL_W - GAP * 2) / 3;
        int col2W = (PANEL_W - GAP) / 2;
        int col4W = (PANEL_W - GAP * 3) / 4;

        this.panelHeight = 228;
        this.panelLeft = Math.max(8, (this.width - PANEL_W) / 2);
        this.panelTop = Math.max(8, (this.height - this.panelHeight) / 2);

        int x = this.panelLeft;
        int y = this.panelTop + 28;
        this.section1Y = y;
        y += 12;

        boolean hasLit = TechModBridge.hasLitematica();
        boolean hasSync = TechModBridge.hasSyncmatica();
        boolean hasMini = TechModBridge.hasMiniHud();
        boolean hasTweak = TechModBridge.hasTweakeroo();

        // Row 1: Main Menu | Syncmatica Shared | Placements
        Button mainMenuBtn = addRenderableWidget(Button.builder(
                        Component.literal("投影主菜单"),
                        b -> TechModBridge.openLitematicaMainMenu())
                .bounds(x, y, col3W, ROW_H).build());
        mainMenuBtn.active = hasLit;

        Button syncBtn = addRenderableWidget(Button.builder(
                        Component.literal("全服共享投影"),
                        b -> TechModBridge.openSyncmaticaServerPlacements())
                .bounds(x + col3W + GAP, y, col3W, ROW_H).build());
        syncBtn.active = hasSync;

        Button placeBtn = addRenderableWidget(Button.builder(
                        Component.literal("已放置投影"),
                        b -> TechModBridge.openLitematicaPlacements())
                .bounds(x + (col3W + GAP) * 2, y, PANEL_W - (col3W + GAP) * 2, ROW_H).build());
        placeBtn.active = hasLit;
        y += ROW_H + GAP;

        // Row 2: Material List | Verifier | Render Layer Settings
        Button matBtn = addRenderableWidget(Button.builder(
                        Component.literal("材料清单"),
                        b -> TechModBridge.openLitematicaMaterialList())
                .bounds(x, y, col3W, ROW_H).build());
        matBtn.active = hasLit;

        Button verBtn = addRenderableWidget(Button.builder(
                        Component.literal("投影校验器"),
                        b -> TechModBridge.openLitematicaVerifier())
                .bounds(x + col3W + GAP, y, col3W, ROW_H).build());
        verBtn.active = hasLit;

        Button layerCfgBtn = addRenderableWidget(Button.builder(
                        Component.literal("渲染层设置"),
                        b -> TechModBridge.openLitematicaRenderLayer())
                .bounds(x + (col3W + GAP) * 2, y, PANEL_W - (col3W + GAP) * 2, ROW_H).build());
        layerCfgBtn.active = hasLit;
        y += ROW_H + GAP;

        // Row 3: Schematic Render [X] | Easy Place [Y]
        this.toggleRenderBtn = addRenderableWidget(Button.builder(
                        Component.empty(),
                        b -> {
                            TechModBridge.toggleLitematicaRendering();
                            refreshDynamicLabels();
                        })
                .bounds(x, y, col2W, ROW_H).build());
        this.toggleRenderBtn.active = hasLit;

        this.toggleEasyPlaceBtn = addRenderableWidget(Button.builder(
                        Component.empty(),
                        b -> {
                            TechModBridge.toggleEasyPlace();
                            refreshDynamicLabels();
                        })
                .bounds(x + col2W + GAP, y, PANEL_W - col2W - GAP, ROW_H).build());
        this.toggleEasyPlaceBtn.active = hasLit;
        y += ROW_H + GAP;

        // Row 4: Layer -1 [LB] | Layer Mode | Layer +1 [RB]
        int sideBtnW = 92;
        int midBtnW = PANEL_W - sideBtnW * 2 - GAP * 2;
        this.layerDownBtn = addRenderableWidget(Button.builder(
                        Component.literal("层下移 -1"),
                        b -> {
                            TechModBridge.moveLayer(-1);
                            refreshDynamicLabels();
                        })
                .bounds(x, y, sideBtnW, ROW_H).build());
        this.layerDownBtn.active = hasLit;

        this.layerModeBtn = addRenderableWidget(Button.builder(
                        Component.empty(),
                        b -> {
                            TechModBridge.cycleLayerMode(false);
                            refreshDynamicLabels();
                        })
                .bounds(x + sideBtnW + GAP, y, midBtnW, ROW_H).build());
        this.layerModeBtn.active = hasLit;

        this.layerUpBtn = addRenderableWidget(Button.builder(
                        Component.literal("层上移 +1"),
                        b -> {
                            TechModBridge.moveLayer(1);
                            refreshDynamicLabels();
                        })
                .bounds(x + sideBtnW + GAP + midBtnW + GAP, y, sideBtnW, ROW_H).build());
        this.layerUpBtn.active = hasLit;
        y += ROW_H + GAP;

        // Row 5: Stick Tool | Tool Mode | Nudge +1
        this.toolToggleBtn = addRenderableWidget(Button.builder(
                        Component.empty(),
                        b -> {
                            TechModBridge.toggleToolItemEnabled();
                            refreshDynamicLabels();
                        })
                .bounds(x, y, col3W, ROW_H).build());
        this.toolToggleBtn.active = hasLit;

        this.toolModeBtn = addRenderableWidget(Button.builder(
                        Component.empty(),
                        b -> {
                            TechModBridge.cycleToolMode(Minecraft.getInstance(), false);
                            refreshDynamicLabels();
                        })
                .bounds(x + col3W + GAP, y, col3W, ROW_H).build());
        this.toolModeBtn.active = hasLit;

        Button nudgeBtn = addRenderableWidget(Button.builder(
                        Component.literal("选区前移 +1"),
                        b -> TechModBridge.nudgeSelection(Minecraft.getInstance(), 1))
                .bounds(x + (col3W + GAP) * 2, y, PANEL_W - (col3W + GAP) * 2, ROW_H).build());
        nudgeBtn.active = hasLit;
        y += ROW_H + 10;

        // Section 2: MiniHUD & Tweakeroo
        this.section2Y = y;
        y += 12;

        // Row 6: MiniHUD Main | MiniHUD Config | Shape Manager (128-block Despawn Sphere)
        this.miniHudMainBtn = addRenderableWidget(Button.builder(
                        Component.empty(),
                        b -> {
                            TechModBridge.toggleMiniHudMain();
                            refreshDynamicLabels();
                        })
                .bounds(x, y, col3W, ROW_H).build());
        this.miniHudMainBtn.active = hasMini;

        Button miniCfgBtn = addRenderableWidget(Button.builder(
                        Component.literal("MiniHUD 设置"),
                        b -> TechModBridge.openMiniHudConfigs())
                .bounds(x + col3W + GAP, y, col3W, ROW_H).build());
        miniCfgBtn.active = hasMini;

        Button shapeMgrBtn = addRenderableWidget(Button.builder(
                        Component.literal("刷怪球/图形管理"),
                        b -> TechModBridge.openMiniHudShapeManager())
                .bounds(x + (col3W + GAP) * 2, y, PANEL_W - (col3W + GAP) * 2, ROW_H).build());
        shapeMgrBtn.active = hasMini;
        y += ROW_H + GAP;

        // Row 7: Light Level | Slime Chunks | Structures | Shape Renderer
        this.lightLevelBtn = addRenderableWidget(Button.builder(
                        Component.empty(),
                        b -> {
                            TechModBridge.toggleMiniHudRenderer("OVERLAY_LIGHT_LEVEL", "光照刷怪提示");
                            refreshDynamicLabels();
                        })
                .bounds(x, y, col4W, ROW_H).build());
        this.lightLevelBtn.active = hasMini;

        this.slimeBtn = addRenderableWidget(Button.builder(
                        Component.empty(),
                        b -> {
                            TechModBridge.toggleMiniHudRenderer("OVERLAY_SLIME_CHUNKS_OVERLAY", "史莱姆区块");
                            refreshDynamicLabels();
                        })
                .bounds(x + col4W + GAP, y, col4W, ROW_H).build());
        this.slimeBtn.active = hasMini;

        this.structureBtn = addRenderableWidget(Button.builder(
                        Component.empty(),
                        b -> {
                            TechModBridge.toggleMiniHudRenderer("OVERLAY_STRUCTURE_MAIN_TOGGLE", "结构刷怪框");
                            refreshDynamicLabels();
                        })
                .bounds(x + (col4W + GAP) * 2, y, col4W, ROW_H).build());
        this.structureBtn.active = hasMini;

        this.shapeRenderBtn = addRenderableWidget(Button.builder(
                        Component.empty(),
                        b -> {
                            TechModBridge.toggleMiniHudRenderer("SHAPE_RENDERER", "3D 刷怪球/图形");
                            refreshDynamicLabels();
                        })
                .bounds(x + (col4W + GAP) * 3, y, PANEL_W - (col4W + GAP) * 3, ROW_H).build());
        this.shapeRenderBtn.active = hasMini;
        y += ROW_H + GAP + 2;

        // Row 8: Tweakeroo Tool Switch | Tweakeroo Settings | Litematica Settings | Close [B]
        this.tweakToolSwitchBtn = addRenderableWidget(Button.builder(
                        Component.empty(),
                        b -> {
                            TechModBridge.toggleTweakerooToolSwitch();
                            refreshDynamicLabels();
                        })
                .bounds(x, y, col4W, ROW_H).build());
        this.tweakToolSwitchBtn.active = hasTweak;

        Button tweakBtn = addRenderableWidget(Button.builder(
                        Component.literal("Tweak设置"),
                        b -> TechModBridge.openTweakerooConfigs())
                .bounds(x + col4W + GAP, y, col4W, ROW_H).build());
        tweakBtn.active = hasTweak;

        Button litCfgBtn = addRenderableWidget(Button.builder(
                        Component.literal("投影设置"),
                        b -> TechModBridge.openLitematicaConfigs())
                .bounds(x + (col4W + GAP) * 2, y, col4W, ROW_H).build());
        litCfgBtn.active = hasLit;

        this.closeBtn = addRenderableWidget(Button.builder(
                        Component.literal("关闭"),
                        b -> onClose())
                .bounds(x + (col4W + GAP) * 3, y, PANEL_W - (col4W + GAP) * 3, ROW_H).build());

        refreshDynamicLabels();
    }

    void refreshDynamicLabels() {
        if (toggleRenderBtn != null) {
            toggleRenderBtn.setMessage(Component.literal(
                    "投影渲染: " + statusTag(TechModBridge.isLitematicaRenderingEnabled())));
        }
        if (toggleEasyPlaceBtn != null) {
            boolean on = TechModBridge.isEasyPlaceEnabled();
            String label = on
                    ? "轻松放置: §a开 §7(" + TechModBridge.getEffectiveEasyPlaceProtocolShortLabel() + ")"
                    : "轻松放置: §7关";
            toggleEasyPlaceBtn.setMessage(Component.literal(label));
        }
        if (layerModeBtn != null) {
            layerModeBtn.setMessage(Component.literal("层: " + TechModBridge.getLayerSummary()));
        }
        if (toolToggleBtn != null) {
            toolToggleBtn.setMessage(Component.literal(
                    "木棍工具: " + statusTag(TechModBridge.isToolItemEnabled())));
        }
        if (toolModeBtn != null) {
            String mode = TechModBridge.getToolModeDisplayName();
            if (mode.length() > 8) {
                mode = mode.substring(0, 8) + "…";
            }
            toolModeBtn.setMessage(Component.literal("模式: " + mode));
        }
        if (miniHudMainBtn != null) {
            miniHudMainBtn.setMessage(Component.literal(
                    "MiniHUD: " + statusTag(TechModBridge.isMiniHudMainEnabled())));
        }
        if (lightLevelBtn != null) {
            lightLevelBtn.setMessage(Component.literal(
                    "光照:" + shortTag(TechModBridge.isMiniHudRendererEnabled("OVERLAY_LIGHT_LEVEL"))));
        }
        if (slimeBtn != null) {
            slimeBtn.setMessage(Component.literal(
                    "史莱姆:" + shortTag(TechModBridge.isMiniHudRendererEnabled("OVERLAY_SLIME_CHUNKS_OVERLAY"))));
        }
        if (structureBtn != null) {
            structureBtn.setMessage(Component.literal(
                    "结构框:" + shortTag(TechModBridge.isMiniHudRendererEnabled("OVERLAY_STRUCTURE_MAIN_TOGGLE"))));
        }
        if (shapeRenderBtn != null) {
            shapeRenderBtn.setMessage(Component.literal(
                    "图形:" + shortTag(TechModBridge.isMiniHudRendererEnabled("SHAPE_RENDERER"))));
        }
        if (tweakToolSwitchBtn != null) {
            tweakToolSwitchBtn.setMessage(Component.literal(
                    "切工具:" + shortTag(TechModBridge.isTweakerooToolSwitchEnabled())));
        }
    }

    private static String statusTag(boolean on) {
        return on ? "§a开" : "§7关";
    }

    private static String shortTag(boolean on) {
        return on ? "§a开" : "§7关";
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        int bgPad = 8;
        int bx1 = this.panelLeft - bgPad;
        int by1 = this.panelTop - 4;
        int bx2 = this.panelLeft + PANEL_W + bgPad;
        int by2 = this.panelTop + this.panelHeight + 8;

        graphics.fill(bx1, by1, bx2, by2, 0xCC10131A);
        graphics.outline(bx1, by1, bx2 - bx1, by2 - by1, 0xFF4C6B8A);

        graphics.centeredText(
                this.font,
                Component.literal("§b生电快捷面板 §7— Litematica · Syncmatica · MiniHUD"),
                this.panelLeft + PANEL_W / 2,
                this.panelTop + 4,
                0xFFFFFFFF);

        boolean easyOn = TechModBridge.isEasyPlaceEnabled();
        String easySummary = easyOn
                ? "§a开 §7[" + TechModBridge.getEffectiveEasyPlaceProtocolShortLabel() + "]"
                : "§7关";
        String summary = "§7层: §f" + TechModBridge.getLayerSummary()
                + "  §7|  轻松放置: " + easySummary
                + "  §7|  切工具: " + statusTag(TechModBridge.isTweakerooToolSwitchEnabled())
                + "  §7|  MiniHUD: " + statusTag(TechModBridge.isMiniHudMainEnabled());
        graphics.centeredText(this.font, Component.literal(summary), this.panelLeft + PANEL_W / 2, this.panelTop + 16, 0xFFCCCCCC);

        graphics.text(this.font, Component.literal("§e▸ 投影与全服共享 (Litematica / Syncmatica)"), this.panelLeft, this.section1Y, 0xFFFFFFFF, true);
        graphics.text(this.font, Component.literal("§e▸ 范围监测与辅助 (MiniHUD / Tweakeroo)"), this.panelLeft, this.section2Y, 0xFFFFFFFF, true);

        super.extractRenderState(graphics);
    }

    @Override
    public void onClose() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.gui != null) {
            mc.gui.setScreen(null);
        }
    }
}
