package net.zuretz.chattyping.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.zuretz.chattyping.ChatTypingLogic;
import net.zuretz.chattyping.TypingPayloads;

/**
 * Client-side state, rendering, and cross-mod bridge (invoked optionally by {@code controller_qol_compat}
 * when typing via LAN Mobile Web Input).
 */
public final class ChatTypingClientBridge {
    private static final String CONTROLIFY_KEYBOARD_OVERLAY =
            "dev.isxander.controlify.impl.gui.keyboard.KeyboardOverlayScreen";
    private static final int PILL_BG = 0x90080A0F;
    private static final int PILL_ACCENT = 0xFF55E0FF;
    private static final int TEXT_MUTED = 0xFFD0D6E2;
    private static final int TEXT_DEFAULT_NAME = 0xFFFFFFFF;

    private static final ChatTypingLogic.ClientTypingEmitter EMITTER = new ChatTypingLogic.ClientTypingEmitter();
    private static volatile List<ChatTypingLogic.TypingPlayerEntry> activeServerTypers = List.of();

    private static final Field CHAT_INPUT_FIELD = resolveChatInputField();
    private static volatile Field kbOverlayBgField;
    private static volatile boolean kbOverlayResolved;

    private static volatile Method chatHeadsRenderMethod;
    private static volatile boolean chatHeadsResolved;

    private ChatTypingClientBridge() {
    }

    /**
     * Public cross-mod hook for {@code controller_qol_compat} Mobile Web Input ({@code /api/sync} on chat target).
     */
    public static void notifyExternalChatEdit(String currentText) {
        EMITTER.onExternalEdit(currentText, System.currentTimeMillis());
    }

    /**
     * Public cross-mod hook for {@code controller_qol_compat} Mobile Web Input ({@code /api/submit} or clear).
     */
    public static void notifyExternalChatCleared() {
        EMITTER.onExternalCleared();
    }

    /**
     * Public cross-mod hook returning plain display names of OTHER currently typing players (for phone UI).
     */
    public static List<String> getOtherTypingPlainNames() {
        List<ChatTypingLogic.TypingPlayerEntry> others = getVisibleOtherTypers(Minecraft.getInstance());
        if (others.isEmpty()) {
            return List.of();
        }
        List<String> names = new ArrayList<>(others.size());
        for (ChatTypingLogic.TypingPlayerEntry entry : others) {
            names.add(entry.plainName());
        }
        return List.copyOf(names);
    }

    static void onReceiveServerState(List<ChatTypingLogic.TypingPlayerEntry> entries) {
        activeServerTypers = entries != null ? List.copyOf(entries) : List.of();
    }

    static void resetAll() {
        EMITTER.reset();
        activeServerTypers = List.of();
    }

    static void onClientTick(Minecraft mc) {
        if (mc == null || mc.player == null || mc.getConnection() == null) {
            resetAll();
            return;
        }
        Screen topScreen = mc.gui != null ? mc.gui.screen() : null;
        Screen unwrapped = unwrapKeyboardOverlay(topScreen);
        boolean chatOpen = unwrapped instanceof ChatScreen;
        String chatText = "";
        if (unwrapped instanceof ChatScreen cs) {
            EditBox box = getChatInputBox(cs);
            if (box != null && box.getValue() != null) {
                chatText = box.getValue();
            }
        }

        Boolean outbound = EMITTER.updateTick(chatOpen, chatText, System.currentTimeMillis());
        if (outbound != null && ClientPlayNetworking.canSend(TypingPayloads.TypingUpdatePayload.TYPE)) {
            ClientPlayNetworking.send(new TypingPayloads.TypingUpdatePayload(outbound));
        }
    }

