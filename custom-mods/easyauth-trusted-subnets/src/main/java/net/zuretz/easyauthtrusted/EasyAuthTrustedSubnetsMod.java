package net.zuretz.easyauthtrusted;

import java.nio.file.Path;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.nikitacartes.easyauth.interfaces.PlayerAuth;

/**
 * Pure server-side companion mod for EasyAuth that auto-authenticates players connecting
 * directly from trusted LAN / Tailscale CIDR subnets while preserving strict EasyAuth
 * login enforcement for FRP (127.0.0.1) and all other external addresses.
 */
public final class EasyAuthTrustedSubnetsMod implements DedicatedServerModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("easyauth-trusted-subnets");
    private TrustedSubnetsConfig config;

    @Override
    public void onInitializeServer() {
        Path configPath = FabricLoader.getInstance().getConfigDir().resolve("easyauth-trusted-subnets.properties");
        this.config = new TrustedSubnetsConfig(configPath, LOGGER);

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.getPlayer();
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

        LOGGER.info("[EasyAuthTrustedSubnets] Initialized server-side trusted subnet auto-login hook.");
    }
}
