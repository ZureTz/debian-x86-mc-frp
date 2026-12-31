package com.zuretz.controllerqol;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.Message;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.tree.CommandNode;
import dev.isxander.controlify.impl.gui.keyboard.KeyboardOverlayScreen;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.commands.SuggestionBox;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.StringUtil;

/**
 * Thread-safe bridge between the Mobile Web Input HTTP worker threads and Minecraft's client main thread.
 */
final class MobileInputGameBridge {
    private static final Field KB_OVERLAY_BG_FIELD = findField(KeyboardOverlayScreen.class, "backgroundScreen");
    private static final Field CHAT_ALL_MESSAGES_FIELD = findField(ChatComponent.class, "allMessages");
    private static final Field CHAT_INPUT_FIELD = findField(ChatScreen.class, "input");
    private static final Field SIGN_LINES_FIELD = findField(AbstractSignEditScreen.class, "signLines");
    private static final Method SIGN_ON_DONE_METHOD = findMethod(AbstractSignEditScreen.class, "onDone");

    private static final int MAX_CHAT_SNAPSHOT = 25;
    private static final int MAX_SUGGESTIONS = 40;

    private MobileInputGameBridge() {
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

    private static Method findMethod(Class<?> owner, String name, Class<?>... params) {
        try {
            Method m = owner.getDeclaredMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException e) {
            ControllerQolEntrypoint.LOGGER.warn("Could not reflect {}.{}()", owner.getName(), name, e);
            return null;
        }
    }

    private static boolean isModLoadedSafe(String modId) {
        try {
            return FabricLoader.getInstance().isModLoaded(modId);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean hasRei() {
        return isModLoadedSafe("roughlyenoughitems");
    }

    private static boolean hasServerWaypoint() {
        return isModLoadedSafe("server_waypoint");
    }

    private static boolean hasXaeroMinimap() {
        return isModLoadedSafe("xaerominimap");
    }

    private static Screen getCurrentScreen(Minecraft mc) {
        return mc != null && mc.gui != null ? mc.gui.screen() : null;
    }

    private static <T> T runOnClientThread(Supplier<T> task, T fallback, long timeoutMs) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return fallback;
        }
        if (mc.isSameThread()) {
            try {
                return task.get();
            } catch (Throwable t) {
                ControllerQolEntrypoint.LOGGER.warn("MobileInput task error on client thread", t);
                return fallback;
            }
        }
        CompletableFuture<T> future = new CompletableFuture<>();
        try {
            mc.execute(() -> {
                try {
                    future.complete(task.get());
                } catch (Throwable t) {
                    future.completeExceptionally(t);
                }
            });
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            return fallback;
        }
    }

    static JsonObject pollState() {
        JsonObject fallback = new JsonObject();
        fallback.addProperty("ok", true);
        fallback.addProperty("inWorld", false);
        fallback.add("targets", new JsonArray());
        fallback.addProperty("recommendedTarget", "chat");
        fallback.add("recentMessages", new JsonArray());
        return runOnClientThread(MobileInputGameBridge::pollStateOnMain, fallback, 400);
    }

    private static JsonObject pollStateOnMain() {
        Minecraft mc = Minecraft.getInstance();
        JsonObject res = new JsonObject();
        res.addProperty("ok", true);

        boolean inWorld = mc.player != null && mc.level != null && mc.player.connection != null;
        res.addProperty("inWorld", inWorld);

        if (inWorld) {
            int bx = mc.player.getBlockX();
            int by = mc.player.getBlockY();
            int bz = mc.player.getBlockZ();
            res.addProperty("playerCoords", bx + " " + by + " " + bz);
            res.addProperty("dimension", mc.level.dimension().identifier().toString());
        } else {
            res.addProperty("playerCoords", "");
            res.addProperty("dimension", "");
        }

        Screen rawScreen = getCurrentScreen(mc);
        boolean hasKeyboardOverlay = rawScreen instanceof KeyboardOverlayScreen;
        Screen effectiveScreen = unwrapScreen(rawScreen);

        JsonArray targets = new JsonArray();
        String recommended = "chat";

        // 1. Sign 4-line editor
        if (effectiveScreen instanceof AbstractSignEditScreen signScreen) {
            EditBox[] lines = getSignLines(signScreen);
            if (lines != null && lines.length > 0) {
                int activeIdx = findFocusedSignLine(signScreen, lines);
                for (int i = 0; i < lines.length; i++) {
                    EditBox lineBox = lines[i];
                    JsonObject t = new JsonObject();
                    t.addProperty("id", "sign:" + i);
                    t.addProperty("label", "告示牌 第 " + (i + 1) + " 行");
                    t.addProperty("kind", "sign");
                    t.addProperty("lineIndex", i);
                    t.addProperty("value", lineBox != null && lineBox.getValue() != null ? lineBox.getValue() : "");
                    t.addProperty("hasKeyboardOverlay", hasKeyboardOverlay);
                    targets.add(t);
                }
                recommended = "sign:" + activeIdx;
            }
        } else if (effectiveScreen != null && !(effectiveScreen instanceof ChatScreen)) {
            // 2. General EditBox on any vanilla or modded Screen
            EditBox primaryBox = resolvePrimaryEditBox(effectiveScreen);
            if (primaryBox != null) {
                JsonObject t = new JsonObject();
                t.addProperty("id", "widget");
                t.addProperty("label", describeScreenTarget(effectiveScreen));
                t.addProperty("kind", isWaypointAddOrEditScreen(effectiveScreen) ? "waypoint_form" : "widget");
                t.addProperty("value", primaryBox.getValue() != null ? primaryBox.getValue() : "");
                t.addProperty("canDirectSaveWaypoint", isWaypointAddOrEditScreen(effectiveScreen));
                t.addProperty("hasKeyboardOverlay", hasKeyboardOverlay);
                targets.add(t);
                recommended = "widget";
            }
        }

        // 3. REI Search Box when on a container screen with REI visible
        if (effectiveScreen instanceof AbstractContainerScreen<?> && hasRei() && MobileInputReiHelper.isSearchAvailable()) {
            JsonObject t = new JsonObject();
            t.addProperty("id", "rei");
            t.addProperty("label", "REI 合成表搜索");
            t.addProperty("kind", "rei");
            t.addProperty("value", MobileInputReiHelper.getSearchText());
            t.addProperty("hasKeyboardOverlay", false);
            targets.add(t);
            if ("chat".equals(recommended)) {
                recommended = "rei";
            }
        }

        // 4. Public Chat & Command target
        if (inWorld || effectiveScreen instanceof ChatScreen) {
            JsonObject chatTarget = new JsonObject();
            chatTarget.addProperty("id", "chat");
            chatTarget.addProperty("label", effectiveScreen instanceof ChatScreen ? "聊天框 (已打开)" : "公屏聊天 / 指令");
            chatTarget.addProperty("kind", "chat");
            String openChatVal = "";
            boolean chatOpen = false;
            if (effectiveScreen instanceof ChatScreen cs) {
                chatOpen = true;
                EditBox chatBox = getChatEditBox(cs);
                if (chatBox != null && chatBox.getValue() != null) {
                    openChatVal = chatBox.getValue();
                }
            }
            chatTarget.addProperty("chatScreenOpen", chatOpen);
            chatTarget.addProperty("value", openChatVal);
            targets.add(chatTarget);
        }

        res.add("targets", targets);
        res.addProperty("recommendedTarget", recommended);
        res.add("recentMessages", collectRecentChatMessages(mc));
        res.add("onlinePlayers", collectOnlinePlayerNames(mc));
        return res;
    }

    static JsonObject syncText(String targetId, String text) {
        JsonObject fallback = new JsonObject();
        fallback.addProperty("ok", false);
        return runOnClientThread(() -> syncTextOnMain(targetId, text), fallback, 400);
    }

    private static JsonObject syncTextOnMain(String targetId, String rawText) {
        Minecraft mc = Minecraft.getInstance();
        String text = rawText != null ? rawText : "";
        String tid = targetId != null ? targetId : "chat";
        JsonObject res = new JsonObject();

        Screen effectiveScreen = unwrapScreen(getCurrentScreen(mc));
        boolean applied = false;

        if (tid.startsWith("sign:") && effectiveScreen instanceof AbstractSignEditScreen signScreen) {
            int lineIdx = parseSignIndex(tid);
            EditBox[] lines = getSignLines(signScreen);
            if (lines != null && lineIdx >= 0 && lineIdx < lines.length && lines[lineIdx] != null) {
                applyToEditBox(signScreen, lines[lineIdx], text);
                applied = true;
            }
        } else if ("widget".equals(tid) && effectiveScreen != null && !(effectiveScreen instanceof ChatScreen)) {
            EditBox box = resolvePrimaryEditBox(effectiveScreen);
            if (box != null) {
                applyToEditBox(effectiveScreen, box, text);
                applied = true;
            }
        } else if ("rei".equals(tid) && hasRei()) {
            applied = MobileInputReiHelper.setSearchText(text);
        } else if ("chat".equals(tid)) {
            if (effectiveScreen instanceof ChatScreen cs) {
                EditBox chatBox = getChatEditBox(cs);
                if (chatBox != null) {
                    applyToEditBox(cs, chatBox, text);
                }
            }
            applied = true;
        }

        res.addProperty("ok", applied);
        return res;
    }

    static JsonObject submit(String targetId, String text, String action) {
        JsonObject fallback = new JsonObject();
        fallback.addProperty("ok", false);
        return runOnClientThread(() -> submitOnMain(targetId, text, action), fallback, 500);
    }

    private static JsonObject submitOnMain(String targetId, String rawText, String rawAction) {
        Minecraft mc = Minecraft.getInstance();
        String text = rawText != null ? rawText : "";
        String tid = targetId != null ? targetId : "chat";
        String action = rawAction != null ? rawAction : "submit";
        JsonObject res = new JsonObject();

        Screen topScreen = getCurrentScreen(mc);
        Screen effectiveScreen = unwrapScreen(topScreen);

        if (tid.startsWith("sign:") && effectiveScreen instanceof AbstractSignEditScreen signScreen) {
            int lineIdx = parseSignIndex(tid);
            EditBox[] lines = getSignLines(signScreen);
            if (lines != null && lineIdx >= 0 && lineIdx < lines.length && lines[lineIdx] != null) {
                applyToEditBox(signScreen, lines[lineIdx], text);
                if ("next_line".equals(action) && lineIdx + 1 < lines.length && lines[lineIdx + 1] != null) {
                    EditBox nextBox = lines[lineIdx + 1];
                    signScreen.setFocused(nextBox);
                    nextBox.setFocused(true);
                    res.addProperty("ok", true);
                    res.addProperty("nextTarget", "sign:" + (lineIdx + 1));
                    return res;
                }
            }
            if (topScreen instanceof KeyboardOverlayScreen overlay) {
                overlay.onClose();
            }
            invokeSignDone(signScreen);
            res.addProperty("ok", true);
            res.addProperty("closed", true);
            return res;
        }

        if ("widget".equals(tid) && effectiveScreen != null && !(effectiveScreen instanceof ChatScreen)) {
            EditBox box = resolvePrimaryEditBox(effectiveScreen);
            if (box != null) {
                applyToEditBox(effectiveScreen, box, text);
            }
            if (topScreen instanceof KeyboardOverlayScreen overlay) {
                overlay.onClose();
            }
            if ("save_waypoint".equals(action)) {
                clickWaypointConfirmButton(effectiveScreen);
            }
            res.addProperty("ok", true);
            res.addProperty("closedKeyboard", topScreen instanceof KeyboardOverlayScreen);
            return res;
        }

        if ("rei".equals(tid) && hasRei()) {
            boolean ok = MobileInputReiHelper.setSearchText(text);
            if (topScreen instanceof KeyboardOverlayScreen overlay) {
                overlay.onClose();
            }
            res.addProperty("ok", ok);
            return res;
        }

        // Default: Chat / Command send
        if (effectiveScreen instanceof ChatScreen cs) {
            if (topScreen instanceof KeyboardOverlayScreen overlay) {
                overlay.onClose();
            }
            String normalized = cs.normalizeChatMessage(text);
            if (!normalized.isEmpty()) {
                cs.handleChatInput(normalized, true);
            }
            EditBox chatBox = getChatEditBox(cs);
            if (chatBox != null) {
                chatBox.setValue("");
            }
            if (mc.gui != null && getCurrentScreen(mc) instanceof ChatScreen) {
                mc.gui.setScreen(null);
            }
            res.addProperty("ok", true);
            res.addProperty("sentChat", !normalized.isEmpty());
            return res;
        }

        if (mc.player != null && mc.player.connection != null) {
            String normalized = StringUtil.trimChatMessage(text.trim().replaceAll("\\s+", " "));
            if (!normalized.isEmpty()) {
                if (mc.gui != null && mc.gui.hud != null) {
                    mc.gui.hud.getChat().addRecentChat(normalized);
                }
                if (normalized.startsWith("/")) {
                    mc.player.connection.sendCommand(normalized.substring(1));
                } else {
                    mc.player.connection.sendChat(normalized);
                }
                res.addProperty("ok", true);
                res.addProperty("sentChat", true);
                return res;
            }
        }

        res.addProperty("ok", false);
        return res;
    }

    private record PendingCompletion(
            boolean isCommand,
            String token,
            String usage,
            boolean usageError,
            int defaultStart,
            int defaultEnd,
            CompletableFuture<Suggestions> future) {
    }

    static JsonObject complete(String rawText, int requestedCursor, boolean forceAllPlayers) {
        String text = rawText != null ? rawText : "";
        int cursor = Math.clamp(requestedCursor, 0, text.length());

        JsonObject empty = new JsonObject();
        empty.addProperty("ok", true);
        empty.addProperty("isCommand", text.startsWith("/"));
        empty.addProperty("usage", "");
        empty.addProperty("usageError", false);
        empty.add("items", new JsonArray());

        PendingCompletion pending = runOnClientThread(
                () -> prepareCompletionOnMain(text, cursor, forceAllPlayers),
                null,
                350);
        if (pending == null || pending.future() == null) {
            return empty;
        }

        try {
            Suggestions suggestions = pending.future().get(220, TimeUnit.MILLISECONDS);
            List<MobileInputLogic.SuggestionEntry> rawItems = new ArrayList<>();
            if (suggestions != null && !suggestions.isEmpty()) {
                for (Suggestion s : suggestions.getList()) {
                    Message tipMsg = s.getTooltip();
                    String tip = tipMsg != null ? ComponentUtils.fromMessage(tipMsg).getString() : "";
                    rawItems.add(new MobileInputLogic.SuggestionEntry(
                            s.getText(),
                            tip,
                            s.getRange().getStart(),
                            s.getRange().getEnd()));
                }
            }
            List<MobileInputLogic.SuggestionEntry> sorted =
                    MobileInputLogic.sortAndDedupeSuggestions(rawItems, pending.token(), MAX_SUGGESTIONS);

            JsonObject out = new JsonObject();
            out.addProperty("ok", true);
            out.addProperty("isCommand", pending.isCommand());
            out.addProperty("usage", pending.usage() != null ? pending.usage() : "");
            out.addProperty("usageError", pending.usageError());
            JsonArray arr = new JsonArray();
            for (MobileInputLogic.SuggestionEntry entry : sorted) {
                JsonObject item = new JsonObject();
                item.addProperty("text", entry.text());
                if (entry.tooltip() != null && !entry.tooltip().isEmpty()) {
                    item.addProperty("tooltip", entry.tooltip());
                }
                item.addProperty("start", entry.start());
                item.addProperty("end", entry.end());
                arr.add(item);
            }
            out.add("items", arr);
            return out;
        } catch (Exception e) {
            return empty;
        }
    }

    private static PendingCompletion prepareCompletionOnMain(String text, int cursor, boolean forceAllPlayers) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.connection == null) {
            return null;
        }
        ClientPacketListener connection = mc.player.connection;
        SuggestionContext provider = connection.getSuggestionsProvider();
        String upto = text.substring(0, cursor);

