package net.zuretz.chattyping;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Pure-Java state machine, privacy filter, server TTL session tracker, and display formatter
 * for the multiplayer Chat Typing Indicator.
 */
public final class ChatTypingLogic {
    public static final long CLIENT_KEYSTROKE_IDLE_MS = 5_000L;
    public static final long CLIENT_HEARTBEAT_INTERVAL_MS = 2_000L;
    public static final long SERVER_ENTRY_TTL_MS = 6_500L;
    public static final int MAX_BROADCAST_TYPERS = 16;
    public static final int MAX_SPANS_PER_NAME = 32;
    public static final int MAX_NAME_CHARS = 48;

    private ChatTypingLogic() {
    }

    public record StyledSpan(String text, int rgbColor, boolean bold) {
        public StyledSpan {
            text = text == null ? "" : text;
        }
    }

    public record TypingPlayerEntry(UUID uuid, String plainName, List<StyledSpan> spans) {
        public TypingPlayerEntry {
            Objects.requireNonNull(uuid, "uuid");
            plainName = sanitizeName(plainName);
            spans = (spans == null || spans.isEmpty())
                    ? List.of(new StyledSpan(plainName, -1, false))
                    : List.copyOf(spans);
        }
    }

    public static String sanitizeName(String raw) {
        if (raw == null) {
            return "Player";
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return "Player";
        }
        return s.length() > MAX_NAME_CHARS ? s.substring(0, MAX_NAME_CHARS) : s;
    }

