package net.zuretz.mapsyncerfix;

import com.mapsyncer.client.ClientSyncSession;
import com.mapsyncer.client.ClientTimestampCache;
import com.mapsyncer.client.XaeroMapIntegrator;
import com.mapsyncer.util.HashUtils;
import com.mapsyncer.util.PropertiesCacheIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Client-side helpers fixing MapSyncer 1.0.6's join cache lookup, AutoModpack #amp2=... IP handling,
 * non-destructive cache recovery/seeding, and existing region .zip hash matching.
 */
public final class ClientSyncFixHelper {
    public static final String SYNC_CACHE_FILE = "sync_timestamps.cache";
    public static final String LAST_FULL_SYNC_FILE = "mapsyncer_last_sync.properties";
    public static final String KEY_LAST_SERVER_GEN = "lastCompletedServerGenSeconds";
    public static final String SERVER_NAME_FILE = "mapsyncer_server_name.txt";

    private static final Pattern REGION_ZIP_NAME = Pattern.compile("^-?\\d+_-?\\d+\\.zip$");
    private static final Logger LOGGER = LoggerFactory.getLogger("mapsyncer-sync-fix");

    private static volatile long latestServerGenTimestamp = 0L;
    private static volatile Path lastMainThreadActiveDir = null;
    private static volatile Path lastMainThreadWorldMapDir = null;
    private static volatile String lastMainThreadCleanIp = null;
    private static volatile boolean customRelativePathBuilderRegistered = false;
    private static volatile BiFunction<Path, Path, String> relativePathBuilder =
            ClientSyncFixHelper::fallbackBuildRelativePath;

    private ClientSyncFixHelper() {}

    public static boolean hasCustomRelativePathBuilder() {
        return customRelativePathBuilderRegistered;
    }

    public static void registerRelativePathBuilder(BiFunction<Path, Path, String> builder) {
        if (builder != null) {
            relativePathBuilder = builder;
            customRelativePathBuilderRegistered = true;
        }
    }

    public static int backfillUncachedRegionZips(Path serverDir, ClientTimestampCache tsCache) {
        BiFunction<Path, Path, String> builder = relativePathBuilder;
        return backfillUncachedRegionZips(serverDir, tsCache, p -> builder.apply(p, serverDir));
    }

    public static String fallbackBuildRelativePath(Path file, Path baseDir) {
        String rel = baseDir.relativize(file).toString().replace("\\", "/");
        if (rel.endsWith(".zip")) {
            rel = rel.substring(0, rel.length() - 4);
        }
        String[] parts = rel.split("/");
        if (parts.length < 2) {
            return rel;
        }
        String xaeroDim = parts[0];
        String regionCoord = parts[parts.length - 1];
        for (int i = 1; i < parts.length - 2; i++) {
            if ("caves".equals(parts[i])) {
                try {
                    int layer = Integer.parseInt(parts[i + 1]);
                    return xaeroDim + "/caves/" + layer + "/" + regionCoord;
                } catch (NumberFormatException ignored) {
                    break;
                }
            }
        }
        return xaeroDim + "/" + regionCoord;
    }

    public record CacheInspection(boolean cacheExists, boolean needsResume, long lastSyncTimestampSeconds) {}

    /**
     * Strips URL-style fragments such as AutoModpack 5's {@code #amp2=<fingerprint>} invite suffix
     * from {@code ServerData.ip} before port/bracket sanitization.
     */
    public static String stripAddressFragment(String rawIp) {
        if (rawIp == null) {
            return "Empty Address";
        }
        int hashIdx = rawIp.indexOf('#');
        if (hashIdx < 0) {
            return rawIp;
        }
        return rawIp.substring(0, hashIdx).trim();
    }

    public static void onServerJoinCheck(long serverGenTimestamp) {
        latestServerGenTimestamp = Math.max(0L, serverGenTimestamp);
        captureMainThreadDirs();
    }

    public static long getLatestServerGenTimestamp() {
        return latestServerGenTimestamp;
    }

