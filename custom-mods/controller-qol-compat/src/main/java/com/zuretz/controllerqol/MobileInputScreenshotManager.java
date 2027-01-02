package com.zuretz.controllerqol;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.pipeline.RenderTarget;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;

/**
 * Thread-safe screenshot capture (instant & clean HUD-hidden modes) and zero-churn directory cache
 * for serving recent Minecraft screenshots to the Mobile Web Input UI.
 */
final class MobileInputScreenshotManager {
    private static final int MAX_RECENT_LIST = 8;
    private static final int CLEAN_HUD_WAIT_TICKS = 3;

    record ScreenshotInfo(String name, long sizeBytes, long mtimeMs) {
    }

    private static final class PendingCleanCapture {
        final String fileName;
        final boolean restoreHud;
        final CompletableFuture<String> future;
        int ticksRemaining;

        PendingCleanCapture(String fileName, boolean restoreHud, int ticksRemaining, CompletableFuture<String> future) {
            this.fileName = fileName;
            this.restoreHud = restoreHud;
            this.ticksRemaining = ticksRemaining;
            this.future = future;
        }
    }

    private static PendingCleanCapture pendingClean;

    private static final Object CACHE_LOCK = new Object();
    private static long cachedDirMtime = -1L;
    private static List<ScreenshotInfo> cachedRecent = List.of();

    private MobileInputScreenshotManager() {
    }

    static void onClientTick(Minecraft mc) {
        if (pendingClean == null) {
            return;
        }
        if (mc == null || mc.gameDirectory == null || mc.gameRenderer == null) {
            restoreHudIfNeeded(mc, pendingClean.restoreHud);
            pendingClean.future.completeExceptionally(new IllegalStateException("Minecraft renderer unavailable"));
            pendingClean = null;
            return;
        }
        pendingClean.ticksRemaining--;
        if (pendingClean.ticksRemaining > 0) {
            return;
        }
        PendingCleanCapture job = pendingClean;
        pendingClean = null;
        try {
            triggerGrabOnRenderThread(mc, job.fileName, job.future);
        } finally {
            restoreHudIfNeeded(mc, job.restoreHud);
        }
    }

    private static void restoreHudIfNeeded(Minecraft mc, boolean restoreHud) {
        if (restoreHud && mc != null && mc.gui != null && mc.gui.hud != null && mc.gui.hud.isHidden()) {
            mc.gui.hud.toggle();
        }
    }

    static JsonObject captureScreenshot(boolean hideHud) {
        JsonObject out = new JsonObject();
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.gameDirectory == null || mc.gameRenderer == null) {
            out.addProperty("ok", false);
            out.addProperty("error", "游戏渲染器尚未就绪");
            return out;
        }

