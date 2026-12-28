package net.zuretz.easyauthtrusted;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure-Java IPv4/IPv6 CIDR matcher that strictly rejects loopback and wildcard addresses
 * so FRP loopback traffic (127.0.0.1 / ::1) can never bypass authentication.
 */
public final class CidrMatcher {
    private static final class CidrRule {
        final byte[] network;
        final int prefixBits;
        final String raw;

        CidrRule(byte[] network, int prefixBits, String raw) {
            this.network = network;
            this.prefixBits = prefixBits;
            this.raw = raw;
        }

        boolean matches(byte[] addrBytes) {
            if (addrBytes.length != network.length) {
                return false;
            }
            int fullBytes = prefixBits / 8;
            int remBits = prefixBits % 8;
            for (int i = 0; i < fullBytes; i++) {
                if (addrBytes[i] != network[i]) {
                    return false;
                }
            }
            if (remBits > 0) {
                int mask = (0xFF << (8 - remBits)) & 0xFF;
                return (addrBytes[fullBytes] & mask) == (network[fullBytes] & mask);
            }
            return true;
        }
    }

    private final List<CidrRule> rules;

    private CidrMatcher(List<CidrRule> rules) {
        this.rules = Collections.unmodifiableList(rules);
    }

    public static CidrMatcher parse(List<String> cidrs, List<String> warningsOut) {
        List<CidrRule> parsed = new ArrayList<>();
        for (String entry : cidrs) {
            if (entry == null) {
                continue;
            }
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int slash = trimmed.indexOf('/');
            String ipPart = slash >= 0 ? trimmed.substring(0, slash).trim() : trimmed;
            byte[] bytes = parseLiteralAddress(ipPart);
            if (bytes == null) {
                if (warningsOut != null) {
                    warningsOut.add("Ignoring invalid CIDR address: " + trimmed);
                }
                continue;
            }
            int maxBits = bytes.length * 8;
            int prefixBits = maxBits;
            if (slash >= 0) {
                try {
                    prefixBits = Integer.parseInt(trimmed.substring(slash + 1).trim());
                } catch (NumberFormatException e) {
                    if (warningsOut != null) {
                        warningsOut.add("Ignoring invalid CIDR prefix: " + trimmed);
                    }
                    continue;
                }
            }
            if (prefixBits < 0 || prefixBits > maxBits) {
                if (warningsOut != null) {
                    warningsOut.add("Ignoring out-of-range CIDR prefix: " + trimmed);
                }
                continue;
            }
            if (isLoopbackOrUnspecified(bytes)) {
                if (warningsOut != null) {
                    warningsOut.add("Refusing loopback/unspecified CIDR for FRP safety: " + trimmed);
                }
                continue;
            }
            parsed.add(new CidrRule(bytes, prefixBits, trimmed));
        }
        return new CidrMatcher(parsed);
    }

    public int ruleCount() {
        return rules.size();
    }

    public List<String> describeRules() {
        List<String> out = new ArrayList<>(rules.size());
        for (CidrRule r : rules) {
            out.add(r.raw);
        }
        return out;
    }

    public boolean matchesIp(String ipLiteral) {
        byte[] addr = parseLiteralAddress(ipLiteral);
        if (addr == null || isLoopbackOrUnspecified(addr)) {
            return false;
        }
        for (CidrRule rule : rules) {
            if (rule.matches(addr)) {
                return true;
            }
        }
        return false;
    }

    static byte[] parseLiteralAddress(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty() || "<unknown>".equals(s)) {
            return null;
        }
        if (s.startsWith("/")) {
            s = s.substring(1);
        }
        if (s.startsWith("[")) {
            int close = s.indexOf(']');
            if (close < 0) {
                return null;
            }
            s = s.substring(1, close);
        } else {
            // Strip IPv4 :port suffix if present (single colon)
            int firstColon = s.indexOf(':');
            if (firstColon >= 0 && firstColon == s.lastIndexOf(':')) {
                s = s.substring(0, firstColon);
            }
        }
        int zone = s.indexOf('%');
        if (zone >= 0) {
            s = s.substring(0, zone);
        }
        if (s.isEmpty()) {
            return null;
        }
        // Strictly allow only IP literal characters so InetAddress.getByName never performs DNS lookup.
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F')
                    || c == '.' || c == ':';
            if (!ok) {
                return null;
            }
        }
        try {
            byte[] bytes = InetAddress.getByName(s).getAddress();
            return unwrapIpv4Mapped(bytes);
        } catch (UnknownHostException e) {
            return null;
        }
    }

    private static byte[] unwrapIpv4Mapped(byte[] bytes) {
        if (bytes.length == 16) {
            boolean mapped = true;
            for (int i = 0; i < 10; i++) {
                if (bytes[i] != 0) {
                    mapped = false;
                    break;
                }
            }
            if (mapped && bytes[10] == (byte) 0xFF && bytes[11] == (byte) 0xFF) {
                return new byte[]{bytes[12], bytes[13], bytes[14], bytes[15]};
            }
        }
        return bytes;
    }

    private static boolean isLoopbackOrUnspecified(byte[] bytes) {
        if (bytes.length == 4) {
            // 127.0.0.0/8 or 0.0.0.0
            if ((bytes[0] & 0xFF) == 127) {
                return true;
            }
            return bytes[0] == 0 && bytes[1] == 0 && bytes[2] == 0 && bytes[3] == 0;
        }
        if (bytes.length == 16) {
            boolean allZeroPrefix = true;
            for (int i = 0; i < 15; i++) {
                if (bytes[i] != 0) {
                    allZeroPrefix = false;
                    break;
                }
            }
            // :: (0) or ::1 (1)
            return allZeroPrefix && (bytes[15] == 0 || bytes[15] == 1);
        }
        return true;
    }
}