    static void renderOnHud(GuiGraphicsExtractor graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.gui == null || mc.gui.hud == null || mc.gui.hud.isHidden()) {
            return;
        }
        Screen topScreen = mc.gui.screen();
        if (topScreen != null) {
            // When ChatScreen or KeyboardOverlayScreen is open, renderOnScreen handles exact foreground placement.
            return;
        }
        List<ChatTypingLogic.TypingPlayerEntry> others = getVisibleOtherTypers(mc);
        if (others.isEmpty()) {
            return;
        }
        int guiW = graphics.guiWidth();
        int guiH = graphics.guiHeight();
        // Bottom-left directly beneath ChatComponent's newest line (guiH - 40), avoiding centered hotbar/hearts
        int hotbarLeft = (guiW / 2) - 93;
        int estimatedW = estimatePillWidth(mc.font, others);
        int x = 2;
        int y = (x + estimatedW < hotbarLeft) ? (guiH - 37) : (guiH - 52);
        drawIndicatorPill(graphics, mc, others, x, Math.max(4, y));
    }

    static void renderOnScreen(Screen screen, GuiGraphicsExtractor graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || screen == null) {
            return;
        }
        Screen topScreen = mc.gui != null ? mc.gui.screen() : null;
        if (screen != topScreen) {
            return;
        }
        boolean isOverlay = isControlifyKeyboardOverlay(screen);
        Screen unwrapped = isOverlay ? unwrapKeyboardOverlay(screen) : screen;
        if (!(unwrapped instanceof ChatScreen cs)) {
            return;
        }
        List<ChatTypingLogic.TypingPlayerEntry> others = getVisibleOtherTypers(mc);
        if (others.isEmpty()) {
            return;
        }

        int x;
        int y;
        if (isOverlay) {
            // Above Controlify's virtual keyboard and just below the top-left Mobile Input banner
            x = 6;
            y = 24;
        } else {
            EditBox box = getChatInputBox(cs);
            String val = (box != null && box.getValue() != null) ? box.getValue() : "";
            if (val.startsWith("/")) {
                // Move to top-left while typing a /command so Brigadier CommandSuggestions popup is unobstructed
                x = 4;
                y = 4;
            } else {
                // Classic slot right above ChatScreen's bottom input bar (height - 14) and below chat log (height - 40)
                x = 2;
                y = Math.max(4, screen.height - 27);
            }
        }
        drawIndicatorPill(graphics, mc, others, x, y);
    }

    private static List<ChatTypingLogic.TypingPlayerEntry> getVisibleOtherTypers(Minecraft mc) {
        List<ChatTypingLogic.TypingPlayerEntry> current = activeServerTypers;
        if (current.isEmpty() || mc == null || mc.player == null) {
            return List.of();
        }
        UUID selfId = mc.player.getUUID();
        List<ChatTypingLogic.TypingPlayerEntry> filtered = new ArrayList<>(current.size());
        for (ChatTypingLogic.TypingPlayerEntry entry : current) {
            if (!entry.uuid().equals(selfId)) {
                filtered.add(entry);
            }
        }
        return filtered;
    }

    private static int estimatePillWidth(Font font, List<ChatTypingLogic.TypingPlayerEntry> others) {
        List<String> names = new ArrayList<>(others.size());
        for (ChatTypingLogic.TypingPlayerEntry e : others) {
            names.add(e.plainName());
        }
        String sample = ChatTypingLogic.formatPlainSummary(names, 2L * 350L); // "..." max width
        int headsCount = Math.min(3, others.size());
        int headsW = headsCount * 10;
        return 8 + headsW + font.width(sample) + 6;
    }

    private static void drawIndicatorPill(
            GuiGraphicsExtractor graphics,
            Minecraft mc,
            List<ChatTypingLogic.TypingPlayerEntry> others,
            int x,
            int y) {
        Font font = mc.font;
        long nowMs = System.currentTimeMillis();
        int padX = 4;
        int padY = 2;
        int pillH = font.lineHeight + padY * 2;

        // Pre-measure exact width using fixed "..." suffix so pill width doesn't jitter while dots animate!
        int contentW = 0;
        int maxHeads = Math.min(3, others.size());
        ClientPacketListener conn = mc.getConnection();
        Method headRenderer = resolveChatHeadsRenderer();
        List<PlayerInfo> headInfos = new ArrayList<>(maxHeads);
        if (headRenderer != null && conn != null) {
            for (int i = 0; i < maxHeads; i++) {
                PlayerInfo info = conn.getPlayerInfo(others.get(i).uuid());
                if (info != null) {
                    headInfos.add(info);
                }
            }
        }

        if (!headInfos.isEmpty()) {
            contentW += headInfos.size() * 10 + 1;
        } else {
            contentW += font.width("✎ ");
        }

        int displayNamesCount = Math.min(2, others.size());
        for (int i = 0; i < displayNamesCount; i++) {
            if (i > 0) {
                contentW += font.width("、");
            }
            contentW += measureEntryNameWidth(font, others.get(i));
        }
        String suffixFixed = others.size() > 2
                ? (" 等 " + others.size() + " 人正在输入...")
                : " 正在输入...";
        String suffixAnimated = others.size() > 2
                ? (" 等 " + others.size() + " 人正在输入" + ChatTypingLogic.animatedDots(nowMs))
                : (" 正在输入" + ChatTypingLogic.animatedDots(nowMs));
        int boxW = 2 + padX + contentW + font.width(suffixFixed) + padX;

        graphics.fill(x, y, x + boxW, y + pillH, PILL_BG);
        graphics.fill(x, y, x + 2, y + pillH, PILL_ACCENT);

        int curX = x + 2 + padX;
        int textY = y + padY;

        if (!headInfos.isEmpty()) {
            int headY = y + (pillH - 8) / 2;
            for (PlayerInfo info : headInfos) {
                try {
                    headRenderer.invoke(null, graphics, curX, headY, info, 1.0f);
                } catch (Throwable ignored) {
                }
                curX += 10;
            }
            curX += 1;
        } else {
            Component icon = Component.literal("✎ ");
            graphics.text(font, icon, curX, textY, PILL_ACCENT, true);
            curX += font.width(icon);
        }

        for (int i = 0; i < displayNamesCount; i++) {
            if (i > 0) {
                Component sep = Component.literal("、");
                graphics.text(font, sep, curX, textY, TEXT_MUTED, true);
                curX += font.width(sep);
            }
            curX = drawStyledEntryName(graphics, font, others.get(i), curX, textY);
        }

        Component tail = Component.literal(suffixAnimated);
        graphics.text(font, tail, curX, textY, TEXT_MUTED, true);
    }

    private static int measureEntryNameWidth(Font font, ChatTypingLogic.TypingPlayerEntry entry) {
        int w = 0;
        for (ChatTypingLogic.StyledSpan sp : entry.spans()) {
            if (!sp.text().isEmpty()) {
                String txt = sp.bold() ? ("§l" + sp.text()) : sp.text();
                w += font.width(Component.literal(txt));
            }
        }
        return w > 0 ? w : font.width(Component.literal(entry.plainName()));
    }

    private static int drawStyledEntryName(
            GuiGraphicsExtractor graphics,
            Font font,
            ChatTypingLogic.TypingPlayerEntry entry,
            int startX,
            int textY) {
        int curX = startX;
        boolean drewAny = false;
        for (ChatTypingLogic.StyledSpan sp : entry.spans()) {
            if (sp.text().isEmpty()) {
                continue;
            }
            String txt = sp.bold() ? ("§l" + sp.text()) : sp.text();
            Component seg = Component.literal(txt);
            int argb = sp.rgbColor() >= 0 ? (0xFF000000 | (sp.rgbColor() & 0xFFFFFF)) : TEXT_DEFAULT_NAME;
            graphics.text(font, seg, curX, textY, argb, true);
            curX += font.width(seg);
            drewAny = true;
        }
        if (!drewAny) {
            Component fallback = Component.literal(entry.plainName());
            graphics.text(font, fallback, curX, textY, TEXT_DEFAULT_NAME, true);
            curX += font.width(fallback);
        }
        return curX;
    }

    private static EditBox getChatInputBox(ChatScreen cs) {
        if (CHAT_INPUT_FIELD != null) {
            try {
                Object val = CHAT_INPUT_FIELD.get(cs);
                if (val instanceof EditBox eb) {
                    return eb;
                }
            } catch (Throwable ignored) {
            }
        }
        for (GuiEventListener child : cs.children()) {
            if (child instanceof EditBox eb) {
                return eb;
            }
        }
        return null;
    }

    private static Field resolveChatInputField() {
        try {
            Field f = ChatScreen.class.getDeclaredField("input");
            f.setAccessible(true);
            return f;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isControlifyKeyboardOverlay(Screen screen) {
        return screen != null && CONTROLIFY_KEYBOARD_OVERLAY.equals(screen.getClass().getName());
    }

    private static Screen unwrapKeyboardOverlay(Screen screen) {
        if (!isControlifyKeyboardOverlay(screen)) {
            return screen;
        }
        if (!kbOverlayResolved) {
            kbOverlayResolved = true;
            try {
                Field f = screen.getClass().getDeclaredField("backgroundScreen");
                f.setAccessible(true);
                kbOverlayBgField = f;
            } catch (Throwable ignored) {
                kbOverlayBgField = null;
            }
        }
        Field f = kbOverlayBgField;
        if (f != null) {
            try {
                Object bg = f.get(screen);
                if (bg instanceof Screen s) {
                    return s;
                }
            } catch (Throwable ignored) {
            }
        }
        return screen;
    }

    private static Method resolveChatHeadsRenderer() {
        if (!chatHeadsResolved) {
            chatHeadsResolved = true;
            try {
                if (FabricLoader.getInstance().isModLoaded("chat_heads")) {
                    Class<?> cls = Class.forName("dzwdz.chat_heads.ChatHeads");
                    chatHeadsRenderMethod = cls.getMethod(
                            "renderChatHead",
                            GuiGraphicsExtractor.class,
                            int.class,
                            int.class,
                            PlayerInfo.class,
                            float.class);
                }
            } catch (Throwable ignored) {
                chatHeadsRenderMethod = null;
            }
        }
        return chatHeadsRenderMethod;
    }
}
