package net.zuretz.mapsyncerfix;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Persists MapSyncer's daily SCHEDULED incremental scan completion timestamp on disk
 * so neither daytime server restarts nor post-scan idle handler stops (when 0 players are online
 * at 05:30) trick {@code IncrementalUpdateHandlerLogic} into re-running the 400+ region .mca scan
 * and bumping {@code GenerationCache.getLastGenerationTime()} when players log in.
 */
public final class ScheduledUpdateStateHelper {
    public static final String MARKER_FILE_NAME = "last_scheduled_update.txt";
    public static final String MCA_CACHE_FILE_NAME = "mca_timestamps.cache";
    public static final String GEN_CACHE_FILE_NAME = "generation_cache.properties";

    private static final Logger LOGGER = LoggerFactory.getLogger("mapsyncer-sync-fix");

    private ScheduledUpdateStateHelper() {}

    public static LocalDateTime tryRestoreTodayScheduledUpdate(
            Path cacheDir,
            LocalDateTime now,
            int scheduledHour,
            int scheduledMinute,
            ZoneId zoneId
    ) {
        if (cacheDir == null || now == null) {
            return null;
        }
        int hour = Math.max(0, Math.min(23, scheduledHour));
        int minute = Math.max(0, Math.min(59, scheduledMinute));
        LocalDate today = now.toLocalDate();
        LocalDateTime scheduledToday = today.atTime(hour, minute);
        if (now.isBefore(scheduledToday)) {
            return null;
        }

        // 1. Check explicit marker written by previous scheduled scan
        Path marker = cacheDir.resolve(MARKER_FILE_NAME);
        if (Files.isRegularFile(marker)) {
            try {
                String raw = Files.readString(marker, StandardCharsets.UTF_8).trim();
                if (!raw.isEmpty()) {
                    LocalDateTime parsed = LocalDateTime.parse(raw);
                    if (parsed.toLocalDate().equals(today) && !parsed.isBefore(scheduledToday)) {
                        if (LOGGER != null) {
                            LOGGER.info("[MapSyncerSyncFix] Restored today's scheduled scan state ({}) from {}",
                                    parsed, marker);
                        }
                        return parsed;
                    }
                }
            } catch (Exception e) {
                if (LOGGER != null) {
                    LOGGER.warn("[MapSyncerSyncFix] Failed to parse {}: {}", marker, e.getMessage());
                }
            }
        }

        // 2. Bootstrap from existing cache file modification time if today's scan already ran
        LocalDateTime newestCacheMtime = null;
        for (String name : new String[]{MCA_CACHE_FILE_NAME, GEN_CACHE_FILE_NAME}) {
            Path candidate = cacheDir.resolve(name);
            if (Files.isRegularFile(candidate)) {
                try {
                    FileTime ft = Files.getLastModifiedTime(candidate);
                    LocalDateTime mtime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ft.toMillis()), zoneId);
                    if (newestCacheMtime == null || mtime.isAfter(newestCacheMtime)) {
                        newestCacheMtime = mtime;
                    }
                } catch (IOException ignored) {
                }
            }
        }

        if (newestCacheMtime != null
                && newestCacheMtime.toLocalDate().equals(today)
                && !newestCacheMtime.isBefore(scheduledToday)) {
            persistLastScheduledUpdate(cacheDir, newestCacheMtime);
            if (LOGGER != null) {
                LOGGER.info("[MapSyncerSyncFix] Bootstrapped today's scheduled scan state ({}) from cache mtime",
                        newestCacheMtime);
            }
            return newestCacheMtime;
        }

        return null;
    }

    public static void persistLastScheduledUpdate(Path cacheDir, LocalDateTime timestamp) {
        if (cacheDir == null || timestamp == null) {
            return;
        }
        try {
            Files.createDirectories(cacheDir);
            Path marker = cacheDir.resolve(MARKER_FILE_NAME);
            Path tmp = cacheDir.resolve(MARKER_FILE_NAME + ".tmp");
            Files.writeString(tmp, timestamp.toString() + "\n", StandardCharsets.UTF_8);
            Files.move(tmp, marker, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            if (LOGGER != null) {
                LOGGER.warn("[MapSyncerSyncFix] Failed to persist {}: {}", MARKER_FILE_NAME, e.getMessage());
            }
        }
    }
}
