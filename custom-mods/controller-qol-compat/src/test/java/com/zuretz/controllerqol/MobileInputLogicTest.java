package com.zuretz.controllerqol;

import java.net.InetAddress;
import java.util.List;

public final class MobileInputLogicTest {
    public static void main(String[] args) throws Exception {
        testPrivateSubnetAllowlist();
        testConstantTimePinCheck();
        testPortPinValidationAndPairingUrl();
        testChatWordBoundaries();
        testMinecraftSubstringAndSorting();
        testApplySuggestionSmartSpacing();
        testScreenshotFilenameSecurityAndQueryParams();
        System.out.println("MobileInputLogicTest: ALL PASSED!");
    }

    private static void testPrivateSubnetAllowlist() throws Exception {
        // Allowed IPv4: loopback, RFC1918 (10/8, 172.16/12, 192.168/16), link-local (169.254/16), CGNAT/Tailscale (100.64/10)
        for (String okIp : List.of(
                "127.0.0.1",
                "127.255.0.2",
                "10.0.0.1",
                "10.255.255.254",
                "172.16.0.1",
                "172.31.255.254",
                "192.168.0.1",
                "192.168.31.105",
                "169.254.10.20",
                "100.64.0.1",
                "100.100.100.100",
                "100.127.255.254",
                "::1",
                "fe80::1",
                "fd7a:115c:a1e0::1234",
                "fc00::abcd",
                "::ffff:192.168.1.50",
                "::ffff:100.88.1.2")) {
            InetAddress addr = InetAddress.getByName(okIp);
            assertTrue(MobileInputLogic.isAllowedPrivateAddress(addr), "Expected allowed private IP: " + okIp);
        }

        // Blocked public internet & out-of-range subnet boundaries
        for (String blockedIp : List.of(
                "8.8.8.8",
                "1.1.1.1",
                "203.0.113.42",
                "172.15.255.255",
                "172.32.0.1",
                "192.169.1.1",
                "100.63.255.255",
                "100.128.0.1",
                "169.253.1.1",
                "2001:4860:4860::8888",
                "2606:4700:4700::1111")) {
            InetAddress addr = InetAddress.getByName(blockedIp);
            assertTrue(!MobileInputLogic.isAllowedPrivateAddress(addr), "Expected blocked public IP: " + blockedIp);
        }
        // Raw IPv4-mapped IPv6 public address ::ffff:8.8.8.8
        byte[] mappedPublic = new byte[]{0, 0, 0, 0, 0, 0, 0, 0, 0, 0, (byte) 0xFF, (byte) 0xFF, 8, 8, 8, 8};
        assertTrue(!MobileInputLogic.isAllowedPrivateAddressBytes(mappedPublic), "Expected ::ffff:8.8.8.8 blocked");
        assertTrue(!MobileInputLogic.isAllowedPrivateAddress(null), "Expected null InetAddress blocked");
    }

    private static void testConstantTimePinCheck() {
        assertTrue(MobileInputLogic.constantTimePinEquals("4829", "4829"), "Exact PIN match");
        assertTrue(MobileInputLogic.constantTimePinEquals("4829", " 4829\n"), "Trimmed PIN match");
        assertTrue(!MobileInputLogic.constantTimePinEquals("4829", "4828"), "Wrong PIN rejected");
        assertTrue(!MobileInputLogic.constantTimePinEquals("4829", ""), "Empty provided PIN rejected");
        assertTrue(!MobileInputLogic.constantTimePinEquals("", ""), "Empty expected PIN rejected");
        assertTrue(!MobileInputLogic.constantTimePinEquals(null, "1234"), "Null expected PIN rejected");
    }

