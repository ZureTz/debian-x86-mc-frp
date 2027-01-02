package net.zuretz.mapsyncerfix;

import com.mapsyncer.client.ClientTimestampCache;
import com.mapsyncer.util.HashUtils;
import com.mapsyncer.util.PropertiesCacheIO;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class MapSyncerSyncFixTest {
    private static byte[] makeValidZipBytes(String payload) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry("region.xaero"));
            zos.write(payload.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return baos.toByteArray();
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Assertion failed: " + msg);
        }
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(msg + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }

    private static void deleteTree(Path root) throws IOException {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        testStripAutoModpackAddressFragment();
        testRecoverStrandedAmp2DirectoryAndJoinTimestamp();
        testNonDestructiveNamedServerCacheSeeding();
        testBackfillUncachedRegionZipsWithZeroTimestamp();
        testLastCompletedFullSyncTimestampWhenZeroRegionsTransferred();
        testScheduledUpdatePersistenceAndMtimeBootstrap();
        System.out.println("ALL MapSyncerSyncFixTest assertions passed!");
    }

    private static void testStripAutoModpackAddressFragment() {
        assertEquals(
                "198.51.100.10",
                ClientSyncFixHelper.stripAddressFragment("198.51.100.10#amp2=bf4b40c914f6ec0ccb347fec65c58ddf"),
                "Must strip #amp2=<fingerprint> suffix"
        );
        assertEquals(
                "mc.example.com:25565",
                ClientSyncFixHelper.stripAddressFragment("mc.example.com:25565#amp2=deadbeef"),
                "Must preserve host:port while stripping #amp2 fragment"
        );
        assertEquals(
                "192.168.32.2",
                ClientSyncFixHelper.stripAddressFragment("192.168.32.2"),
                "Must leave plain IP untouched"
        );
    }

    private static void testRecoverStrandedAmp2DirectoryAndJoinTimestamp() throws Exception {
        Path tmp = Files.createTempDirectory("msfix-amp2");
        try {
            Path activeDir = tmp.resolve("Multiplayer_198.51.100.10");
            Path strandedAmpDir = tmp.resolve("Multiplayer_198.51.100.10#amp2=bf4b40c9");
            Files.createDirectories(strandedAmpDir.resolve("null"));
            Files.write(strandedAmpDir.resolve("null/0_0.zip"), makeValidZipBytes("r0_0"));
            Files.write(strandedAmpDir.resolve("null/1_-1.zip"), makeValidZipBytes("r1_-1"));
            Files.writeString(
                    strandedAmpDir.resolve("sync_timestamps.cache"),
                    "_state=completed\n_dimensions=all\nnull/0_0=1798865798:11223344\n",
                    StandardCharsets.UTF_8
            );

            // Even BEFORE handleSafeCacheReuse finishes on background thread, join inspection must see stranded cache!
            ClientSyncFixHelper.CacheInspection preInspect = ClientSyncFixHelper.inspectEffectiveJoinCacheForDirs(
                    tmp, activeDir, "198.51.100.10", "BeijingSurvival"
            );
            assertTrue(preInspect.cacheExists(), "Pre-migration join inspection must detect stranded #amp2 cache");
            assertTrue(!preInspect.needsResume(), "Completed stranded cache must not report needsResume");
            assertEquals(1798865798L, preInspect.lastSyncTimestampSeconds(), "Must read max timestamp from stranded cache");

            // Now run safe cache reuse
            ClientSyncFixHelper.handleSafeCacheReuse(
                    tmp, activeDir, "198.51.100.10#amp2=bf4b40c9", "BeijingSurvival"
            );

            assertTrue(!Files.exists(strandedAmpDir), "Stranded #amp2 ghost folder must be cleaned up after recovery");
            assertTrue(Files.isRegularFile(activeDir.resolve("null/0_0.zip")), "Recovered 0_0.zip must exist in activeDir");
            assertTrue(Files.isRegularFile(activeDir.resolve("null/1_-1.zip")), "Recovered 1_-1.zip must exist in activeDir");
            assertTrue(Files.isRegularFile(activeDir.resolve("sync_timestamps.cache")), "Recovered cache must exist in activeDir");
            assertEquals(
                    "BeijingSurvival",
                    Files.readString(activeDir.resolve("mapsyncer_server_name.txt"), StandardCharsets.UTF_8).trim(),
                    "Must write mapsyncer_server_name.txt to activeDir"
            );
        } finally {
            deleteTree(tmp);
        }
    }

    private static void testNonDestructiveNamedServerCacheSeeding() throws Exception {
        Path tmp = Files.createTempDirectory("msfix-seed");
        try {
            Path lanDir = tmp.resolve("Multiplayer_192.168.32.2");
            Path unrelatedServerDir = tmp.resolve("Multiplayer_other.example.org");
            Path newCn2Dir = tmp.resolve("Multiplayer_203.0.113.50");

            Files.createDirectories(lanDir.resolve("null"));
            Files.write(lanDir.resolve("null/0_0.zip"), makeValidZipBytes("beijing-0-0"));
            Files.writeString(lanDir.resolve("mapsyncer_server_name.txt"), "BeijingSurvival", StandardCharsets.UTF_8);
            Files.writeString(
                    lanDir.resolve("sync_timestamps.cache"),
                    "_state=completed\nnull/0_0=1798800000:abcd1234\n",
                    StandardCharsets.UTF_8
            );

            Files.createDirectories(unrelatedServerDir.resolve("null"));
            Files.write(unrelatedServerDir.resolve("null/9_9.zip"), makeValidZipBytes("unrelated-server"));
            Files.writeString(unrelatedServerDir.resolve("mapsyncer_server_name.txt"), "OtherServer", StandardCharsets.UTF_8);

            // Seed newCn2Dir for BeijingSurvival
            ClientSyncFixHelper.handleSafeCacheReuse(tmp, newCn2Dir, "203.0.113.50", "BeijingSurvival");

            // CRITICAL: lanDir MUST NOT BE MOVED OR DELETED (prevents LAN <-> Public IP ping-pong!)
            assertTrue(Files.isRegularFile(lanDir.resolve("null/0_0.zip")), "Source LAN folder must remain intact");
            assertTrue(Files.isRegularFile(newCn2Dir.resolve("null/0_0.zip")), "Target CN2 folder must receive copied region");
            assertTrue(!Files.exists(newCn2Dir.resolve("null/9_9.zip")), "Unrelated server regions must never be copied");
            assertEquals(
                    1798800000L,
                    ClientSyncFixHelper.inspectDirectoryCache(newCn2Dir).lastSyncTimestampSeconds(),
                    "Target CN2 folder must inherit sync_timestamps.cache"
            );
        } finally {
            deleteTree(tmp);
        }
    }

    private static void testBackfillUncachedRegionZipsWithZeroTimestamp() throws Exception {
        Path tmp = Files.createTempDirectory("msfix-backfill");
        ClientTimestampCache.resetInstance();
        try {
            Path serverDir = tmp.resolve("Multiplayer_198.51.100.10");
            Files.createDirectories(serverDir.resolve("null"));
            Path zip0 = serverDir.resolve("null/0_0.zip");
            Files.write(zip0, makeValidZipBytes("region-zero-zero"));
            String expectedCrc = HashUtils.computeFileHash(zip0);

            ClientTimestampCache tsCache = ClientTimestampCache.getInstance(serverDir);
            assertTrue(!tsCache.cacheFileExists(), "Precondition: cache file missing");

            ClientSyncFixHelper.ensureCacheInitializedIfRegionZipsExist(true, "all");
            assertTrue(tsCache.cacheFileExists(), "Must create minimal in_progress cache file when zips exist on disk");

            int backfilled = ClientSyncFixHelper.backfillUncachedRegionZips(serverDir, tsCache);
            assertEquals(1, backfilled, "Must backfill 1 uncached region zip");
            assertEquals(
                    "DIM-1/caves/63/-2_5",
                    ClientSyncFixHelper.fallbackBuildRelativePath(
                            serverDir.resolve("DIM-1/mw$default_1/caves/63/-2_5.zip"),
                            serverDir
                    ),
                    "Fallback relative path builder must strip multiworld folder and preserve caves/<layer>"
            );
            PropertiesCacheIO.TimestampHashEntry entry = tsCache.getAll().get("null/0_0");
            assertTrue(entry != null, "Backfilled entry must exist in tsCache");
            assertEquals(0L, entry.timestampSeconds(), "Backfilled entry timestamp MUST be 0L so partial regions still upgrade");
            assertEquals(expectedCrc, entry.hash(), "Backfilled entry hash must equal disk CRC32");
        } finally {
            ClientTimestampCache.resetInstance();
            deleteTree(tmp);
        }
    }

    private static void testLastCompletedFullSyncTimestampWhenZeroRegionsTransferred() throws Exception {
        Path tmp = Files.createTempDirectory("msfix-uptodate");
        try {
            Path serverDir = tmp.resolve("Multiplayer_198.51.100.10");
            Files.createDirectories(serverDir);
            Files.writeString(
                    serverDir.resolve("sync_timestamps.cache"),
                    "_state=completed\nnull/0_0=1798800000:abcd1234\n",
                    StandardCharsets.UTF_8
            );
            // Server incremental update bumped serverGenTime to 1798865798, and client got 0 regions to sync (364 hash match)
            ClientSyncFixHelper.recordCompletedFullSync(serverDir, 1798865798L);

            ClientSyncFixHelper.CacheInspection info = ClientSyncFixHelper.inspectDirectoryCache(serverDir);
            assertTrue(info.cacheExists(), "Cache exists");
            assertTrue(!info.needsResume(), "Does not need resume");
            assertEquals(
                    1798865798L,
                    info.lastSyncTimestampSeconds(),
                    "Must advance client lastSyncTimestamp to completed serverGenTime even when 0 regions were transferred"
            );
        } finally {
            deleteTree(tmp);
        }
    }

    private static void testScheduledUpdatePersistenceAndMtimeBootstrap() throws Exception {
        Path tmp = Files.createTempDirectory("msfix-sched");
        try {
            ZoneId zone = ZoneId.of("Asia/Shanghai");
            LocalDateTime nowDaytime = LocalDateTime.of(2027, 1, 2, 13, 15, 0);

            // 1. Bootstrap from mca_timestamps.cache modified today after 05:30
            Path mcaCache = tmp.resolve("mca_timestamps.cache");
            Files.writeString(mcaCache, "test", StandardCharsets.UTF_8);
            LocalDateTime scanTime = LocalDateTime.of(2027, 1, 2, 12, 56, 38);
            Files.setLastModifiedTime(mcaCache, FileTime.from(scanTime.atZone(zone).toInstant()));

            LocalDateTime restored = ScheduledUpdateStateHelper.tryRestoreTodayScheduledUpdate(
                    tmp, nowDaytime, 5, 30, zone
            );
            assertEquals(scanTime, restored, "Must bootstrap today's scheduled scan time from mca_timestamps.cache mtime");
            assertTrue(
                    Files.isRegularFile(tmp.resolve(ScheduledUpdateStateHelper.MARKER_FILE_NAME)),
                    "Bootstrap must also write last_scheduled_update.txt"
            );

            // 2. Next day after 05:30, yesterday's marker must NOT suppress tomorrow's 05:30 scan
            LocalDateTime nextDay = LocalDateTime.of(2027, 1, 3, 5, 31, 0);
            LocalDateTime nextDayRestored = ScheduledUpdateStateHelper.tryRestoreTodayScheduledUpdate(
                    tmp, nextDay, 5, 30, zone
            );
            assertEquals(null, nextDayRestored, "Yesterday's marker must return null so new day's 05:30 scan runs once");
        } finally {
            deleteTree(tmp);
        }
    }
}