        if (text.startsWith("/")) {
            StringReader reader = new StringReader(text);
            reader.skip();
            SuggestionBox box = connection.commandSuggestions();
            SuggestionBox.Result parseRes = box.parse(reader, provider);
            ParseResults<SuggestionContext> brigadierParse = parseRes.parseResults();

            String usage = "";
            boolean usageError = false;
            Map<CommandNode<SuggestionContext>, CommandSyntaxException> exceptions = brigadierParse.getExceptions();
            if (exceptions != null && !exceptions.isEmpty()) {
                CommandSyntaxException ex = exceptions.values().iterator().next();
                usage = ComponentUtils.fromMessage(ex.getRawMessage()).getString();
                usageError = true;
            } else {
                usage = buildCommandUsageHint(brigadierParse);
            }

            int wordStart = Math.max(1, MobileInputLogic.findChatWordStart(upto, false));
            String token = upto.substring(wordStart);
            CompletableFuture<Suggestions> future = parseRes.computeSuggestions(cursor);
            return new PendingCompletion(true, token, usage, usageError, wordStart, cursor, future);
        }

        // Normal chat message: online players & server custom chat completions
        int wordStart = MobileInputLogic.findChatWordStart(upto, true);
        String token = upto.substring(wordStart);
        boolean hasAtTrigger = wordStart > 0 && upto.charAt(wordStart - 1) == '@';
        if (token.isEmpty() && !hasAtTrigger && !forceAllPlayers) {
            return null;
        }
        Collection<String> candidates = provider.customTabSuggestions();
        String tokenLower = token.toLowerCase(Locale.ROOT);
        List<Suggestion> matched = new ArrayList<>();
        var range = com.mojang.brigadier.context.StringRange.between(wordStart, cursor);
        for (String cand : candidates) {
            if (cand != null && !cand.isBlank()
                    && MobileInputLogic.matchesMinecraftSubStr(tokenLower, cand.toLowerCase(Locale.ROOT))) {
                matched.add(new Suggestion(range, cand));
            }
        }
        Suggestions sugs = Suggestions.create(upto, matched);
        return new PendingCompletion(
                false,
                token,
                "",
                false,
                wordStart,
                cursor,
                CompletableFuture.completedFuture(sugs));
    }

    private static String buildCommandUsageHint(ParseResults<SuggestionContext> parse) {
        try {
            var ctx = parse.getContext();
            var nodes = ctx.getNodes();
            if (nodes == null || nodes.isEmpty()) {
                return "";
            }
            CommandNode<SuggestionContext> lastNode = nodes.getLast().getNode();
            if (lastNode.getChildren().isEmpty()) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            int count = 0;
            for (CommandNode<SuggestionContext> child : lastNode.getChildren()) {
                if (count > 0) {
                    sb.append(" | ");
                }
                sb.append(child.getUsageText());
                count++;
                if (count >= 5) {
                    if (lastNode.getChildren().size() > 5) {
                        sb.append(" ...");
                    }
                    break;
                }
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static Screen unwrapScreen(Screen screen) {
        if (screen instanceof KeyboardOverlayScreen && KB_OVERLAY_BG_FIELD != null) {
            try {
                Object bg = KB_OVERLAY_BG_FIELD.get(screen);
                if (bg instanceof Screen s) {
                    return s;
                }
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return screen;
    }

    private static void applyToEditBox(Screen ownerScreen, EditBox box, String text) {
        if (ownerScreen != null && ownerScreen.getFocused() != box && !(ownerScreen instanceof ChatScreen)) {
            ownerScreen.setFocused(box);
        }
        if (!box.isFocused()) {
            box.setFocused(true);
        }
        box.setCanChangeValue(true);
        box.setValue(text);
        int end = box.getValue() != null ? box.getValue().length() : 0;
        box.setCursorPosition(end);
        box.setHighlightPos(end);
        if (ownerScreen instanceof CreativeModeInventoryScreen
                && ownerScreen instanceof dev.isxander.controlify.mixins.feature.screenop.impl.container.CreativeModeInventoryScreenMixin creative
                && creative.controlify$getSearchBox() == box) {
            creative.controlify$refreshSearchResults();
        }
        if (MalilibBridge.isMalilibScreen(ownerScreen)) {
            for (MalilibBridge.TextTarget t : MalilibBridge.collectTextTargets(ownerScreen)) {
                if (t.editBox() == box) {
                    MalilibBridge.focusTextTarget(ownerScreen, t);
                    MalilibBridge.notifyExternalEdit(t);
                    break;
                }
            }
        }
    }

    private static EditBox resolvePrimaryEditBox(Screen screen) {
        if (screen.getFocused() instanceof EditBox focused && focused.isVisible() && focused.active) {
            return focused;
        }
        List<EditBox> all = collectEditBoxes(screen);
        for (EditBox eb : all) {
            if (eb.isFocused() && eb.isVisible() && eb.active) {
                return eb;
            }
        }
        for (EditBox eb : all) {
            if (eb.isVisible() && eb.active) {
                return eb;
            }
        }
        // Check reflected search field on Server Waypoint WaypointManagerScreen if wrapped in custom container
        if (hasServerWaypoint() && "_959.server_waypoint.common.client.gui.screens.WaypointManagerScreen".equals(screen.getClass().getName())) {
            EditBox swSearch = reflectFirstEditBoxField(screen);
            if (swSearch != null && swSearch.isVisible() && swSearch.active) {
                return swSearch;
            }
        }
        // Check MaLiLib GuiBase text fields / search bars (Litematica, Syncmatica, MiniHUD, Tweakeroo)
        if (MalilibBridge.isMalilibScreen(screen)) {
            MalilibBridge.TextTarget mt = MalilibBridge.findPrimaryTextTarget(screen);
            if (mt != null && mt.editBox() != null) {
                return mt.editBox();
            }
        }
        return null;
    }

    private static List<EditBox> collectEditBoxes(Screen screen) {
        List<EditBox> boxes = new ArrayList<>();
        Set<GuiEventListener> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<GuiEventListener> queue = new ArrayDeque<>(screen.children());
        while (!queue.isEmpty()) {
            GuiEventListener elem = queue.removeFirst();
            if (!seen.add(elem)) {
                continue;
            }
            if (elem instanceof EditBox eb) {
                boxes.add(eb);
            }
            if (elem instanceof ContainerEventHandler container) {
                queue.addAll(container.children());
            }
        }
        return boxes;
    }

    private static EditBox reflectFirstEditBoxField(Object holder) {
        if (holder == null) {
            return null;
        }
        for (Class<?> c = holder.getClass(); c != null && c != Screen.class && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                try {
                    f.setAccessible(true);
                    Object v = f.get(holder);
                    if (v instanceof EditBox eb) {
                        return eb;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    private static boolean isWaypointAddOrEditScreen(Screen screen) {
        if (screen == null) {
            return false;
        }
        String clsName = screen.getClass().getName();
        return "_959.server_waypoint.common.client.gui.screens.WaypointAddScreen".equals(clsName)
                || "_959.server_waypoint.common.client.gui.screens.WaypointEditScreen".equals(clsName)
                || "xaero.common.gui.GuiAddWaypoint".equals(clsName);
    }

    private static void clickWaypointConfirmButton(Screen screen) {
        if (screen == null) {
            return;
        }
        String clsName = screen.getClass().getName();
        try {
            if (hasServerWaypoint()
                    && ("_959.server_waypoint.common.client.gui.screens.WaypointAddScreen".equals(clsName)
                            || "_959.server_waypoint.common.client.gui.screens.WaypointEditScreen".equals(clsName))) {
                if ("_959.server_waypoint.common.client.gui.screens.WaypointAddScreen".equals(clsName)) {
                    recordServerWaypointSubmissionIfApplicable(screen);
                }
                Method m = screen.getClass().getSuperclass().getDeclaredMethod("primaryButton");
                m.setAccessible(true);
                Object btn = m.invoke(screen);
                if (btn instanceof AbstractButton ab && ab.isVisible() && ab.isActive()) {
                    ab.onPress(new MouseButtonInfo(1, 0));
                }
                return;
            }
            if (hasXaeroMinimap() && "xaero.common.gui.GuiAddWaypoint".equals(clsName)) {
                Field f = screen.getClass().getDeclaredField("confirmButton");
                f.setAccessible(true);
                Object btn = f.get(screen);
                if (btn instanceof AbstractButton ab && ab.isVisible() && ab.isActive()) {
                    ab.onPress(new MouseButtonInfo(1, 0));
                }
            }
        } catch (Throwable e) {
            ControllerQolEntrypoint.LOGGER.warn("Failed to invoke waypoint confirm button on {}", clsName, e);
        }
    }

    private static void recordServerWaypointSubmissionIfApplicable(Screen addScreen) {
        try {
            EditBox nameBox = resolvePrimaryEditBox(addScreen);
            String wpName = nameBox != null && nameBox.getValue() != null ? nameBox.getValue().trim() : "";
            if (wpName.isEmpty()) {
                return;
            }
            Method destMethod = addScreen.getClass().getDeclaredMethod("destination");
            destMethod.setAccessible(true);
            Object selObj = destMethod.invoke(addScreen);
            if (selObj instanceof _959.server_waypoint.common.client.ClientWaypointSelection sel) {
                String listId = (sel.listIdentifier() == null || sel.listIdentifier().isBlank())
                        ? XaeroWaypointFocusTracker.DEFAULT_SET_ID
                        : sel.listIdentifier().trim();
                String targetSet = sel.source() == _959.server_waypoint.common.client.ClientWaypointSource.SHARED
                        ? _959.server_waypoint.common.util.XaeroMinimapHelper.getSyncedWaypointSetName(listId)
                        : listId;
                XaeroWaypointFocusTracker.recordAddedWaypoint(targetSet, wpName);
                if (hasXaeroMinimap()) {
                    XaeroMinimapSetActivator.activateSetIfPresent(sel.dimensionName(), targetSet);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static String describeScreenTarget(Screen screen) {
        String cls = screen.getClass().getName();
        if (cls.endsWith("WaypointAddScreen") || cls.endsWith("GuiAddWaypoint")) {
            return "新建路径点名称";
        }
        if (cls.endsWith("WaypointEditScreen")) {
            return "编辑路径点名称";
        }
        if (cls.endsWith("WaypointManagerScreen") || cls.endsWith("GuiWaypoints")) {
            return "路径点搜索过滤";
        }
        if (cls.startsWith("com.tom.storagemod.screen.")) {
            return "Tom 存储终端搜索";
        }
        if (cls.startsWith("fi.dy.masa.litematica.gui.")) {
            return "Litematica 投影输入/搜索";
        }
        if (cls.startsWith("ch.endte.syncmatica.")) {
            return "Syncmatica 共享投影搜索";
        }
        if (cls.startsWith("fi.dy.masa.minihud.gui.")) {
            return "MiniHUD 设置/刷怪球输入";
        }
        if (cls.startsWith("fi.dy.masa.tweakeroo.gui.")) {
            return "Tweakeroo 设置搜索";
        }
        if (screen instanceof AnvilScreen) {
            return "铁砧物品改名";
        }
        if (screen instanceof CreativeModeInventoryScreen) {
            return "创造物品栏搜索";
        }
        String title = screen.getTitle() != null ? screen.getTitle().getString() : "";
        if (!title.isBlank()) {
            return title + " 输入框";
        }
        return "当前界面输入框";
    }

    private static EditBox getChatEditBox(ChatScreen chatScreen) {
        if (CHAT_INPUT_FIELD != null) {
            try {
                Object v = CHAT_INPUT_FIELD.get(chatScreen);
                if (v instanceof EditBox eb) {
                    return eb;
                }
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return resolvePrimaryEditBox(chatScreen);
    }

    private static EditBox[] getSignLines(AbstractSignEditScreen signScreen) {
        if (SIGN_LINES_FIELD == null) {
            return null;
        }
        try {
            Object arr = SIGN_LINES_FIELD.get(signScreen);
            if (arr instanceof EditBox[] boxes) {
                return boxes;
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return null;
    }

    private static int findFocusedSignLine(AbstractSignEditScreen signScreen, EditBox[] lines) {
        for (int i = 0; i < lines.length; i++) {
            if (lines[i] != null && (signScreen.getFocused() == lines[i] || lines[i].isFocused())) {
                return i;
            }
        }
        return 0;
    }

    private static int parseSignIndex(String targetId) {
        try {
            return Integer.parseInt(targetId.substring("sign:".length()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static void invokeSignDone(AbstractSignEditScreen signScreen) {
        if (SIGN_ON_DONE_METHOD != null) {
            try {
                SIGN_ON_DONE_METHOD.invoke(signScreen);
                return;
            } catch (ReflectiveOperationException ignored) {
            }
        }
        signScreen.onClose();
    }

    private static JsonArray collectOnlinePlayerNames(Minecraft mc) {
        JsonArray arr = new JsonArray();
        if (mc.player == null || mc.player.connection == null) {
            return arr;
        }
        try {
            List<String> names = new ArrayList<>(mc.player.connection.getSuggestionsProvider().onlinePlayerNames());
            names.sort(String.CASE_INSENSITIVE_ORDER);
            for (String n : names) {
                if (n != null && !n.isBlank()) {
                    arr.add(n);
                }
            }
        } catch (Throwable ignored) {
        }
        return arr;
    }

    @SuppressWarnings("unchecked")
    private static JsonArray collectRecentChatMessages(Minecraft mc) {
        JsonArray out = new JsonArray();
        if (mc.gui == null || mc.gui.hud == null || CHAT_ALL_MESSAGES_FIELD == null) {
            return out;
        }
        try {
            ChatComponent chat = mc.gui.hud.getChat();
            List<GuiMessage> all = (List<GuiMessage>) CHAT_ALL_MESSAGES_FIELD.get(chat);
            if (all == null || all.isEmpty()) {
                return out;
            }
            int limit = Math.min(MAX_CHAT_SNAPSHOT, all.size());
            // allMessages stores newest at index 0; emit oldest -> newest for natural bottom-anchored chat log
            for (int i = limit - 1; i >= 0; i--) {
                GuiMessage msg = all.get(i);
                if (msg == null || msg.content() == null) {
                    continue;
                }
                out.add(serializeStyledComponent(msg.content()));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static JsonArray serializeStyledComponent(Component component) {
        JsonArray spans = new JsonArray();
        component.visitWithoutResult((style, text) -> {
            if (text != null && !text.isEmpty()) {
                JsonObject span = new JsonObject();
                span.addProperty("t", text);
                TextColor tc = style.getColor();
                if (tc != null) {
                    span.addProperty("c", String.format(Locale.ROOT, "#%06X", tc.getValue() & 0xFFFFFF));
                }
                if (style.isBold()) {
                    span.addProperty("b", true);
                }
                spans.add(span);
            }
            return Optional.empty();
        }, Style.EMPTY);
        return spans;
    }
}
