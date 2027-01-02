package com.zuretz.controllerqol;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Pure, deterministic security, IP filtering, and Minecraft Tab-completion sorting/application helpers
 * for the local Mobile Web Input bridge. Contains zero hardcoded IPs, usernames, or machine identifiers.
 */
public final class MobileInputLogic {
    private MobileInputLogic() {
    }

    public record SuggestionEntry(String text, String tooltip, int start, int end) {
    }

    public record AppliedSuggestion(String text, int cursor) {
    }

    public record DisplayAddresses(String lanIpv4, String overlayIpv4) {
        public String primaryHost() {
            if (lanIpv4 != null && !lanIpv4.isBlank()) {
                return lanIpv4;
            }
            if (overlayIpv4 != null && !overlayIpv4.isBlank()) {
                return overlayIpv4;
            }
            return "127.0.0.1";
        }
    }

    /**
     * Strictly allows ONLY loopback, RFC 1918 private LAN, link-local, IPv6 ULA, and CGNAT/Tailscale (100.64.0.0/10).
     * Blocks all public internet addresses.
     */
    public static boolean isAllowedPrivateAddress(InetAddress address) {
        if (address == null) {
            return false;
        }
        return isAllowedPrivateAddressBytes(address.getAddress());
    }

    public static boolean isAllowedPrivateAddressBytes(byte[] raw) {
        if (raw == null) {
            return false;
        }
        if (raw.length == 4) {
            int b0 = raw[0] & 0xFF;
            int b1 = raw[1] & 0xFF;
            // 127.0.0.0/8 (Loopback)
            if (b0 == 127) {
                return true;
            }
            // 10.0.0.0/8 (RFC 1918)
            if (b0 == 10) {
                return true;
            }
            // 172.16.0.0/12 (RFC 1918: 172.16.x.x .. 172.31.x.x)
            if (b0 == 172 && b1 >= 16 && b1 <= 31) {
                return true;
            }
            // 192.168.0.0/16 (RFC 1918)
            if (b0 == 192 && b1 == 168) {
                return true;
            }
            // 169.254.0.0/16 (Link-local)
            if (b0 == 169 && b1 == 254) {
                return true;
            }
            // 100.64.0.0/10 (RFC 6598 CGNAT / Tailscale / ZeroTier: 100.64.x.x .. 100.127.x.x)
            if (b0 == 100 && b1 >= 64 && b1 <= 127) {
                return true;
            }
            return false;
        }
        if (raw.length == 16) {
            // IPv6 loopback ::1
            boolean allZeroPrefix = true;
            for (int i = 0; i < 15; i++) {
                if (raw[i] != 0) {
                    allZeroPrefix = false;
                    break;
                }
            }
            if (allZeroPrefix && raw[15] == 1) {
                return true;
            }
            // IPv4-mapped IPv6 ::ffff:a.b.c.d
            boolean v4Mapped = true;
            for (int i = 0; i < 10; i++) {
                if (raw[i] != 0) {
                    v4Mapped = false;
                    break;
                }
            }
            if (v4Mapped && (raw[10] & 0xFF) == 0xFF && (raw[11] & 0xFF) == 0xFF) {
                return isAllowedPrivateAddressBytes(new byte[]{raw[12], raw[13], raw[14], raw[15]});
            }
            int b0 = raw[0] & 0xFF;
            int b1 = raw[1] & 0xFF;
            // IPv6 Link-local fe80::/10
            if (b0 == 0xFE && (b1 & 0xC0) == 0x80) {
                return true;
            }
            // IPv6 Unique Local Address fc00::/7 (includes fc00:: and Tailscale fd7a:115c:a1e0::)
            if ((b0 & 0xFE) == 0xFC) {
                return true;
            }
            return false;
        }
        return false;
    }

    public static boolean constantTimePinEquals(String expectedPin, String providedPin) {
        if (expectedPin == null || expectedPin.isEmpty() || providedPin == null) {
            return false;
        }
        byte[] a = expectedPin.getBytes(StandardCharsets.UTF_8);
        byte[] b = providedPin.trim().getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(a, b);
    }

    public static boolean isValidPort(int port) {
        return port >= 1024 && port <= 65535;
    }

