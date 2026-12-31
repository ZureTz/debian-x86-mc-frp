package com.zuretz.controllerqol;

import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * In-game configuration screen for Controller QoL Compat's LAN / Tailscale Mobile Web Input service.
 * Accessible via Mod Menu (Title Screen or Pause Menu -> Mods -> Controller QoL Compat) as well as
 * the [⚙ 设置] shortcut pill on Controlify virtual keyboard screens.
 *
 * Uses native Minecraft widgets (CycleButton, EditBox, Button) so both Controlify gamepad focus/virtual
 * keyboard navigation and standard mouse/keyboard interaction work out-of-the-box without restarts.
 */
public final class ControllerQolConfigScreen extends Screen {
    private static final int PANEL_WIDTH = 360;
    private static final int LEFT_COL_WIDTH = 208;
    private static final int RIGHT_CARD_OFFSET = 220;
    private static final int RIGHT_CARD_WIDTH = 140;

    private final Screen parent;

    private boolean draftEnabled;
    private boolean preferOverlayHost;
    private MobileInputLogic.DisplayAddresses addresses;

    private CycleButton<Boolean> enableToggle;
    private EditBox portBox;
    private EditBox pinBox;
    private Button hostModeBtn;
    private Button applyBtn;
    private Button copyUrlBtn;
    private Button doneBtn;

    private String feedbackText;
    private int feedbackColor = 0xFF55FF55;
    private long feedbackUntilNanos;

    private String cachedQrUrl;
    private QrCodeMatrix cachedQrMatrix;

    private int panelLeft;
    private int yToggle;
    private int yPortLabel;
    private int yPortRow;
    private int yPinLabel;
    private int yPinRow;
    private int yHostRow;
    private int yActionRow;
    private int yDoneRow;

    public ControllerQolConfigScreen(Screen parent) {
        super(Component.literal("Controller QoL — 局域网手机网页打字设置"));
        this.parent = parent;
        MobileWebInputServer.ConfigSnapshot snap = MobileWebInputServer.snapshot();
        this.draftEnabled = snap.enabled();
        this.addresses = MobileInputLogic.discoverDisplayAddresses();
        this.preferOverlayHost = (this.addresses.lanIpv4() == null && this.addresses.overlayIpv4() != null);
    }