    /**
     * Privacy rule: returns {@code true} ONLY when text is non-blank and does NOT start with {@code '/'}
     * (after optional leading whitespace), ensuring commands like {@code /login}, {@code /register},
     * {@code /msg}, {@code /tp} NEVER trigger a public typing indicator.
     */
    public static boolean isPublicChatDraft(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        int len = text.length();
        int firstNonWs = -1;
        for (int i = 0; i < len; i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                firstNonWs = i;
                break;
            }
        }
        if (firstNonWs < 0) {
            return false;
        }
        return text.charAt(firstNonWs) != '/';
    }

    public static String animatedDots(long nowMs) {
        int step = (int) ((Math.max(0L, nowMs) / 350L) % 3L);
        return switch (step) {
            case 0 -> ".";
            case 1 -> "..";
            default -> "...";
        };
    }

    public static String formatPlainSummary(List<String> names, long nowMs) {
        if (names == null || names.isEmpty()) {
            return "";
        }
        String dots = animatedDots(nowMs);
        int n = names.size();
        if (n == 1) {
            return names.get(0) + " 正在输入" + dots;
        }
        if (n == 2) {
            return names.get(0) + "、" + names.get(1) + " 正在输入" + dots;
        }
        return names.get(0) + "、" + names.get(1) + " 等 " + n + " 人正在输入" + dots;
    }

    /**
     * Client-side outbound packet gate: tracks local chat edits + external phone input edits,
     * emits {@code Boolean.TRUE} on start & periodic heartbeats, {@code Boolean.FALSE} immediately
     * when cleared / switched to command / closed / idle-expired, and {@code null} when no packet is needed.
     */
    public static final class ClientTypingEmitter {
        private String lastScreenText = "";
        private long lastScreenEditMs = -1L;
        private long lastExternalEditMs = -1L;
        private boolean externalActive = false;

        private boolean reportedTyping = false;
        private long lastSentTrueMs = -1L;

        public void onExternalEdit(String text, long nowMs) {
            if (isPublicChatDraft(text)) {
                externalActive = true;
                lastExternalEditMs = nowMs;
            } else {
                externalActive = false;
                lastExternalEditMs = -1L;
            }
        }

        public void onExternalCleared() {
            externalActive = false;
            lastExternalEditMs = -1L;
        }

        /**
         * Evaluates current tick and returns {@code Boolean.TRUE}, {@code Boolean.FALSE}, or {@code null} (no packet).
         */
        public Boolean updateTick(boolean chatScreenOpen, String currentScreenText, long nowMs) {
            boolean screenTyping = false;
            if (chatScreenOpen) {
                String safe = currentScreenText != null ? currentScreenText : "";
                if (!isPublicChatDraft(safe)) {
                    lastScreenText = safe;
                    lastScreenEditMs = -1L;
                } else {
                    if (!safe.equals(lastScreenText)) {
                        lastScreenText = safe;
                        lastScreenEditMs = nowMs;
                    }
                    if (lastScreenEditMs >= 0L && (nowMs - lastScreenEditMs) <= CLIENT_KEYSTROKE_IDLE_MS) {
                        screenTyping = true;
                    }
                }
            } else {
                lastScreenText = "";
                lastScreenEditMs = -1L;
            }

            if (externalActive && (lastExternalEditMs < 0L || (nowMs - lastExternalEditMs) > CLIENT_KEYSTROKE_IDLE_MS)) {
                externalActive = false;
                lastExternalEditMs = -1L;
            }

            boolean desired = screenTyping || externalActive;
            if (desired) {
                if (!reportedTyping || (nowMs - lastSentTrueMs) >= CLIENT_HEARTBEAT_INTERVAL_MS) {
                    reportedTyping = true;
                    lastSentTrueMs = nowMs;
                    return Boolean.TRUE;
                }
                return null;
            }
            if (reportedTyping) {
                reportedTyping = false;
                lastSentTrueMs = -1L;
                return Boolean.FALSE;
            }
            return null;
        }

        public void reset() {
            lastScreenText = "";
            lastScreenEditMs = -1L;
            lastExternalEditMs = -1L;
            externalActive = false;
            reportedTyping = false;
            lastSentTrueMs = -1L;
        }
    }

    /**
     * Server-side active-typer registry with insertion-order preservation (oldest typing first),
     * TTL auto-expiry, and diff detection so network broadcasts only happen when the visible list changes.
     */
    public static final class ServerTypingTracker {
        private static final class ActiveSlot {
            TypingPlayerEntry entry;
            long expiresAtMs;

            ActiveSlot(TypingPlayerEntry entry, long expiresAtMs) {
                this.entry = entry;
                this.expiresAtMs = expiresAtMs;
            }
        }

        private final Map<UUID, ActiveSlot> active = new LinkedHashMap<>();

        /**
         * Updates typing state for a player. Returns {@code true} if the broadcast snapshot changed.
         */
        public synchronized boolean updatePlayer(TypingPlayerEntry entry, boolean isTyping, long nowMs) {
            if (entry == null) {
                return false;
            }
            if (!isTyping) {
                return active.remove(entry.uuid()) != null;
            }
            long expires = nowMs + SERVER_ENTRY_TTL_MS;
            ActiveSlot existing = active.get(entry.uuid());
            if (existing != null) {
                boolean entryChanged = !existing.entry.equals(entry);
                existing.entry = entry;
                existing.expiresAtMs = expires;
                return entryChanged;
            }
            if (active.size() >= MAX_BROADCAST_TYPERS) {
                return false;
            }
            active.put(entry.uuid(), new ActiveSlot(entry, expires));
            return true;
        }

        public synchronized boolean removePlayer(UUID uuid) {
            if (uuid == null) {
                return false;
            }
            return active.remove(uuid) != null;
        }

        public synchronized boolean pruneExpired(long nowMs) {
            if (active.isEmpty()) {
                return false;
            }
            return active.values().removeIf(slot -> nowMs >= slot.expiresAtMs);
        }

        public synchronized boolean isEmpty() {
            return active.isEmpty();
        }

        public synchronized List<TypingPlayerEntry> snapshot() {
            if (active.isEmpty()) {
                return List.of();
            }
            List<TypingPlayerEntry> list = new ArrayList<>(active.size());
            for (ActiveSlot slot : active.values()) {
                list.add(slot.entry);
            }
            return List.copyOf(list);
        }

        public synchronized void clear() {
            active.clear();
        }
    }
}