    public static void captureMainThreadDirs() {
        try {
            Path dir = XaeroMapIntegrator.getCurrentServerDirectory();
            String ip = XaeroMapIntegrator.getCurrentServerIP();
            if (dir != null) {
                lastMainThreadActiveDir = dir;
                lastMainThreadWorldMapDir = dir.getParent();
            }
            if (ip != null && !ip.isEmpty()) {
                lastMainThreadCleanIp = stripAddressFragment(ip);
            }
        } catch (Throwable t) {
            if (LOGGER != null) {
                LOGGER.warn("[MapSyncerSyncFix] Could not capture Xaero server directory on main thread: {}",
                        t.getMessage());
            }
        }
    }

    public static CacheInspection inspectEffectiveJoinCache() {
        Path activeDir = lastMainThreadActiveDir;
        if (activeDir == null) {
            try {
                activeDir = XaeroMapIntegrator.getCurrentServerDirectory();
            } catch (Throwable ignored) {
            }
        }
        Path worldMapDir = lastMainThreadWorldMapDir != null
                ? lastMainThreadWorldMapDir
                : (activeDir != null ? activeDir.getParent() : null);
        String cleanIp = lastMainThreadCleanIp;
        if (cleanIp == null || cleanIp.isEmpty()) {
            try {
                cleanIp = XaeroMapIntegrator.getCurrentServerIP();
            } catch (Throwable ignored) {
            }
        }
        String serverName = "";
        try {
            String sn = ClientSyncSession.get().getServerName();
            if (sn != null) {
                serverName = sn;
            }
        } catch (Throwable ignored) {
        }
        return inspectEffectiveJoinCacheForDirs(worldMapDir, activeDir, cleanIp, serverName);
    }

    public static CacheInspection inspectEffectiveJoinCacheForDirs(
            Path worldMapDir,
            Path activeDir,
            String cleanIp,
            String serverName
    ) {
        Path resolvedActive = resolveTargetDir(worldMapDir, activeDir, cleanIp);
        CacheInspection primary = inspectDirectoryCache(resolvedActive);

        // Also inspect any stranded Multiplayer_<ip>#amp2=... folders that handleSafeCacheReuse is about to merge
        boolean mergedExists = primary.cacheExists();
        boolean mergedNeedsResume = primary.needsResume();
        long mergedMaxTs = primary.lastSyncTimestampSeconds();

        if (worldMapDir != null && resolvedActive != null && Files.isDirectory(worldMapDir)) {
            for (Path ampDir : findStrandedFragmentDirs(worldMapDir, resolvedActive, cleanIp)) {
                CacheInspection amp = inspectDirectoryCache(ampDir);
                if (amp.cacheExists()) {
                    mergedExists = true;
                    // If primary already has a completed cache, keep primary's resume flag; otherwise honor amp's
                    if (!primary.cacheExists()) {
                        mergedNeedsResume = amp.needsResume();
                    } else if (primary.needsResume() && !amp.needsResume()
                            && amp.lastSyncTimestampSeconds() >= primary.lastSyncTimestampSeconds()) {
                        mergedNeedsResume = false;
                    }
                    mergedMaxTs = Math.max(mergedMaxTs, amp.lastSyncTimestampSeconds());
                }
            }
        }

        // If target has neither cache nor region zips yet, check matching serverName source directory
        if (!mergedExists
                && (resolvedActive == null || !hasAnyRegionZipFast(resolvedActive))
                && worldMapDir != null
                && serverName != null
                && !serverName.isEmpty()) {
            Path namedSource = findBestNamedServerSource(worldMapDir, resolvedActive, serverName);
            if (namedSource != null) {
                return inspectDirectoryCache(namedSource);
            }
        }

        return new CacheInspection(mergedExists, mergedNeedsResume, mergedMaxTs);
    }

