package net.zuretz.easyauthtrusted;

import java.util.ArrayList;
import java.util.List;

public final class CidrMatcherTest {
    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("FAIL: " + msg);
        }
    }

    private static void assertFalse(boolean cond, String msg) {
        if (cond) {
            throw new AssertionError("FAIL (expected false): " + msg);
        }
    }

    public static void main(String[] args) {
        List<String> warnings = new ArrayList<>();
        CidrMatcher matcher = CidrMatcher.parse(List.of(
                "100.64.0.0/10",
                "fd7a:115c:a1e0::/48",
                "192.168.32.0/24",
                "127.0.0.0/8",
                "::1/128"
        ), warnings);

        assertTrue(matcher.ruleCount() == 3, "Loopback CIDRs must be rejected, expected 3 rules got " + matcher.ruleCount());
        assertTrue(warnings.size() == 2, "Expected 2 loopback refusal warnings, got " + warnings);

        // Tailscale IPv4 CGNAT (100.64.0.0 - 100.127.255.255)
        assertTrue(matcher.matchesIp("100.64.0.1"), "Tailscale low edge");
        assertTrue(matcher.matchesIp("100.93.74.74"), "Tailscale debian-x86");
        assertTrue(matcher.matchesIp("100.127.255.254"), "Tailscale high edge");
        assertTrue(matcher.matchesIp("/100.93.74.74:54321"), "Tailscale with slash+port");
        assertTrue(matcher.matchesIp("::ffff:100.93.74.74"), "Tailscale IPv4-mapped IPv6");
        assertFalse(matcher.matchesIp("100.63.255.255"), "Below Tailscale CGNAT");
        assertFalse(matcher.matchesIp("100.128.0.1"), "Above Tailscale CGNAT");

        // Tailscale IPv6 (fd7a:115c:a1e0::/48)
        assertTrue(matcher.matchesIp("fd7a:115c:a1e0::d22a:4a4b"), "Tailscale IPv6");
        assertTrue(matcher.matchesIp("[fd7a:115c:a1e0::1]:25565"), "Tailscale IPv6 bracketed");
        assertFalse(matcher.matchesIp("fd7a:115c:a1e1::1"), "Outside Tailscale IPv6 /48");

        // Local LAN 192.168.32.0/24
        assertTrue(matcher.matchesIp("192.168.32.1"), "LAN gateway");
        assertTrue(matcher.matchesIp("192.168.32.2"), "LAN debian-x86");
        assertTrue(matcher.matchesIp("192.168.32.254"), "LAN high");
        assertTrue(matcher.matchesIp("::ffff:192.168.32.42"), "LAN IPv4-mapped IPv6");
        assertFalse(matcher.matchesIp("192.168.31.254"), "Other LAN subnet .31");
        assertFalse(matcher.matchesIp("192.168.33.1"), "Other LAN subnet .33");

        // FRP loopback & external IPs MUST NEVER match
        assertFalse(matcher.matchesIp("127.0.0.1"), "FRP loopback IPv4");
        assertFalse(matcher.matchesIp("127.0.0.2"), "Loopback 127/8");
        assertFalse(matcher.matchesIp("::1"), "Loopback IPv6");
        assertFalse(matcher.matchesIp("::ffff:127.0.0.1"), "Loopback IPv4-mapped IPv6");
        assertFalse(matcher.matchesIp("0.0.0.0"), "Unspecified IPv4");
        assertFalse(matcher.matchesIp("::"), "Unspecified IPv6");
        assertFalse(matcher.matchesIp("10.122.116.148"), "WAN WiFi interface subnet");
        assertFalse(matcher.matchesIp("8.8.8.8"), "Public IP");
        assertFalse(matcher.matchesIp("<unknown>"), "EasyAuth unknown sentinel");
        assertFalse(matcher.matchesIp(""), "Empty IP");
        assertFalse(matcher.matchesIp(null), "Null IP");
        assertFalse(matcher.matchesIp("localhost"), "Hostname must not DNS-resolve");

        // Even a misconfigured 0.0.0.0/0 rule must still reject 127.0.0.1
        CidrMatcher wide = CidrMatcher.parse(List.of("192.168.0.0/16"), null);
        assertFalse(wide.matchesIp("127.0.0.1"), "Loopback rejected always");

        // Exact Carpet fake player class matching only (never matches vanilla ServerPlayer)
        assertTrue(EasyAuthTrustedSubnetsMod.isCarpetFakePlayerClassName("carpet.patches.EntityPlayerMPFake"),
                "Exact Carpet EntityPlayerMPFake class must match");
        assertFalse(EasyAuthTrustedSubnetsMod.isCarpetFakePlayerClassName("net.minecraft.server.level.ServerPlayer"),
                "Real ServerPlayer must never match fake player check");
        assertFalse(EasyAuthTrustedSubnetsMod.isCarpetFakePlayerClassName(null),
                "Null class name must not match");

        System.out.println("ALL CidrMatcherTest ASSERTIONS PASSED!");
    }
}