    private static void testPortPinValidationAndPairingUrl() {
        assertTrue(!MobileInputLogic.isValidPort(80), "Privileged port <1024 rejected");
        assertTrue(!MobileInputLogic.isValidPort(1023), "1023 rejected");
        assertTrue(MobileInputLogic.isValidPort(1024), "1024 accepted");
        assertTrue(MobileInputLogic.isValidPort(25580), "Default 25580 accepted");
        assertTrue(MobileInputLogic.isValidPort(65535), "65535 accepted");
        assertTrue(!MobileInputLogic.isValidPort(65536), "65536 rejected");

        assertTrue(!MobileInputLogic.isValidPin(null), "Null PIN rejected");
        assertTrue(!MobileInputLogic.isValidPin("123"), "<4 chars rejected");
        assertTrue(MobileInputLogic.isValidPin("9514"), "4-digit PIN accepted");
        assertTrue(MobileInputLogic.isValidPin("MyPin_2026!"), "Printable ASCII PIN accepted");
        assertTrue(!MobileInputLogic.isValidPin("bad pin"), "Whitespace in PIN rejected");
        assertTrue(!MobileInputLogic.isValidPin("12345678901234567"), ">16 chars rejected");

        assertEquals(
                "http://192.168.1.20:25580/?k=A%2BB%261",
                MobileInputLogic.buildPairingUrl("192.168.1.20", 25580, "A+B&1"),
                "URL-encoded special characters in PIN");
    }

    private static void testChatWordBoundaries() {
        assertEquals(0, MobileInputLogic.findChatWordStart("", true), "Empty string");
        assertEquals(1, MobileInputLogic.findChatWordStart("@Al", true), "Leading @ stripped in chat");
        assertEquals(0, MobileInputLogic.findChatWordStart("@Al", false), "Leading @ preserved in command");
        assertEquals(7, MobileInputLogic.findChatWordStart("hello @Al", true), "Mid-sentence @player");
        assertEquals(6, MobileInputLogic.findChatWordStart("/give ", false), "After trailing space");
        assertEquals(6, MobileInputLogic.findChatWordStart("/give St", false), "Second argument word start");
    }

    private static void testMinecraftSubstringAndSorting() {
        assertTrue(MobileInputLogic.matchesMinecraftSubStr("dia", "minecraft:diamond_sword"), "Namespace separator");
        assertTrue(MobileInputLogic.matchesMinecraftSubStr("sword", "minecraft:diamond_sword"), "Underscore separator");
        assertTrue(!MobileInputLogic.matchesMinecraftSubStr("iam", "minecraft:diamond_sword"), "Mid-segment non-match");

        List<MobileInputLogic.SuggestionEntry> raw = List.of(
                new MobileInputLogic.SuggestionEntry("minecraft:acacia_planks", "", 10, 13),
                new MobileInputLogic.SuggestionEntry("minecraft:diamond_pickaxe", "Pickaxe", 10, 13),
                new MobileInputLogic.SuggestionEntry("diamond_custom", "", 10, 13),
                new MobileInputLogic.SuggestionEntry("minecraft:diamond_pickaxe", "Duplicate", 10, 13),
                new MobileInputLogic.SuggestionEntry("some_mod:raw_diamond", "", 10, 13));

        List<MobileInputLogic.SuggestionEntry> sorted = MobileInputLogic.sortAndDedupeSuggestions(raw, "dia", 10);
        assertEquals(4, sorted.size(), "Deduplicated count");
        assertEquals("diamond_custom", sorted.get(0).text(), "Tier 1 direct prefix first");
        assertEquals("minecraft:diamond_pickaxe", sorted.get(1).text(), "Tier 2 minecraft: prefix second");
        assertEquals("minecraft:acacia_planks", sorted.get(2).text(), "Tier 3 preserves remaining Brigadier order");
        assertEquals("some_mod:raw_diamond", sorted.get(3).text(), "Tier 3 last");
    }

