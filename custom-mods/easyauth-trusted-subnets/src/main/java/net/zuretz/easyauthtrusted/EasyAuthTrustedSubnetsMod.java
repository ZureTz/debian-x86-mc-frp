package net.zuretz.easyauthtrusted;

import com.mojang.authlib.GameProfile;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerLoginConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.nikitacartes.easyauth.EasyAuth;
import xyz.nikitacartes.easyauth.interfaces.PlayerAuth;
import xyz.nikitacartes.easyauth.storage.PlayerEntryV1;
import xyz.nikitacartes.easyauth.utils.PlayersCache;

/**
 * Pure server-side companion mod for EasyAuth & LuckPerms:
 * 1. Auto-authenticates offline players connecting directly from configured trusted LAN / Tailscale
 *    CIDR subnets while preserving strict EasyAuth login enforcement for FRP (127.0.0.1) and all
 *    other external addresses.
 * 2. Ensures Carpet fake players (exact class {@code carpet.patches.EntityPlayerMPFake}) preload
 *    their LuckPerms {@code User} before LuckPerms's default-phase JOIN handler and skip EasyAuth
 *    authentication without ever relaxing loopback IP checks for real players.
 * 3. Hardens EasyAuth hybrid Mojang auto-login:
 *    - Prevents spoofed-UUID cracked clients or unwhitelisted strangers from prematurely locking an
 *      unclaimed ({@code UNKNOWN}) username as {@code OnlineAccount.TRUE} before Mojang session
 *      verification ({@code hasJoined}) and whitelist checks succeed.
 *    - Clears any legacy offline password hash in EasyAuth's DB once a Mojang-verified premium
 *      player passes login / enters PLAY so the ID is cleanly premium-locked until an admin
 *      manually overrides it with {@code /auth markAsOffline <player>}.
 *    - Applies {@code forced-offline-uuid=true} early at {@code applyConnectionEncryption} head
 *      (after Mojang {@code hasJoined} succeeds and before {@code State.VERIFYING}), fixing
 *      EasyAuth 3.5.3's late {@code QUERY_START} swap on MC 26.4.1 so AutoModpack and vanilla
 *      whitelist/playerdata all consistently see the player's offline UUID.
 */