    @Override
    protected void init() {
        MobileWebInputServer.ConfigSnapshot snap = MobileWebInputServer.snapshot();
        String prevPortText = (this.portBox != null) ? this.portBox.getValue() : Integer.toString(snap.port());
        String prevPinText = (this.pinBox != null) ? this.pinBox.getValue() : snap.pin();

        this.panelLeft = Math.max(8, (this.width - PANEL_WIDTH) / 2);
        int leftX = this.panelLeft;

        this.yToggle = 38;
        this.yPortLabel = 63;
        this.yPortRow = 74;
        this.yPinLabel = 99;
        this.yPinRow = 110;
        this.yHostRow = 136;
        this.yActionRow = 162;
        this.yDoneRow = Math.max(194, this.height - 26);

        this.enableToggle = this.addRenderableWidget(
                CycleButton.onOffBuilder(this.draftEnabled)
                        .create(leftX, this.yToggle, LEFT_COL_WIDTH, 20, Component.literal("局域网手机打字"), (btn, enabled) -> {
                            this.draftEnabled = enabled;
                            if (enabled && this.pinBox != null && this.pinBox.getValue().trim().isEmpty()) {
                                this.pinBox.setValue(MobileInputConfig.generateRandomPin());
                            }
                            applyDraftToServer(enabled ? "✓ 已开启手机网页打字服务" : "○ 已关闭手机网页打字服务");
                        }));

        this.portBox = new EditBox(this.font, leftX, this.yPortRow, 132, 20, Component.literal("监听端口"));
        this.portBox.setMaxLength(5);
        this.portBox.setValue(prevPortText);
        this.portBox.setHint(Component.literal("25580"));
        this.portBox.setResponder(v -> updateActionButtonStates());
        this.addRenderableWidget(this.portBox);

        Button defaultPortBtn = Button.builder(Component.literal("默认 25580"), btn -> {
                    this.portBox.setValue(Integer.toString(MobileInputConfig.DEFAULT_PORT));
                    if (this.draftEnabled) {
                        applyDraftToServer("✓ 已恢复默认端口 25580");
                    } else {
                        updateActionButtonStates();
                    }
                })
                .bounds(leftX + 136, this.yPortRow, 72, 20)
                .tooltip(Tooltip.create(Component.literal("恢复默认端口 25580")))
                .build();
        this.addRenderableWidget(defaultPortBtn);

        this.pinBox = new EditBox(this.font, leftX, this.yPinRow, 132, 20, Component.literal("访问 PIN 码"));
        this.pinBox.setMaxLength(16);
        this.pinBox.setValue(prevPinText);
        this.pinBox.setHint(Component.literal("开启自动生成 4 位"));
        this.pinBox.setResponder(v -> updateActionButtonStates());
        this.addRenderableWidget(this.pinBox);

        Button randomPinBtn = Button.builder(Component.literal("随机刷新"), btn -> {
                    this.pinBox.setValue(MobileInputConfig.generateRandomPin());
                    applyDraftToServer(this.draftEnabled ? "✓ 已刷新并应用新 PIN 码" : "✓ 已生成新 PIN 码");
                })
                .bounds(leftX + 136, this.yPinRow, 72, 20)
                .tooltip(Tooltip.create(Component.literal("随机生成新的 4 位数字 PIN 码并立即更新二维码")))
                .build();
        this.addRenderableWidget(randomPinBtn);

        this.hostModeBtn = Button.builder(buildHostButtonLabel(), btn -> {
                    this.addresses = MobileInputLogic.discoverDisplayAddresses();
                    if (hasBothAddresses()) {
                        this.preferOverlayHost = !this.preferOverlayHost;
                        showFeedback(
                                this.preferOverlayHost ? "已切换为 Tailscale 组网扫码地址" : "已切换为局域网 Wi-Fi 扫码地址",
                                0xFFFFFF55);
                    } else {
                        showFeedback("已刷新本机网卡地址", 0xFFCCCCCC);
                    }
                    this.hostModeBtn.setMessage(buildHostButtonLabel());
                })
                .bounds(leftX, this.yHostRow, LEFT_COL_WIDTH, 20)
                .tooltip(Tooltip.create(Component.literal("在局域网 Wi-Fi 地址与 Tailscale 组网地址之间切换二维码与复制链接")))
                .build();
        this.addRenderableWidget(this.hostModeBtn);

        this.applyBtn = Button.builder(Component.literal("保存并应用"), btn -> applyDraftToServer("✓ 设置已保存并生效"))
                .bounds(leftX, this.yActionRow, 102, 20)
                .tooltip(Tooltip.create(Component.literal("保存修改后的端口与 PIN 码，无需重启游戏立即生效")))
                .build();
        this.addRenderableWidget(this.applyBtn);

        this.copyUrlBtn = Button.builder(Component.literal("复制配对链接"), btn -> copyActivePairingUrl())
                .bounds(leftX + 106, this.yActionRow, 102, 20)
                .tooltip(Tooltip.create(Component.literal("复制带 PIN 码的完整手机输入网址到剪贴板")))
                .build();
        this.addRenderableWidget(this.copyUrlBtn);

        this.doneBtn = Button.builder(CommonComponents.GUI_DONE, btn -> this.onClose())
                .bounds(this.width / 2 - 75, this.yDoneRow, 150, 20)
                .build();
        this.addRenderableWidget(this.doneBtn);

        updateActionButtonStates();
        this.setInitialFocus(this.enableToggle);
    }

    private boolean hasBothAddresses() {
        return this.addresses.lanIpv4() != null
                && !this.addresses.lanIpv4().isBlank()
                && this.addresses.overlayIpv4() != null
                && !this.addresses.overlayIpv4().isBlank();
    }

    private String selectedHost() {
        if (this.preferOverlayHost && this.addresses.overlayIpv4() != null && !this.addresses.overlayIpv4().isBlank()) {
            return this.addresses.overlayIpv4();
        }
        return this.addresses.primaryHost();
    }

    private Component buildHostButtonLabel() {
        if (hasBothAddresses()) {
            String tag = this.preferOverlayHost ? "Tailscale" : "局域网";
            return Component.literal("扫码地址: " + tag + " (" + selectedHost() + ")");
        }
        if (this.addresses.lanIpv4() != null) {
            return Component.literal("局域网地址: " + this.addresses.lanIpv4());
        }
        if (this.addresses.overlayIpv4() != null) {
            return Component.literal("Tailscale 地址: " + this.addresses.overlayIpv4());
        }
        return Component.literal("本机回环: 127.0.0.1 (点击重扫网卡)");
    }