    public static CacheInspection inspectDirectoryCache(Path serverDir) {
        if (serverDir == null || !Files.isDirectory(serverDir)) {
            return new CacheInspection(false, false, 0L);
        }
        boolean exists = false;
        boolean needsResume = false;
        long maxTs = 0L;

        Path syncCache = serverDir.resolve(SYNC_CACHE_FILE);
        if (Files.isRegularFile(syncCache)) {
            Properties props = new Properties();
            try (InputStream in = Files.newInputStream(syncCache)) {
                props.load(in);
                exists = true;
                String state = props.getProperty("_state", "");
                needsResume = "in_progress".equalsIgnoreCase(state.trim());
                for (String key : props.stringPropertyNames()) {
                    if (key.startsWith("_")) {
                        continue;
                    }
                    PropertiesCacheIO.TimestampHashEntry entry =
                            PropertiesCacheIO.parseTimestampHash(props.getProperty(key));
                    if (entry != null && entry.timestampSeconds() > maxTs) {
                        maxTs = entry.timestampSeconds();
                    }
                }
            } catch (IOException ignored) {
            }
        }

        Path lastSyncFile = serverDir.resolve(LAST_FULL_SYNC_FILE);
        if (Files.isRegularFile(lastSyncFile)) {
            Properties props = new Properties();
            try (InputStream in = Files.newInputStream(lastSyncFile)) {
                props.load(in);
                String val = props.getProperty(KEY_LAST_SERVER_GEN, "0").trim();
                long completedGen = Long.parseLong(val);
                if (completedGen > 0L) {
                    exists = true;
                    if (!needsResume) {
                        maxTs = Math.max(maxTs, completedGen);
                    }
                }
            } catch (Exception ignored) {
            }
        }

        return new CacheInspection(exists, needsResume, maxTs);
    }

    /**
     * Replaces MapSyncer's destructive {@code handleMultiEntryCacheReuse} (which moved Xaero's live folder
     * into {@code Multiplayer_<ip>#amp2=...} or across unrelated servers).
     */
    public static void handleSafeCacheReuse(Path worldMapDir, String currentIp, String serverName) {
        handleSafeCacheReuse(worldMapDir, lastMainThreadActiveDir, currentIp, serverName);
    }

    public static void handleSafeCacheReuse(Path worldMapDir, Path activeDirHint, String currentIp, String serverName) {
        if (worldMapDir == null || !Files.isDirectory(worldMapDir)) {
            return;
        }
        String cleanIp = stripAddressFragment(currentIp == null ? "" : currentIp);
        if (cleanIp.isEmpty() || "Empty Address".equals(cleanIp)) {
            return;
        }
        Path targetDir = resolveTargetDir(worldMapDir, activeDirHint, cleanIp);
        if (targetDir == null) {
            return;
        }

        // 1. Recover any stranded Multiplayer_<ip>#amp2=... ghost folders back into targetDir
        List<Path> strandedDirs = findStrandedFragmentDirs(worldMapDir, targetDir, cleanIp);
        for (Path ampDir : strandedDirs) {
            recoverStrandedFragmentDirectory(ampDir, targetDir);
        }

        // 2. Non-destructive copy-only cache seeding when switching IPs for the same named server
        if (serverName != null && !serverName.isEmpty()) {
            if (!hasAnyRegionZipFast(targetDir)) {
                Path sourceDir = findBestNamedServerSource(worldMapDir, targetDir, serverName);
                if (sourceDir != null) {
                    long copied = copyMissingMapAndCacheFiles(sourceDir, targetDir);
                    if (LOGGER != null && copied > 0L) {
                        LOGGER.info("[MapSyncerSyncFix] Seeded {} map/cache files from {} -> {} for serverName={}",
                                copied, sourceDir.getFileName(), targetDir.getFileName(), serverName);
                    }
                }
            }
            writeServerNameFile(targetDir, serverName);
        }
    }

