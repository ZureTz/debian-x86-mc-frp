package net.zuretz.easyauthtrusted;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import org.slf4j.Logger;

/**
 * Loads config/easyauth-trusted-subnets.properties (UTF-8) and hot-reloads on file mtime change.
 */
public final class TrustedSubnetsConfig {
    private static final String DEFAULT_CONTENT =
            "# EasyAuth Trusted Subnets Configuration\n"
            + "# Players connecting directly from these CIDR ranges skip EasyAuth /login.\n"
            + "# Loopback addresses (127.0.0.0/8, ::1) are always rejected in code so FRP public\n"
            + "# traffic always requires EasyAuth password authentication.\n"
            + "enabled=true\n"
            + "trusted_cidrs=100.64.0.0/10,fd7a:115c:a1e0::/48,192.168.32.0/24\n"
            + "notify_player=true\n"
            + "notify_message=§a[内网免密] 已通过受信任网络自动登录。\n";

    private final Path configPath;
    private final Logger logger;

    private volatile FileTime lastModified;
    private volatile Snapshot current;

    public static final class Snapshot {
        public final boolean enabled;
        public final CidrMatcher matcher;
        public final boolean notifyPlayer;
        public final String notifyMessage;

        Snapshot(boolean enabled, CidrMatcher matcher, boolean notifyPlayer, String notifyMessage) {
            this.enabled = enabled;
            this.matcher = matcher;
            this.notifyPlayer = notifyPlayer;
            this.notifyMessage = notifyMessage;
        }
    }

    public TrustedSubnetsConfig(Path configPath, Logger logger) {
        this.configPath = configPath;
        this.logger = logger;
        ensureDefaultFile();
        reload();
    }

    public Snapshot get() {
        try {
            if (Files.exists(configPath)) {
                FileTime mtime = Files.getLastModifiedTime(configPath);
                if (lastModified == null || !mtime.equals(lastModified)) {
                    reload();
                }
            }
        } catch (IOException e) {
            logger.warn("[EasyAuthTrustedSubnets] Failed to stat config {}: {}", configPath, e.getMessage());
        }
        return current;
    }

    private void ensureDefaultFile() {
        if (Files.exists(configPath)) {
            return;
        }
        try {
            Path parent = configPath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(configPath, DEFAULT_CONTENT, StandardCharsets.UTF_8);
            logger.info("[EasyAuthTrustedSubnets] Created default config at {}", configPath);
        } catch (IOException e) {
            logger.error("[EasyAuthTrustedSubnets] Failed to create default config {}: {}", configPath, e.getMessage());
        }
    }

    private synchronized void reload() {
        Properties props = new Properties();
        try (Reader reader = Files.newBufferedReader(configPath, StandardCharsets.UTF_8)) {
            props.load(reader);
            lastModified = Files.getLastModifiedTime(configPath);
        } catch (IOException e) {
            logger.error("[EasyAuthTrustedSubnets] Failed to read config {}: {}", configPath, e.getMessage());
            if (current == null) {
                current = new Snapshot(false, CidrMatcher.parse(List.of(), null), false, "");
            }
            return;
        }

        boolean enabled = Boolean.parseBoolean(props.getProperty("enabled", "true").trim());
        boolean notifyPlayer = Boolean.parseBoolean(props.getProperty("notify_player", "true").trim());
        String notifyMessage = props.getProperty("notify_message", "§a[内网免密] 已通过受信任网络自动登录。");
        String rawCidrs = props.getProperty("trusted_cidrs", "100.64.0.0/10,fd7a:115c:a1e0::/48,192.168.32.0/24");

        List<String> cidrList = Arrays.asList(rawCidrs.split(","));
        List<String> warnings = new ArrayList<>();
        CidrMatcher matcher = CidrMatcher.parse(cidrList, warnings);
        for (String w : warnings) {
            logger.warn("[EasyAuthTrustedSubnets] {}", w);
        }

        current = new Snapshot(enabled, matcher, notifyPlayer, notifyMessage);
        logger.info("[EasyAuthTrustedSubnets] Loaded config (enabled={}, cidrs={})", enabled, matcher.describeRules());
    }
}
