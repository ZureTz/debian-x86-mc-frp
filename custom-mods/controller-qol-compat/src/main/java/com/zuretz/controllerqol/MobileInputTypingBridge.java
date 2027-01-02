package com.zuretz.controllerqol;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.lang.reflect.Method;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Optional zero-dependency reflection bridge to {@code chat_typing_indicator}
 * ({@code net.zuretz.chattyping.client.ChatTypingClientBridge}) so typing on the LAN Mobile Web Input
 * broadcasts {@code "<Player> 正在输入..."} in-game and displays active typers on the phone UI.
 */
final class MobileInputTypingBridge {
    private static final String MOD_ID = "chat_typing_indicator";
    private static final String BRIDGE_CLASS = "net.zuretz.chattyping.client.ChatTypingClientBridge";

    private static volatile boolean resolved;
    private static volatile Method notifyEditMethod;
    private static volatile Method notifyClearedMethod;
    private static volatile Method getOtherNamesMethod;

    private MobileInputTypingBridge() {
    }

    static void onPhoneChatSync(String text) {
        ensureResolved();
        Method m = notifyEditMethod;
        if (m != null) {
            try {
                m.invoke(null, text != null ? text : "");
            } catch (Throwable ignored) {
            }
        }
    }

    static void onPhoneChatCleared() {
        ensureResolved();
        Method m = notifyClearedMethod;
        if (m != null) {
            try {
                m.invoke(null);
            } catch (Throwable ignored) {
            }
        }
    }

    static void attachTypingPlayers(JsonObject stateObj) {
        if (stateObj == null) {
            return;
        }
        ensureResolved();
        Method m = getOtherNamesMethod;
        if (m == null) {
            return;
        }
        try {
            Object raw = m.invoke(null);
            if (raw instanceof List<?> list && !list.isEmpty()) {
                JsonArray arr = new JsonArray();
                for (Object item : list) {
                    if (item instanceof String s && !s.isBlank()) {
                        arr.add(s);
                    }
                }
                stateObj.add("typingPlayers", arr);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void ensureResolved() {
        if (resolved) {
            return;
        }
        resolved = true;
        try {
            if (!FabricLoader.getInstance().isModLoaded(MOD_ID)) {
                return;
            }
            Class<?> cls = Class.forName(BRIDGE_CLASS);
            notifyEditMethod = cls.getMethod("notifyExternalChatEdit", String.class);
            notifyClearedMethod = cls.getMethod("notifyExternalChatCleared");
            getOtherNamesMethod = cls.getMethod("getOtherTypingPlainNames");
        } catch (Throwable ignored) {
            notifyEditMethod = null;
            notifyClearedMethod = null;
            getOtherNamesMethod = null;
        }
    }
}
