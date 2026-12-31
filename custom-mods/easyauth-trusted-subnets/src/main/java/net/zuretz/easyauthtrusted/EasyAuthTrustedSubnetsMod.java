package net.zuretz.easyauthtrusted;

import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.nikitacartes.easyauth.interfaces.PlayerAuth;

/**
 * Pure server-side companion mod for EasyAuth & LuckPerms:
 * 1. Auto-authenticates real players connecting directly from configured trusted LAN / Tailscale
 *    CIDR subnets while preserving strict EasyAuth login enforcement for FRP (127.0.0.1) and all
 *    other external addresses.
 * 2. Ensures Carpet fake players (exact class {@code carpet.patches.EntityPlayerMPFake}) preload
 *    their LuckPerms {@code User} before LuckPerms's default-phase JOIN handler (preventing
 *    "doesn't currently have data pre-loaded" kicks) and skip EasyAuth authentication without ever
 *    relaxing loopback IP checks for real players.
 */
public final class EasyAuthTrustedSubnetsMod implements DedicatedServerModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("easyauth-trusted-subnets");
    static final String CARPET_FAKE_PLAYER_CLASS = "carpet.patches.EntityPlayerMPFake";

    private TrustedSubnetsConfig config;

    static boolean isCarpetFakePlayerClassName(String className) {
        return CARPET_FAKE_PLAYER_CLASS.equals(className);
    }

    private static boolean isCarpetFakePlayer(ServerPlayer player) {
        return player != null && isCarpetFakePlayerClassName(player.getClass().getName());
    }

    private static void preloadLuckPermsUserIfPresent(UUID uuid, String username) {
        try {
            Class<?> providerClass = Class.forName("net.luckperms.api.LuckPermsProvider");
            Class<?> lpClass = Class.forName("net.luckperms.api.LuckPerms");
            Class<?> umClass = Class.forName("net.luckperms.api.model.user.UserManager");
            Object lp = providerClass.getMethod("get").invoke(null);
            Object userManager = lpClass.getMethod("getUserManager").invoke(lp);
            Object existing = umClass.getMethod("getUser", UUID.class).invoke(userManager, uuid);
            if (existing == null) {
                Object futureObj = umClass.getMethod("loadUser", UUID.class, String.class)
                        .invoke(userManager, uuid, username);
                if (futureObj instanceof CompletableFuture<?> future) {
                    future.get(5, TimeUnit.SECONDS);
                }
            }
        } catch (ClassNotFoundException | IllegalStateException ignored) {
            // LuckPerms is not installed or not initialized
        } catch (Exception e) {
            LOGGER.warn(
                    "[EasyAuthTrustedSubnets] Failed to preload LuckPerms user for Carpet fake player {} ({}): {}",
                    username, uuid, e.toString());
        }
    }

    @Override
    public void onInitializeServer() {
        Path configPath = FabricLoader.getInstance().getConfigDir().resolve("easyauth-trusted-subnets.properties");
        this.config = new TrustedSubnetsConfig(configPath, LOGGER);

        // Run BEFORE Event.DEFAULT_PHASE (where LuckPerms FabricConnectionListener runs)
        // strictly for Carpet fake players that bypass pre-login handshake.
        Identifier fakePlayerCompatPhase =
                Identifier.fromNamespaceAndPath("easyauth_trusted_subnets", "fake_player_compat");
        ServerPlayConnectionEvents.JOIN.addPhaseOrdering(fakePlayerCompatPhase, Event.DEFAULT_PHASE);
        ServerPlayConnectionEvents.JOIN.register(fakePlayerCompatPhase, (handler, sender, server) -> {
            ServerPlayer player = handler.getPlayer();
            if (!isCarpetFakePlayer(player)) {
                return;
            }
            UUID uuid = player.getUUID();
            String name = player.getScoreboardName();
            preloadLuckPermsUserIfPresent(uuid, name);
            if (player instanceof PlayerAuth auth) {
                auth.easyAuth$canSkipAuth(true);
                auth.easyAuth$setAuthenticated(true);
            }
            LOGGER.info("[EasyAuthTrustedSubnets] Prepared Carpet fake player {} ({}) for LuckPerms & EasyAuth.", name, uuid);
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.getPlayer();
            if (isCarpetFakePlayer(player)) {
                return;
            }
            if (!(player instanceof PlayerAuth auth)) {
                return;
            }
            if (auth.easyAuth$isAuthenticated()) {
                return;
            }
            TrustedSubnetsConfig.Snapshot snap = this.config.get();
            if (!snap.enabled) {
                return;
            }
            String ip = auth.easyAuth$getIpAddress();
            if (snap.matcher.matchesIp(ip)) {
                auth.easyAuth$canSkipAuth(true);
                auth.easyAuth$setAuthenticated(true);
                LOGGER.info("[EasyAuthTrustedSubnets] Auto-authenticated {} from trusted IP {}", player.getScoreboardName(), ip);
                if (snap.notifyPlayer && snap.notifyMessage != null && !snap.notifyMessage.isEmpty()) {
                    player.sendSystemMessage(Component.literal(snap.notifyMessage), false);
                }
            }
        });

        LOGGER.info("[EasyAuthTrustedSubnets] Initialized trusted subnet auto-login & Carpet fake-player compat hooks.");
    }
}