    public static void recordCompletedFullSync(Path serverDir, long completedServerGenSeconds) {
        if (serverDir == null || completedServerGenSeconds <= 0L) {
            return;
        }
        try {
            Files.createDirectories(serverDir);
            Path file = serverDir.resolve(LAST_FULL_SYNC_FILE);
            long existing = 0L;
            if (Files.isRegularFile(file)) {
                Properties oldProps = new Properties();
                try (InputStream in = Files.newInputStream(file)) {
                    oldProps.load(in);
                    existing = Long.parseLong(oldProps.getProperty(KEY_LAST_SERVER_GEN, "0").trim());
                } catch (Exception ignored) {
                }
            }
            long updated = Math.max(existing, completedServerGenSeconds);
            Properties props = new Properties();
            props.setProperty(KEY_LAST_SERVER_GEN, Long.toString(updated));
            Path tmp = serverDir.resolve(LAST_FULL_SYNC_FILE + ".tmp");
            try (OutputStream out = Files.newOutputStream(tmp)) {
                props.store(out, "MapSyncer last completed full-sync server generation timestamp");
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            if (LOGGER != null) {
                LOGGER.warn("[MapSyncerSyncFix] Failed to write {}: {}", LAST_FULL_SYNC_FILE, e.getMessage());
            }
        }
    }

    /**
     * Fast O(1)-on-hit check run before {@code sendSyncRequest} short-circuits missing {@code sync_timestamps.cache}:
     * if {@code sync_timestamps.cache} is missing on disk, but the folder ALREADY contains region {@code .zip}
     * files, create a minimal {@code in_progress} cache file so MapSyncer dispatches to the background
     * {@code ForkJoinPool} hash scanner instead of sending {@code Map.of()} (which would re-download 60+ MB).
     */
    public static void ensureCacheInitializedIfRegionZipsExist(boolean syncAll, String dimensionId) {
        Path baseDir = ClientTimestampCache.getLastBaseDir();
        if (baseDir == null) {
            return;
        }
        ClientTimestampCache tsCache = ClientTimestampCache.getInstance(baseDir);
        if (tsCache == null || tsCache.cacheFileExists()) {
            return;
        }
        if (!hasAnyRegionZipFast(baseDir)) {
            return;
        }
        String dimToken = syncAll ? "all" : (dimensionId == null || dimensionId.isEmpty() ? "all" : dimensionId);
        String cmd = syncAll ? "/mapsyncer sync all" : ("/mapsyncer sync " + dimToken);
        tsCache.markSyncStart(Set.of(dimToken), cmd);
        if (LOGGER != null) {
            LOGGER.info("[MapSyncerSyncFix] Initialized sync_timestamps.cache for existing region zips in {}",
                    baseDir);
        }
    }

    /**
     * Runs on the background ForkJoinPool inside {@code ClientHashManager.computeMetaForSyncWorker}:
     * any region {@code .zip} file on disk not yet listed in {@code tsCache} is indexed with
     * {@code timestampSeconds = 0L} and its actual CRC32 hash so identical regions match on the server
     * (0 bytes transferred) while partial locally-explored regions (differing hash, 0L < serverTs)
     * are still upgraded by the server.
     */
    public static int backfillUncachedRegionZips(
            Path serverDir,
            ClientTimestampCache tsCache,
            Function<Path, String> relPathBuilder
    ) {
        if (serverDir == null || tsCache == null || relPathBuilder == null || !Files.isDirectory(serverDir)) {
            return 0;
        }
        Map<String, PropertiesCacheIO.TimestampHashEntry> existing = tsCache.getAll();
        Set<String> knownRelPaths = new HashSet<>();
        for (String key : existing.keySet()) {
            knownRelPaths.add(key);
            int colon = key.indexOf(':');
            if (colon >= 0 && colon + 1 < key.length()) {
                knownRelPaths.add(key.substring(colon + 1));
            }
        }

        List<Path> toBackfill = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(serverDir)) {
            walk.filter(Files::isRegularFile)
                    .filter(ClientSyncFixHelper::isRegionZipFile)
                    .forEach(p -> {
                        try {
                            String rel = relPathBuilder.apply(p);
                            if (rel != null && !rel.isEmpty() && !knownRelPaths.contains(rel)) {
                                toBackfill.add(p);
                            }
                        } catch (Exception ignored) {
                        }
                    });
        } catch (IOException e) {
            return 0;
        }

        if (toBackfill.isEmpty()) {
            return 0;
        }

        int added = 0;
        for (Path zip : toBackfill) {
            try {
                if (!HashUtils.isValidRegionZip(zip)) {
                    continue;
                }
                String hash = HashUtils.computeFileHash(zip);
                if (!HashUtils.isValidHash(hash)) {
                    continue;
                }
                String rel = relPathBuilder.apply(zip);
                if (rel != null && !rel.isEmpty()) {
                    tsCache.update(rel, 0L, hash);
                    added++;
                }
            } catch (Exception ignored) {
            }
        }

        if (added > 0 && LOGGER != null) {
            LOGGER.info("[MapSyncerSyncFix] Backfilled {} uncached region zip(s) in {} for CRC32 hash matching",
                    added, serverDir.getFileName());
        }
        return added;
    }