public final class EasyAuthTrustedSubnetsMod implements DedicatedServerModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("easyauth-trusted-subnets");
    static final String CARPET_FAKE_PLAYER_CLASS = "carpet.patches.EntityPlayerMPFake";
    static final PremiumClaimGuard PREMIUM_GUARD = new PremiumClaimGuard();

    private TrustedSubnetsConfig config;

    static boolean isCarpetFakePlayerClassName(String className) {
        return CARPET_FAKE_PLAYER_CLASS.equals(className);
    }

    private static boolean isCarpetFakePlayer(ServerPlayer player) {
        return player != null && isCarpetFakePlayerClassName(player.getClass().getName());
    }

    public static void beforeHandleHello(ServerLoginPacketListenerImpl handler, ServerboundHelloPacket packet) {
        if (handler == null || packet == null) {
            return;
        }
        try {
            String username = packet.name();
            if (username == null || username.isEmpty()) {
                return;
            }
            PlayerEntryV1 existing = PlayersCache.get(username);
            if (existing == null && EasyAuth.DB != null) {
                existing = EasyAuth.DB.getUserData(username);
            }
            boolean wasUnclaimed = existing == null
                    || existing.onlineAccount == null
                    || existing.onlineAccount == PlayerEntryV1.OnlineAccount.UNKNOWN
                    || PREMIUM_GUARD.hasPendingProvisional(username);
            PREMIUM_GUARD.recordPreHello(handler, username, wasUnclaimed);
        } catch (Throwable t) {
            LOGGER.warn("[EasyAuthTrustedSubnets] Error recording pre-hello state: {}", t.toString());
        }
    }

    public static void afterHandleHello(ServerLoginPacketListenerImpl handler) {
        if (handler == null) {
            return;
        }
        try {
            PremiumClaimGuard.PreHello pre = PREMIUM_GUARD.consumePreHello(handler);
            if (pre == null || !pre.wasUnclaimed) {
                return;
            }
            PlayerEntryV1 after = PlayersCache.get(pre.username);
            if (after != null && after.onlineAccount == PlayerEntryV1.OnlineAccount.TRUE) {
                PREMIUM_GUARD.beginProvisionalClaim(handler, pre.username);
                LOGGER.info(
                        "[EasyAuthTrustedSubnets] Tracking provisional Mojang claim for {} pending hasJoined & whitelist.",
                        pre.username);
            }
        } catch (Throwable t) {
            LOGGER.warn("[EasyAuthTrustedSubnets] Error tracking post-hello state: {}", t.toString());
        }
    }

    public static GameProfile maybeForceOfflineProfile(GameProfile profile) {
        if (profile == null) {
            return null;
        }
        try {
            if (EasyAuth.extendedConfig != null && EasyAuth.extendedConfig.forcedOfflineUuid) {
                String name = profile.name();
                if (name != null && !name.isEmpty()) {
                    GameProfile offline = UUIDUtil.createOfflineProfile(name);
                    if (offline != null && offline.id() != null && !offline.id().equals(profile.id())) {
                        LOGGER.info(
                                "[EasyAuthTrustedSubnets] Mapped Mojang-verified {} ({}) to offline UUID {} before login verification.",
                                name, profile.id(), offline.id());
                    }
                    return offline != null ? offline : profile;
                }
            }
        } catch (Throwable t) {
            LOGGER.warn("[EasyAuthTrustedSubnets] Failed to map offline profile early: {}", t.toString());
        }
        return profile;
    }

    private static void rollbackProvisionalClaim(String username) {
        if (username == null || username.isEmpty()) {
            return;
        }
        try {
            PlayerEntryV1 entry = PlayersCache.get(username);
            if (entry == null && EasyAuth.DB != null) {
                entry = EasyAuth.DB.getUserData(username);
            }
            if (entry != null && entry.onlineAccount == PlayerEntryV1.OnlineAccount.TRUE) {
                entry.onlineAccount = PlayerEntryV1.OnlineAccount.UNKNOWN;
                entry.update();
                LOGGER.info(
                        "[EasyAuthTrustedSubnets] Rolled back unverified Mojang claim for {} (login failed before configuration).",
                        username);
            }
        } catch (Throwable t) {
            LOGGER.warn(
                    "[EasyAuthTrustedSubnets] Failed to roll back provisional Mojang claim for {}: {}",
                    username, t.toString());
        }
    }

    private static boolean clearLegacyPasswordIfPresent(PlayerEntryV1 entry) {
        if (entry != null && entry.password != null && !entry.password.isEmpty()) {
            entry.password = "";
            entry.update();
            return true;
        }
        return false;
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

        // Roll back any unverified provisional Mojang claim if LOGIN disconnects before CONFIGURATION
        // (covers failed Mojang hasJoined, spoofed UUIDs, whitelist rejections, bans, and aborts).
        ServerLoginConnectionEvents.DISCONNECT.register((handler, server) -> {
            String rollbackUser = PREMIUM_GUARD.onLoginDisconnect(handler);
            if (rollbackUser != null) {
                rollbackProvisionalClaim(rollbackUser);
            }
        });

        // Reaching BEFORE_CONFIGURE proves Mojang hasJoined AND PlayerList.canPlayerLogin (whitelist)
        // both succeeded. Confirm any provisional Mojang claim and clear any legacy offline password.
        ServerConfigurationConnectionEvents.BEFORE_CONFIGURE.register((handler, server) -> {
            GameProfile owner = handler.getOwner();
            if (owner == null || owner.name() == null || owner.name().isEmpty()) {
                return;
            }
            String username = owner.name();
            if (PREMIUM_GUARD.confirmVerified(username)) {
                PlayerEntryV1 entry = PlayersCache.get(username);
                if (entry == null && EasyAuth.DB != null) {
                    entry = EasyAuth.DB.getUserData(username);
                }
                boolean cleared = clearLegacyPasswordIfPresent(entry);
                if (cleared) {
                    LOGGER.info(
                            "[EasyAuthTrustedSubnets] Confirmed Mojang premium lock for {} and cleared legacy offline password (use '/auth markAsOffline {}' to override).",
                            username, username);
                } else {
                    LOGGER.info(
                            "[EasyAuthTrustedSubnets] Confirmed Mojang premium lock for {} (offline password login disabled; use '/auth markAsOffline {}' to override).",
                            username, username);
                }
            }
        });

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

            String username = player.getScoreboardName();
            if (auth.easyAuth$isUsingMojangAccount()) {
                PREMIUM_GUARD.confirmVerified(username);
                PlayerEntryV1 entry = auth.easyAuth$getPlayerEntryV1();
                if (entry == null) {
                    entry = PlayersCache.get(username);
                }
                if (clearLegacyPasswordIfPresent(entry)) {
                    LOGGER.info(
                            "[EasyAuthTrustedSubnets] Cleared legacy offline password for Mojang-locked player {} (use '/auth markAsOffline {}' to override).",
                            username, username);
                }
                return;
            }

            PREMIUM_GUARD.clearTrackingForOfflineJoin(username);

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
                LOGGER.info("[EasyAuthTrustedSubnets] Auto-authenticated {} from trusted IP {}", username, ip);
                if (snap.notifyPlayer && snap.notifyMessage != null && !snap.notifyMessage.isEmpty()) {
                    player.sendSystemMessage(Component.literal(snap.notifyMessage), false);
                }
            }
        });

        LOGGER.info("[EasyAuthTrustedSubnets] Initialized trusted subnet auto-login, Carpet fake-player compat, and Mojang premium claim guard.");
    }
}
