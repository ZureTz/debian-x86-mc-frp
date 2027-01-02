package com.mapsyncer.client;

import com.mapsyncer.util.PropertiesCacheIO;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class ClientTimestampCache {
    private static volatile ClientTimestampCache instance;
    private static volatile Path lastBaseDir;

    private final Path cacheFile;
    private final Map<String, PropertiesCacheIO.TimestampHashEntry> cache = new ConcurrentHashMap<>();

    private ClientTimestampCache(Path baseDir) {
        this.cacheFile = baseDir.resolve("sync_timestamps.cache");
    }

    public static Path getLastBaseDir() {
        return lastBaseDir;
    }

    public static synchronized ClientTimestampCache getInstance(Path baseDir) {
        if (baseDir == null) {
            return instance;
        }
        if (instance == null || lastBaseDir == null || !lastBaseDir.equals(baseDir)) {
            instance = new ClientTimestampCache(baseDir);
            lastBaseDir = baseDir;
        }
        return instance;
    }

    public static synchronized void resetInstance() {
        instance = null;
        lastBaseDir = null;
    }

    public boolean cacheFileExists() {
        return Files.exists(cacheFile);
    }

    public void markSyncStart(Set<String> dims, String command) {
        try {
            Files.createDirectories(cacheFile.getParent());
            Properties p = new Properties();
            p.setProperty("_state", "in_progress");
            p.setProperty("_dimensions", String.join(",", dims));
            p.setProperty("_command", command);
            try (OutputStream out = Files.newOutputStream(cacheFile)) {
                p.store(out, null);
            }
        } catch (IOException ignored) {
        }
    }

    public void update(String key, long timestampSeconds, String hash) {
        cache.put(key, new PropertiesCacheIO.TimestampHashEntry(timestampSeconds, hash));
    }

    public Map<String, PropertiesCacheIO.TimestampHashEntry> getAll() {
        return Collections.unmodifiableMap(cache);
    }
}