    private Integer parseDraftPort() {
        if (this.portBox == null) {
            return null;
        }
        String raw = this.portBox.getValue().trim();
        if (raw.isEmpty()) {
            return null;
        }
        try {
            int p = Integer.parseInt(raw);
            return MobileInputConfig.isValidPort(p) ? p : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private boolean hasUnappliedChanges() {
        MobileWebInputServer.ConfigSnapshot snap = MobileWebInputServer.snapshot();
        Integer draftPort = parseDraftPort();
        String draftPin = this.pinBox != null ? this.pinBox.getValue().trim() : "";
        if (this.draftEnabled != snap.enabled()) {
            return true;
        }
        if (draftPort == null || draftPort != snap.port()) {
            return true;
        }
        return !Objects.equals(draftPin, snap.pin());
    }

    private void updateActionButtonStates() {
        MobileWebInputServer.ConfigSnapshot snap = MobileWebInputServer.snapshot();
        if (this.portBox != null) {
            Integer p = parseDraftPort();
            this.portBox.setTextColor(p != null ? 0xFFE0E0E0 : 0xFFFF6666);
        }
        if (this.pinBox != null) {
            String pin = this.pinBox.getValue().trim();
            boolean ok = pin.isEmpty() ? !this.draftEnabled : MobileInputConfig.isValidPin(pin);
            this.pinBox.setTextColor(ok ? 0xFFE0E0E0 : 0xFFFF6666);
        }
        if (this.applyBtn != null) {
            boolean dirty = hasUnappliedChanges();
            this.applyBtn.setMessage(Component.literal(dirty ? "保存并应用 *" : "保存并应用"));
        }
        if (this.copyUrlBtn != null) {
            this.copyUrlBtn.active = snap.running() && !snap.pin().isEmpty();
        }
    }

    private boolean applyDraftToServer(String successToast) {
        Integer port = parseDraftPort();
        if (port == null) {
            showFeedback("⚠ 端口号无效：请输入 1024 ~ 65535 之间的整数", 0xFFFF6666);
            updateActionButtonStates();
            return false;
        }
        String rawPin = this.pinBox != null ? this.pinBox.getValue().trim() : "";
        MobileWebInputServer.ApplyResult res = MobileWebInputServer.applySettings(this.draftEnabled, port, rawPin);
        if (!res.ok()) {
            showFeedback("⚠ " + res.errorMessage(), 0xFFFF6666);
            if (this.enableToggle != null && !res.running() && this.draftEnabled) {
                this.draftEnabled = false;
                this.enableToggle.setValue(false);
            }
            updateActionButtonStates();
            return false;
        }
        if (this.pinBox != null && !Objects.equals(this.pinBox.getValue(), res.pin())) {
            this.pinBox.setValue(res.pin());
        }
        if (this.portBox != null && !Objects.equals(this.portBox.getValue(), Integer.toString(res.port()))) {
            this.portBox.setValue(Integer.toString(res.port()));
        }
        if (successToast != null) {
            showFeedback(successToast, res.running() ? 0xFF55FF55 : 0xFFCCCCCC);
        }
        updateActionButtonStates();
        return true;
    }

    private void copyActivePairingUrl() {
        MobileWebInputServer.ConfigSnapshot snap = MobileWebInputServer.snapshot();
        if (!snap.running() || snap.pin().isEmpty()) {
            showFeedback("⚠ 请先开启服务后再复制配对链接", 0xFFFFCC55);
            return;
        }
        String url = MobileWebInputServer.buildPairingUrlForHost(selectedHost(), snap.port(), snap.pin());
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.keyboardHandler != null) {
            mc.keyboardHandler.setClipboard(url);
            showFeedback("✓ 已复制配对链接到剪贴板！", 0xFF55FF55);
        }
    }

    private void showFeedback(String msg, int color) {
        this.feedbackText = msg;
        this.feedbackColor = color;
        this.feedbackUntilNanos = System.nanoTime() + 3_500_000_000L;
    }

    @Override
    public void onClose() {
        // Auto-save valid unapplied port/PIN edits when pressing Done / Esc / Gamepad B
        if (hasUnappliedChanges() && parseDraftPort() != null) {
            String pin = this.pinBox != null ? this.pinBox.getValue().trim() : "";
            if (!this.draftEnabled || pin.isEmpty() || MobileInputConfig.isValidPin(pin)) {
                MobileWebInputServer.applySettings(this.draftEnabled, parseDraftPort(), pin);
            }
        }
        if (this.minecraft != null && this.minecraft.gui != null) {
            this.minecraft.gui.setScreen(this.parent);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);

        graphics.centeredText(this.font, this.title, this.width / 2, 10, 0xFFFFFFFF);

        MobileWebInputServer.ConfigSnapshot snap = MobileWebInputServer.snapshot();
        String subtitle;
        int subtitleColor;
        if (this.feedbackText != null && System.nanoTime() < this.feedbackUntilNanos) {
            subtitle = this.feedbackText;
            subtitleColor = this.feedbackColor;
        } else if (snap.running()) {
            subtitle = "● 服务运行中 — 端口 " + snap.port() + " (仅放行局域网 / Tailscale 私网 + PIN 校验)";
            subtitleColor = 0xFF55FF55;
        } else if (snap.lastError() != null && !snap.lastError().isBlank()) {
            subtitle = "⚠ 启动失败: " + snap.lastError();
            subtitleColor = 0xFFFF6666;
        } else {
            subtitle = "○ 服务已关闭 (未监听任何网络端口)";
            subtitleColor = 0xFFAAAAAA;
        }
        graphics.centeredText(this.font, subtitle, this.width / 2, 23, subtitleColor);

        int leftX = this.panelLeft;
        graphics.text(this.font, "监听端口 (1024-65535)", leftX + 1, this.yPortLabel, 0xFFCCCCCC, true);
        graphics.text(this.font, "访问 PIN 码 (4-16 位数字/字母)", leftX + 1, this.yPinLabel, 0xFFCCCCCC, true);

        renderQrCard(graphics, snap);
    }

    private void renderQrCard(GuiGraphicsExtractor graphics, MobileWebInputServer.ConfigSnapshot snap) {
        int cardX = this.panelLeft + RIGHT_CARD_OFFSET;
        int cardY = this.yToggle;
        int cardW = RIGHT_CARD_WIDTH;
        int cardH = (this.yActionRow + 20) - this.yToggle; // 144px

        if (cardX + cardW > this.width - 4) {
            return;
        }

        int borderColor = snap.running() ? 0xFF55FF55 : 0xFF555562;
        graphics.fill(cardX, cardY, cardX + cardW, cardY + cardH, 0xCC101016);
        graphics.outline(cardX, cardY, cardW, cardH, borderColor);

        if (!snap.running() || snap.pin().isEmpty()) {
            int midY = cardY + cardH / 2 - 14;
            graphics.centeredText(this.font, "手机扫码直连", cardX + cardW / 2, midY, 0xFFBBBBCC);
            graphics.centeredText(this.font, "在左侧开启后", cardX + cardW / 2, midY + 13, 0xFF888894);
            graphics.centeredText(this.font, "自动生成配对二维码", cardX + cardW / 2, midY + 25, 0xFF888894);
            return;
        }

        String pairingUrl = MobileWebInputServer.buildPairingUrlForHost(selectedHost(), snap.port(), snap.pin());
        QrCodeMatrix qr = getOrEncodeQr(pairingUrl);
        if (qr == null) {
            graphics.centeredText(this.font, "链接过长无法生成二维码", cardX + cardW / 2, cardY + cardH / 2 - 4, 0xFFFFCC55);
            return;
        }

        int quietModules = 2;
        int totalModules = qr.size() + quietModules * 2;
        int maxQrBox = Math.min(cardW - 12, cardH - 30);
        int scale = Math.max(2, Math.min(4, maxQrBox / totalModules));
        int qrPx = totalModules * scale;
        int qrLeft = cardX + (cardW - qrPx) / 2;
        int qrTop = cardY + 6 + Math.max(0, (maxQrBox - qrPx) / 2);

        // White quiet zone + background
        graphics.fill(qrLeft, qrTop, qrLeft + qrPx, qrTop + qrPx, 0xFFFFFFFF);

        // Merge horizontal runs of dark modules per row for minimal draw calls and crisp integer edges
        int modulesLeft = qrLeft + quietModules * scale;
        int modulesTop = qrTop + quietModules * scale;
        int n = qr.size();
        for (int my = 0; my < n; my++) {
            int py = modulesTop + my * scale;
            int x = 0;
            while (x < n) {
                if (!qr.isDark(x, my)) {
                    x++;
                    continue;
                }
                int start = x;
                while (x < n && qr.isDark(x, my)) {
                    x++;
                }
                graphics.fill(
                        modulesLeft + start * scale,
                        py,
                        modulesLeft + x * scale,
                        py + scale,
                        0xFF000000);
            }
        }

        int captionY = qrTop + qrPx + 4;
        graphics.centeredText(this.font, "手机相机扫码直连", cardX + cardW / 2, captionY, 0xFFFFFF55);
        if (captionY + 11 <= cardY + cardH - 10) {
            graphics.centeredText(this.font, "PIN: " + snap.pin(), cardX + cardW / 2, captionY + 11, 0xFFDDDDDD);
        }

        // Full URL preview below columns when screen height allows
        if (this.yDoneRow - (this.yActionRow + 20) >= 16) {
            graphics.centeredText(this.font, pairingUrl, this.width / 2, this.yActionRow + 24, 0xFF99AA99);
        }
    }

    private QrCodeMatrix getOrEncodeQr(String url) {
        if (!Objects.equals(url, this.cachedQrUrl)) {
            this.cachedQrUrl = url;
            this.cachedQrMatrix = QrCodeMatrix.encode(url);
        }
        return this.cachedQrMatrix;
    }
}