    public static boolean isValidPin(String pin) {
        if (pin == null) {
            return false;
        }
        String trimmed = pin.trim();
        if (trimmed.length() < 4 || trimmed.length() > 16) {
            return false;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c <= 0x20 || c >= 0x7F) {
                return false;
            }
        }
        return true;
    }

    public static String buildPairingUrl(String host, int port, String pin) {
        String safeHost = (host != null && !host.isBlank()) ? host.trim() : "127.0.0.1";
        String encodedPin = (pin != null && !pin.isEmpty())
                ? URLEncoder.encode(pin.trim(), StandardCharsets.UTF_8)
                : "";
        return "http://" + safeHost + ":" + port + "/?k=" + encodedPin;
    }

    /**
     * Dynamically inspects active network interfaces on the current machine to display local LAN & overlay IPs.
     */
    public static DisplayAddresses discoverDisplayAddresses() {
        String best192 = null;
        String bestOtherLan = null;
        String bestOverlay = null;
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            if (ifaces == null) {
                return new DisplayAddresses(null, null);
            }
            for (NetworkInterface nif : Collections.list(ifaces)) {
                if (!nif.isUp() || nif.isLoopback()) {
                    continue;
                }
                String ifName = nif.getName() != null ? nif.getName().toLowerCase(Locale.ROOT) : "";
                if (ifName.startsWith("docker") || ifName.startsWith("br-") || ifName.startsWith("veth") || ifName.startsWith("virbr")) {
                    continue;
                }
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (!(addr instanceof Inet4Address) || addr.isLoopbackAddress()) {
                        continue;
                    }
                    byte[] b = addr.getAddress();
                    int b0 = b[0] & 0xFF;
                    int b1 = b[1] & 0xFF;
                    String host = addr.getHostAddress();
                    if (b0 == 192 && b1 == 168) {
                        if (best192 == null) {
                            best192 = host;
                        }
                    } else if (b0 == 10 || (b0 == 172 && b1 >= 16 && b1 <= 31)) {
                        if (bestOtherLan == null) {
                            bestOtherLan = host;
                        }
                    } else if (b0 == 100 && b1 >= 64 && b1 <= 127) {
                        if (bestOverlay == null) {
                            bestOverlay = host;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        String lan = best192 != null ? best192 : bestOtherLan;
        return new DisplayAddresses(lan, bestOverlay);
    }

    /**
     * Finds the start index of the current word right before cursor.
     * In normal chat, if the current word starts with '@' (e.g. "hello @Tr"), returns the index after '@'
     * so player names complete cleanly right after '@'.
     */
    public static int findChatWordStart(String uptoCursor, boolean stripLeadingAt) {
        if (uptoCursor == null || uptoCursor.isEmpty()) {
            return 0;
        }
        int lastSpace = 0;
        for (int i = 0; i < uptoCursor.length(); i++) {
            if (Character.isWhitespace(uptoCursor.charAt(i))) {
                lastSpace = i + 1;
            }
        }
        if (stripLeadingAt && lastSpace < uptoCursor.length() && uptoCursor.charAt(lastSpace) == '@') {
            return lastSpace + 1;
        }
        return lastSpace;
    }

    /**
     * Matches Minecraft's SuggestionContext.matchesSubStr: prefix match at start OR after '_', '/', ':'.
     */
    public static boolean matchesMinecraftSubStr(String inputLower, String candidateLower) {
        if (inputLower == null || inputLower.isEmpty()) {
            return true;
        }
        if (candidateLower == null || candidateLower.isEmpty()) {
            return false;
        }
        int idx = 0;
        while (!candidateLower.startsWith(inputLower, idx)) {
            int nextSep = -1;
            for (int i = idx; i < candidateLower.length(); i++) {
                char c = candidateLower.charAt(i);
                if (c == '_' || c == '/' || c == ':' || c == '.') {
                    nextSep = i;
                    break;
                }
            }
            if (nextSep < 0) {
                return false;
            }
            idx = nextSep + 1;
        }
        return true;
    }

    /**
     * Sorts suggestions like vanilla CommandSuggestions:
     * 1) Direct case-insensitive prefix match
     * 2) "minecraft:" + prefix match (so typing "dia" ranks "minecraft:diamond" at the top)
     * 3) Remaining Brigadier / substring matches in original order
     */
    public static List<SuggestionEntry> sortAndDedupeSuggestions(
            List<SuggestionEntry> raw, String currentToken, int maxResults) {
        if (raw == null || raw.isEmpty() || maxResults <= 0) {
            return List.of();
        }
        String tokenLower = currentToken == null ? "" : currentToken.toLowerCase(Locale.ROOT);
        String mcPrefixed = "minecraft:" + tokenLower;

        List<SuggestionEntry> tier1 = new ArrayList<>();
        List<SuggestionEntry> tier2 = new ArrayList<>();
        List<SuggestionEntry> tier3 = new ArrayList<>();

        for (SuggestionEntry item : raw) {
            if (item == null || item.text() == null || item.text().isEmpty()) {
                continue;
            }
            String candLower = item.text().toLowerCase(Locale.ROOT);
            if (!tokenLower.isEmpty() && candLower.startsWith(tokenLower)) {
                tier1.add(item);
            } else if (!tokenLower.isEmpty() && candLower.startsWith(mcPrefixed)) {
                tier2.add(item);
            } else {
                tier3.add(item);
            }
        }

        Map<String, SuggestionEntry> deduped = new LinkedHashMap<>();
        for (List<SuggestionEntry> tier : List.of(tier1, tier2, tier3)) {
            for (SuggestionEntry item : tier) {
                deduped.putIfAbsent(item.text(), item);
                if (deduped.size() >= maxResults) {
                    return List.copyOf(deduped.values());
                }
            }
        }
        return List.copyOf(deduped.values());
    }

    /**
     * Applies a completion replacement at [start, end) and optionally appends a space when tapping a complete token.
     */
    public static AppliedSuggestion applySuggestion(
            String original,
            int start,
            int end,
            String suggestionText,
            boolean appendSmartSpace) {
        String safeOrig = original != null ? original : "";
        String safeSug = suggestionText != null ? suggestionText : "";
        int s = Math.clamp(start, 0, safeOrig.length());
        int e = Math.clamp(end, s, safeOrig.length());

        String before = safeOrig.substring(0, s);
        String after = safeOrig.substring(e);

        if (appendSmartSpace && shouldAppendTrailingSpace(safeSug)) {
            if (after.startsWith(" ")) {
                return new AppliedSuggestion(before + safeSug + after, s + safeSug.length() + 1);
            }
            return new AppliedSuggestion(before + safeSug + " " + after, s + safeSug.length() + 1);
        }
        return new AppliedSuggestion(before + safeSug + after, s + safeSug.length());
    }

    private static boolean shouldAppendTrailingSpace(String suggestionText) {
        if (suggestionText == null || suggestionText.isEmpty()) {
            return false;
        }
        char last = suggestionText.charAt(suggestionText.length() - 1);
        return last != ' '
                && last != ':'
                && last != '['
                && last != '{'
                && last != '='
                && last != '/'
                && last != '@'
                && last != '~'
                && last != '^';
    }

    private static final DateTimeFormatter SCREENSHOT_TS_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss", Locale.ROOT);

    /**
     * Strictly validates a screenshot filename inside {@code screenshots/}:
     * allows only non-hidden {@code .png} basenames with ASCII letters, digits, {@code .}, {@code _}, {@code -},
     * rejecting {@code ..}, path separators, whitespace, and control chars.
     */
    public static boolean isSafeScreenshotFilename(String name) {
        if (name == null) {
            return false;
        }
        String s = name.trim();
        if (s.length() < 5 || s.length() > 120) {
            return false;
        }
        if (s.charAt(0) == '.' || s.contains("..")) {
            return false;
        }
        if (!s.toLowerCase(Locale.ROOT).endsWith(".png")) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '.'
                    || c == '_'
                    || c == '-';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /**
     * Generates a vanilla-compatible {@code yyyy-MM-dd_HH.mm.ss.png} screenshot filename,
     * appending {@code _2}, {@code _3}, ... on same-second collisions.
     */
    public static String generateScreenshotFilename(LocalDateTime timestamp, Predicate<String> existsCheck) {
        LocalDateTime ts = timestamp != null ? timestamp : LocalDateTime.now();
        String base = SCREENSHOT_TS_FORMAT.format(ts);
        int suffix = 1;
        while (true) {
            String candidate = (suffix == 1) ? (base + ".png") : (base + "_" + suffix + ".png");
            if (existsCheck == null || !existsCheck.test(candidate)) {
                return candidate;
            }
            suffix++;
        }
    }

    /**
     * Extracts and URL-decodes a single query parameter value from a raw URI query string.
     */
    public static String extractQueryParam(String rawQuery, String key) {
        if (rawQuery == null || rawQuery.isEmpty() || key == null || key.isEmpty()) {
            return null;
        }
        int start = 0;
        int len = rawQuery.length();
        while (start < len) {
            int amp = rawQuery.indexOf('&', start);
            int end = (amp < 0) ? len : amp;
            int eq = rawQuery.indexOf('=', start);
            if (eq > start && eq < end) {
                String k = URLDecoder.decode(rawQuery.substring(start, eq), StandardCharsets.UTF_8);
                if (key.equals(k)) {
                    return URLDecoder.decode(rawQuery.substring(eq + 1, end), StandardCharsets.UTF_8);
                }
            }
            start = end + 1;
        }
        return null;
    }

    @SuppressWarnings("unused")
    static boolean isIpv6Address(InetAddress addr) {
        return addr instanceof Inet6Address;
    }
}
