package com.zuretz.controllerqol;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Configuration manager for the optional Mobile Web Input server (config/controller_qol_compat.json).
 * Defaults to disabled (mobileWebInputEnabled = false, mobileWebInputPin = "") so distributed modpacks
 * stay 100% sanitized and never open a port unless enabled on the local machine or toggled in-game.
 */
final class MobileInputConfig {
    static final int DEFAULT_PORT = 25580;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final SecureRandom RNG = new SecureRandom();

    private boolean mobileWebInputEnabled;
    private int mobileWebInputPort = DEFAULT_PORT;
    private String mobileWebInputPin = "";

    private MobileInputConfig() {
    }

    static MobileInputConfig forTest(int port, String pin) {
        MobileInputConfig cfg = new MobileInputConfig();
        cfg.mobileWebInputEnabled = true;
        cfg.mobileWebInputPort = port;
        cfg.mobileWebInputPin = pin;
        return cfg;
    }

    static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("controller_qol_compat.json");
    }

    static synchronized MobileInputConfig load() {
        MobileInputConfig cfg = new MobileInputConfig();
        Path path = configPath();
        boolean needsSave = false;

        if (Files.isRegularFile(path)) {
            try {
                String raw = Files.readString(path, StandardCharsets.UTF_8);
                JsonObject obj = JsonParser.parseString(raw).getAsJsonObject();
                if (obj.has("mobileWebInputEnabled") && obj.get("mobileWebInputEnabled").isJsonPrimitive()) {
                    cfg.mobileWebInputEnabled = obj.get("mobileWebInputEnabled").getAsBoolean();
                }
                if (obj.has("mobileWebInputPort") && obj.get("mobileWebInputPort").isJsonPrimitive()) {
                    int p = obj.get("mobileWebInputPort").getAsInt();
                    if (p >= 1024 && p <= 65535) {
                        cfg.mobileWebInputPort = p;
                    }
                }
                if (obj.has("mobileWebInputPin") && obj.get("mobileWebInputPin").isJsonPrimitive()) {
                    cfg.mobileWebInputPin = obj.get("mobileWebInputPin").getAsString().trim();
                }
            } catch (Exception e) {
                ControllerQolEntrypoint.LOGGER.warn("Failed to parse {}, using safe defaults.", path, e);
            }
        }

        if (cfg.mobileWebInputEnabled && !isValidPin(cfg.mobileWebInputPin)) {
            cfg.mobileWebInputPin = generateRandomPin();
            needsSave = true;
        }

        if (needsSave) {
            cfg.save();
        }
        return cfg;
    }

    synchronized void ensurePinGenerated() {
        if (!isValidPin(mobileWebInputPin)) {
            mobileWebInputPin = generateRandomPin();
            save();
        }
    }

    synchronized void save() {
        Path path = configPath();
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            JsonObject out = new JsonObject();
            out.addProperty("mobileWebInputEnabled", mobileWebInputEnabled);
            out.addProperty("mobileWebInputPort", mobileWebInputPort);
            out.addProperty("mobileWebInputPin", mobileWebInputPin != null ? mobileWebInputPin : "");
            Files.writeString(path, GSON.toJson(out) + "\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            ControllerQolEntrypoint.LOGGER.warn("Failed to save {}", path, e);
        }
    }

    boolean isEnabled() {
        return mobileWebInputEnabled;
    }

    void setEnabled(boolean enabled) {
        this.mobileWebInputEnabled = enabled;
        if (enabled && !isValidPin(this.mobileWebInputPin)) {
            this.mobileWebInputPin = generateRandomPin();
        }
    }

    int port() {
        return mobileWebInputPort;
    }

    void setPort(int port) {
        if (isValidPort(port)) {
            this.mobileWebInputPort = port;
        }
    }

    String pin() {
        return mobileWebInputPin;
    }

    void setPin(String pin) {
        this.mobileWebInputPin = pin != null ? pin.trim() : "";
    }

    static boolean isValidPort(int port) {
        return MobileInputLogic.isValidPort(port);
    }

    static boolean isValidPin(String pin) {
        return MobileInputLogic.isValidPin(pin);
    }

    static String generateRandomPin() {
        int code = 1000 + RNG.nextInt(9000);
        return Integer.toString(code);
    }
}