        CompletableFuture<String> doneFuture = new CompletableFuture<>();
        try {
            mc.execute(() -> {
                try {
                    File shotsDir = new File(mc.gameDirectory, "screenshots");
                    if (!shotsDir.isDirectory() && !shotsDir.mkdirs()) {
                        doneFuture.completeExceptionally(new IllegalStateException("Cannot create screenshots dir"));
                        return;
                    }
                    String fileName = MobileInputLogic.generateScreenshotFilename(
                            LocalDateTime.now(),
                            cand -> new File(shotsDir, cand).exists());

                    if (hideHud && mc.gui != null && mc.gui.hud != null) {
                        // Cancel any stale pending clean capture safely first
                        if (pendingClean != null) {
                            restoreHudIfNeeded(mc, pendingClean.restoreHud);
                            pendingClean.future.completeExceptionally(new IllegalStateException("Superseded"));
                            pendingClean = null;
                        }
                        boolean shouldToggleHud = !mc.gui.hud.isHidden();
                        if (shouldToggleHud) {
                            mc.gui.hud.toggle();
                        }
                        pendingClean = new PendingCleanCapture(
                                fileName, shouldToggleHud, CLEAN_HUD_WAIT_TICKS, doneFuture);
                    } else {
                        triggerGrabOnRenderThread(mc, fileName, doneFuture);
                    }
                } catch (Throwable t) {
                    doneFuture.completeExceptionally(t);
                }
            });

            String savedName = doneFuture.get(4000, TimeUnit.MILLISECONDS);
            invalidateCache();

            Path file = resolveSafeScreenshotFile(savedName);
            if (file == null || !Files.isRegularFile(file)) {
                out.addProperty("ok", false);
                out.addProperty("error", "截图文件写入失败");
                return out;
            }

            out.addProperty("ok", true);
            out.addProperty("name", savedName);
            out.addProperty("size", Files.size(file));
            out.addProperty("mtime", Files.getLastModifiedTime(file).toMillis());
            out.addProperty("cleanHud", hideHud);
            out.add("recent", buildRecentJsonArray());
            return out;
        } catch (Exception e) {
            ControllerQolEntrypoint.LOGGER.warn("Mobile screenshot capture failed", e);
            out.addProperty("ok", false);
            out.addProperty("error", "截图超时或失败（请确保游戏窗口未被最小化）");
            return out;
        }
    }

    private static void triggerGrabOnRenderThread(
            Minecraft mc, String fileName, CompletableFuture<String> doneFuture) {
        RenderTarget target = mc.gameRenderer.mainRenderTarget();
        if (target == null) {
            doneFuture.completeExceptionally(new IllegalStateException("mainRenderTarget is null"));
            return;
        }
        Screenshot.grab(mc.gameDirectory, fileName, target, 1, (Component msg) -> {
            mc.execute(() -> {
                if (mc.gui != null && mc.gui.hud != null && msg != null) {
                    mc.gui.hud.getChat().addClientSystemMessage(msg);
                }
            });
            doneFuture.complete(fileName);
        });
    }

    static Path resolveSafeScreenshotFile(String fileName) {
        if (!MobileInputLogic.isSafeScreenshotFilename(fileName)) {
            return null;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.gameDirectory == null) {
            return null;
        }
        Path shotsDir = mc.gameDirectory.toPath().resolve("screenshots").toAbsolutePath().normalize();
        Path candidate = shotsDir.resolve(fileName.trim()).normalize();
        if (!shotsDir.equals(candidate.getParent())) {
            return null;
        }
        if (!Files.isRegularFile(candidate) || Files.isSymbolicLink(candidate)) {
            return null;
        }
        return candidate;
    }

    static void attachLatestMetadata(JsonObject stateObj) {
        if (stateObj == null) {
            return;
        }
        List<ScreenshotInfo> list = getRecentScreenshots();
        if (!list.isEmpty()) {
            ScreenshotInfo latest = list.get(0);
            JsonObject meta = new JsonObject();
            meta.addProperty("name", latest.name());
            meta.addProperty("size", latest.sizeBytes());
            meta.addProperty("mtime", latest.mtimeMs());
            stateObj.add("latestScreenshot", meta);
        }
    }

    static JsonObject listRecentPayload() {
        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        out.add("recent", buildRecentJsonArray());
        return out;
    }

    private static JsonArray buildRecentJsonArray() {
        JsonArray arr = new JsonArray();
        for (ScreenshotInfo info : getRecentScreenshots()) {
            JsonObject item = new JsonObject();
            item.addProperty("name", info.name());
            item.addProperty("size", info.sizeBytes());
            item.addProperty("mtime", info.mtimeMs());
            arr.add(item);
        }
        return arr;
    }

    private static void invalidateCache() {
        synchronized (CACHE_LOCK) {
            cachedDirMtime = -1L;
        }
    }

    private static List<ScreenshotInfo> getRecentScreenshots() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.gameDirectory == null) {
            return List.of();
        }
        File dir = new File(mc.gameDirectory, "screenshots");
        if (!dir.isDirectory()) {
            return List.of();
        }
        long dirMtime = dir.lastModified();
        synchronized (CACHE_LOCK) {
            if (dirMtime == cachedDirMtime && cachedDirMtime > 0L) {
                return cachedRecent;
            }
            File[] files = dir.listFiles((d, name) -> MobileInputLogic.isSafeScreenshotFilename(name));
            if (files == null || files.length == 0) {
                cachedDirMtime = dirMtime;
                cachedRecent = List.of();
                return cachedRecent;
            }
            List<ScreenshotInfo> all = new ArrayList<>(files.length);
            for (File f : files) {
                if (f.isFile()) {
                    long len = f.length();
                    if (len > 0L) {
                        all.add(new ScreenshotInfo(f.getName(), len, f.lastModified()));
                    }
                }
            }
            all.sort(Comparator.comparingLong(ScreenshotInfo::mtimeMs).reversed());
            if (all.size() > MAX_RECENT_LIST) {
                all = List.copyOf(all.subList(0, MAX_RECENT_LIST));
            } else {
                all = List.copyOf(all);
            }
            cachedDirMtime = dirMtime;
            cachedRecent = all;
            return cachedRecent;
        }
    }
}
