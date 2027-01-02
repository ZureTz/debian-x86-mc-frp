package com.mapsyncer.util;

public class PropertiesCacheIO {
    public record TimestampHashEntry(long timestampSeconds, String hash) {}

    public static TimestampHashEntry parseTimestampHash(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        String[] parts = raw.split(":");
        if (parts.length == 2) {
            try {
                return new TimestampHashEntry(Long.parseLong(parts[0]), parts[1]);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
