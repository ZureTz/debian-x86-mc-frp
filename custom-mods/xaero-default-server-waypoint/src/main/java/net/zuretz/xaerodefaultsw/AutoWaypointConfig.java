package net.zuretz.xaerodefaultsw;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Properties;

public final class AutoWaypointConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("xaero-default-server-waypoint");
    private static final String DEFAULT_CONTENT =
            "# Xaero Default Server Waypoint Configuration\n"
          + "# When enabled, pressing B or clicking 'New Waypoint' on Xaero's map opens\n"
          + "# Server Waypoint's shared Add Waypoint screen so new waypoints sync server-wide.\n"
          + "enabled=true\n"
          + "\n"
          + "# Default Server Waypoint list name (gui.xaero_default matches Xaero's default group).\n"
          + "default_list=gui.xaero_default\n"
          + "\n"
          + "# Do not redirect temporary waypoints (e.g., quick temporary pings).\n"
          + "skip_temporary_waypoints=true\n";

    private final Path configPath;
    private volatile FileTime lastModified;
    private volatile boolean enabled = true;
    private volatile String defaultList = "gui.xaero_default";
    private volatile boolean skipTemporaryWaypoints = true;

    public AutoWaypointConfig(Path configPath) {
        this.configPath = configPath;
        ensureDefaultFile();
        reloadIfChanged();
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
            LOGGER.info("[XaeroDefaultSW] Created default config at {}", configPath);
        } catch (IOException e) {
            LOGGER.warn("[XaeroDefaultSW] Could not write default config at {}: {}", configPath, e.getMessage());
        }
    }

    public synchronized void reloadIfChanged() {
        try {
            if (!Files.exists(configPath)) {
                return;
            }
            FileTime mt = Files.getLastModifiedTime(configPath);
            if (lastModified != null && lastModified.equals(mt)) {
                return;
            }
            Properties props = new Properties();
            try (InputStream in = Files.newInputStream(configPath)) {
                props.load(in);
            }
            this.enabled = Boolean.parseBoolean(props.getProperty("enabled", "true").trim());
            String list = props.getProperty("default_list", "gui.xaero_default").trim();
            this.defaultList = list.isEmpty() ? "gui.xaero_default" : list;
            this.skipTemporaryWaypoints = Boolean.parseBoolean(
                    props.getProperty("skip_temporary_waypoints", "true").trim()
            );
            this.lastModified = mt;
        } catch (IOException e) {
            LOGGER.warn("[XaeroDefaultSW] Failed to read config {}: {}", configPath, e.getMessage());
        }
    }

    public boolean isEnabled() {
        reloadIfChanged();
        return enabled;
    }

    public String getDefaultList() {
        reloadIfChanged();
        return defaultList;
    }

    public boolean isSkipTemporaryWaypoints() {
        reloadIfChanged();
        return skipTemporaryWaypoints;
    }
}