    public static boolean hasAnyRegionZipFast(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return false;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile).anyMatch(ClientSyncFixHelper::isRegionZipFile);
        } catch (IOException e) {
            return false;
        }
    }

    public static boolean isRegionZipFile(Path path) {
        if (path == null || path.getFileName() == null) {
            return false;
        }
        return REGION_ZIP_NAME.matcher(path.getFileName().toString()).matches();
    }

    private static Path resolveTargetDir(Path worldMapDir, Path activeDirHint, String cleanIp) {
        if (activeDirHint != null) {
            if (worldMapDir == null) {
                return activeDirHint;
            }
            Path normWorld = worldMapDir.toAbsolutePath().normalize();
            Path normActive = activeDirHint.toAbsolutePath().normalize();
            if (normActive.startsWith(normWorld)
                    && !normActive.equals(normWorld)
                    && !normActive.getFileName().toString().contains("#")) {
                return activeDirHint;
            }
        }
        if (worldMapDir != null && cleanIp != null && !cleanIp.isEmpty() && !"Empty Address".equals(cleanIp)) {
            return worldMapDir.resolve("Multiplayer_" + stripAddressFragment(cleanIp));
        }
        return activeDirHint;
    }

    private static List<Path> findStrandedFragmentDirs(Path worldMapDir, Path targetDir, String cleanIp) {
        List<Path> result = new ArrayList<>();
        if (worldMapDir == null || !Files.isDirectory(worldMapDir)) {
            return result;
        }
        String targetPrefix = targetDir != null && targetDir.getFileName() != null
                ? targetDir.getFileName().toString() + "#"
                : null;
        String ipPrefix = (cleanIp != null && !cleanIp.isEmpty())
                ? "Multiplayer_" + stripAddressFragment(cleanIp) + "#"
                : null;

        try (Stream<Path> list = Files.list(worldMapDir)) {
            list.filter(Files::isDirectory).forEach(p -> {
                String name = p.getFileName().toString();
                if ((targetPrefix != null && name.startsWith(targetPrefix))
                        || (ipPrefix != null && name.startsWith(ipPrefix))) {
                    result.add(p);
                }
            });
        } catch (IOException ignored) {
        }
        return result;
    }

    private static void recoverStrandedFragmentDirectory(Path ampDir, Path targetDir) {
        try {
            long copied = copyMissingMapAndCacheFiles(ampDir, targetDir);
            deleteDirectoryTree(ampDir);
            if (LOGGER != null) {
                LOGGER.info("[MapSyncerSyncFix] Recovered {} missing file(s) from stranded folder {} -> {} and cleaned ghost directory",
                        copied, ampDir.getFileName(), targetDir.getFileName());
            }
        } catch (IOException e) {
            if (LOGGER != null) {
                LOGGER.warn("[MapSyncerSyncFix] Could not finish cleaning stranded folder {}: {}",
                        ampDir.getFileName(), e.getMessage());
            }
        }
    }

    private static Path findBestNamedServerSource(Path worldMapDir, Path targetDir, String serverName) {
        if (worldMapDir == null || !Files.isDirectory(worldMapDir) || serverName == null || serverName.isEmpty()) {
            return null;
        }
        Path normTarget = targetDir != null ? targetDir.toAbsolutePath().normalize() : null;
        Path bestDir = null;
        long bestTs = -1L;
        long bestCount = -1L;

        try (Stream<Path> list = Files.list(worldMapDir)) {
            List<Path> candidates = list.filter(Files::isDirectory).toList();
            for (Path dir : candidates) {
                if (normTarget != null && dir.toAbsolutePath().normalize().equals(normTarget)) {
                    continue;
                }
                String name = dir.getFileName().toString();
                if (!name.startsWith("Multiplayer_") || name.contains("#")) {
                    continue;
                }
                Path idFile = dir.resolve(SERVER_NAME_FILE);
                if (!Files.isRegularFile(idFile)) {
                    continue;
                }
                String recorded = Files.readString(idFile, StandardCharsets.UTF_8).trim();
                if (!serverName.equals(recorded)) {
                    continue;
                }
                long zipCount = countRegionZips(dir);
                if (zipCount <= 0L) {
                    continue;
                }
                long ts = inspectDirectoryCache(dir).lastSyncTimestampSeconds();
                if (ts > bestTs || (ts == bestTs && zipCount > bestCount)) {
                    bestTs = ts;
                    bestCount = zipCount;
                    bestDir = dir;
                }
            }
        } catch (IOException ignored) {
        }
        return bestDir;
    }

    private static long countRegionZips(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return 0L;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile).filter(ClientSyncFixHelper::isRegionZipFile).count();
        } catch (IOException e) {
            return 0L;
        }
    }

    private static long copyMissingMapAndCacheFiles(Path sourceDir, Path targetDir) {
        long copied = 0L;
        try {
            Files.createDirectories(targetDir);
            try (Stream<Path> walk = Files.walk(sourceDir)) {
                List<Path> files = walk.filter(Files::isRegularFile).toList();
                for (Path srcFile : files) {
                    Path rel = sourceDir.relativize(srcFile);
                    String fileName = srcFile.getFileName().toString();
                    if (SYNC_CACHE_FILE.equals(fileName) || LAST_FULL_SYNC_FILE.equals(fileName)) {
                        continue;
                    }
                    if (!isRegionZipFile(srcFile)) {
                        continue;
                    }
                    Path dstFile = targetDir.resolve(rel);
                    if (!Files.exists(dstFile)) {
                        Files.createDirectories(dstFile.getParent());
                        Files.copy(srcFile, dstFile, StandardCopyOption.COPY_ATTRIBUTES);
                        copied++;
                    }
                }
            }

            // Merge sync_timestamps.cache if target doesn't have one (or target's is incomplete while source's is completed & newer)
            Path srcCache = sourceDir.resolve(SYNC_CACHE_FILE);
            Path dstCache = targetDir.resolve(SYNC_CACHE_FILE);
            if (Files.isRegularFile(srcCache)) {
                boolean shouldCopyCache = !Files.isRegularFile(dstCache);
                if (!shouldCopyCache) {
                    CacheInspection srcInfo = inspectDirectoryCache(sourceDir);
                    CacheInspection dstInfo = inspectDirectoryCache(targetDir);
                    if ((dstInfo.needsResume() && !srcInfo.needsResume()
                            && srcInfo.lastSyncTimestampSeconds() >= dstInfo.lastSyncTimestampSeconds())
                            || dstInfo.lastSyncTimestampSeconds() == 0L) {
                        shouldCopyCache = true;
                    }
                }
                if (shouldCopyCache) {
                    Files.copy(srcCache, dstCache, StandardCopyOption.REPLACE_EXISTING);
                    copied++;
                }
            }

            Path srcLastSync = sourceDir.resolve(LAST_FULL_SYNC_FILE);
            Path dstLastSync = targetDir.resolve(LAST_FULL_SYNC_FILE);
            if (Files.isRegularFile(srcLastSync) && !Files.isRegularFile(dstLastSync)) {
                Files.copy(srcLastSync, dstLastSync, StandardCopyOption.REPLACE_EXISTING);
                copied++;
            }
        } catch (IOException e) {
            if (LOGGER != null) {
                LOGGER.warn("[MapSyncerSyncFix] Error copying map/cache files {} -> {}: {}",
                        sourceDir, targetDir, e.getMessage());
            }
        }
        return copied;
    }

    private static void writeServerNameFile(Path targetDir, String serverName) {
        if (targetDir == null || serverName == null || serverName.isEmpty()) {
            return;
        }
        try {
            Files.createDirectories(targetDir);
            Files.writeString(targetDir.resolve(SERVER_NAME_FILE), serverName, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private static void deleteDirectoryTree(Path root) throws IOException {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> paths = walk.sorted(Comparator.reverseOrder()).toList();
            for (Path p : paths) {
                Files.deleteIfExists(p);
            }
        }
    }
}