    private static void testApplySuggestionSmartSpacing() {
        // 1. Tap command name -> appends smart space
        var r1 = MobileInputLogic.applySuggestion("/gamem", 1, 6, "gamemode", true);
        assertEquals("/gamemode ", r1.text(), "Smart space appended after command");
        assertEquals(10, r1.cursor(), "Cursor placed after smart space");

        // 2. Tab cycle (appendSmartSpace = false) -> no space appended so consecutive Tabs work
        var r2 = MobileInputLogic.applySuggestion("/gamem", 1, 6, "gamemode", false);
        assertEquals("/gamemode", r2.text(), "Tab cycle does not append space");
        assertEquals(9, r2.cursor(), "Cursor at token end");

        // 3. Namespace or selector prefix -> never appends trailing space even on tap
        var r3 = MobileInputLogic.applySuggestion("/give @a min", 9, 12, "minecraft:", true);
        assertEquals("/give @a minecraft:", r3.text(), "No space after colon");
        assertEquals(19, r3.cursor(), "Cursor right after colon");

        var r4 = MobileInputLogic.applySuggestion("/tp @a[", 4, 7, "@a[", true);
        assertEquals("/tp @a[", r4.text(), "No space after [");

        // 4. Replacing mid-command token when space already follows -> does not double-space
        var r5 = MobileInputLogic.applySuggestion("/gamemode sur PlayerA", 10, 13, "survival", true);
        assertEquals("/gamemode survival PlayerA", r5.text(), "No double space when space already follows");
        assertEquals(19, r5.cursor(), "Cursor steps past existing space");
    }

    private static void testScreenshotFilenameSecurityAndQueryParams() {
        assertTrue(MobileInputLogic.isSafeScreenshotFilename("2027-01-02_18.55.12.png"), "Standard MC screenshot name");
        assertTrue(MobileInputLogic.isSafeScreenshotFilename("2027-01-02_18.55.12_2.png"), "Collision suffix name");
        assertTrue(!MobileInputLogic.isSafeScreenshotFilename(null), "Null rejected");
        assertTrue(!MobileInputLogic.isSafeScreenshotFilename(""), "Empty rejected");
        assertTrue(!MobileInputLogic.isSafeScreenshotFilename(".hidden.png"), "Hidden dotfile rejected");
        assertTrue(!MobileInputLogic.isSafeScreenshotFilename("../options.txt"), "Parent traversal rejected");
        assertTrue(!MobileInputLogic.isSafeScreenshotFilename("..%2f2027.png"), "URL-encoded traversal rejected");
        assertTrue(!MobileInputLogic.isSafeScreenshotFilename("sub/2027.png"), "Slash rejected");
        assertTrue(!MobileInputLogic.isSafeScreenshotFilename("sub\\2027.png"), "Backslash rejected");
        assertTrue(!MobileInputLogic.isSafeScreenshotFilename("2027..png"), "Double dot rejected");
        assertTrue(!MobileInputLogic.isSafeScreenshotFilename("2027.jpg"), "Non-PNG rejected");

        var ts = java.time.LocalDateTime.of(2027, 1, 2, 18, 55, 12);
        assertEquals("2027-01-02_18.55.12.png",
                MobileInputLogic.generateScreenshotFilename(ts, n -> false),
                "First screenshot name");
        assertEquals("2027-01-02_18.55.12_2.png",
                MobileInputLogic.generateScreenshotFilename(ts, "2027-01-02_18.55.12.png"::equals),
                "Same-second collision increments to _2");

        String q = "name=2027-01-02_18.55.12.png&k=A%2BB%261&dl=1";
        assertEquals("2027-01-02_18.55.12.png", MobileInputLogic.extractQueryParam(q, "name"), "Query param name");
        assertEquals("A+B&1", MobileInputLogic.extractQueryParam(q, "k"), "Query param URL-decoded PIN");
        assertEquals("1", MobileInputLogic.extractQueryParam(q, "dl"), "Query param dl");
        assertEquals(null, MobileInputLogic.extractQueryParam(q, "missing"), "Missing query param null");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Assertion failed: " + msg);
        }
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(msg + " — expected <" + expected + "> but got <" + actual + ">");
        }
    }
}
