package net.zuretz.gravesrespawn;

import eu.pb4.graves.config.Config;
import eu.pb4.graves.config.ConfigManager;
import eu.pb4.graves.other.GraveUtils;
import eu.pb4.graves.other.PlayerAdditions;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Pure server-side companion mod for Universal Graves (MC 26.4.1):
 * Whenever a player dies in the void (e.g. bad /tp negative Y, End void, below bedrock) or in lava,
 * redirects gravestone creation directly to the player's actual respawn point (bed / charged respawn
 * anchor without consuming a charge, falling back to Overworld world spawn) and guarantees a safe,
 * non-lava placement block so items are never destroyed in the void or stranded inside a lava lake.
 */
public final class GravesVoidLavaRespawnMod implements DedicatedServerModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("universal-graves-void-lava-respawn");
    private static final ThreadLocal<RedirectContext> REDIRECT_CTX = new ThreadLocal<>();

    public static final class RedirectContext {
        public final DeathRedirectClassifier.RedirectReason reason;
        public final ServerLevel deathLevel;
        public final BlockPos deathPos;
        public final ServerLevel targetLevel;
        public final GraveUtils.BlockCheckResult checkResult;
        public final long previousGraveId;

        RedirectContext(
                DeathRedirectClassifier.RedirectReason reason,
                ServerLevel deathLevel,
                BlockPos deathPos,
                ServerLevel targetLevel,
                GraveUtils.BlockCheckResult checkResult,
                long previousGraveId
        ) {
            this.reason = reason;
            this.deathLevel = deathLevel;
            this.deathPos = deathPos;
            this.targetLevel = targetLevel;
            this.checkResult = checkResult;
            this.previousGraveId = previousGraveId;
        }
    }

    @Override
    public void onInitializeServer() {
        LOGGER.info("[GravesVoidLavaRespawn] Enabled void & lava grave redirection to player respawn point.");
    }

    public static void beginCreateGrave(ServerPlayer player, ServerLevel deathLevel, DamageSource source) {
        REDIRECT_CTX.remove();
        if (player == null || deathLevel == null) {
            return;
        }
        try {
            BlockPos deathPos = player.blockPosition();
            int minY = deathLevel.getMinY();
            int maxY = deathLevel.getMaxY();

            boolean fellOutOfWorld = source != null && source.is(DamageTypes.FELL_OUT_OF_WORLD);
            boolean lavaDamage = source != null && source.is(DamageTypes.LAVA);
            boolean fireDamage = source != null
                    && (source.is(DamageTypes.IN_FIRE) || source.is(DamageTypes.ON_FIRE));
            boolean playerInLava = player.isInLava();

            boolean blockAtIsLava = false;
            if (deathPos.getY() >= minY && deathPos.getY() < maxY) {
                blockAtIsLava = deathLevel.getBlockState(deathPos).getBlock() == Blocks.LAVA;
            }
            boolean blockBelowIsLava = false;
            BlockPos belowPos = deathPos.below();
            if (belowPos.getY() >= minY && belowPos.getY() < maxY) {
                blockBelowIsLava = deathLevel.getBlockState(belowPos).getBlock() == Blocks.LAVA;
            }

            DeathRedirectClassifier.RedirectReason reason = DeathRedirectClassifier.classify(
                    fellOutOfWorld,
                    player.getY(),
                    deathPos.getY(),
                    minY,
                    lavaDamage,
                    fireDamage,
                    playerInLava,
                    blockAtIsLava,
                    blockBelowIsLava
            );
            if (reason == DeathRedirectClassifier.RedirectReason.NONE) {
                return;
            }

            ResolvedTarget resolved = resolveRespawnGravePosition(player, deathLevel);
            if (resolved == null) {
                return;
            }

            long prevGraveId = (player instanceof PlayerAdditions pa) ? pa.graves$lastGrave() : -1L;
            REDIRECT_CTX.set(new RedirectContext(
                    reason,
                    deathLevel,
                    deathPos,
                    resolved.level,
                    resolved.result,
                    prevGraveId
            ));
        } catch (Throwable t) {
            REDIRECT_CTX.remove();
            LOGGER.error("[GravesVoidLavaRespawn] Error preparing respawn grave redirect for {}: {}",
                    player.getScoreboardName(), t.toString());
        }
    }

    public static GraveUtils.BlockCheckResult overrideFindGravePosition() {
        RedirectContext ctx = REDIRECT_CTX.get();
        return ctx != null ? ctx.checkResult : null;
    }

    public static ServerLevel resolveTargetLevelOrPlayerLevel(ServerPlayer player) {
        RedirectContext ctx = REDIRECT_CTX.get();
        if (ctx != null && ctx.targetLevel != null) {
            return ctx.targetLevel;
        }
        return player.level();
    }

    public static void finishCreateGrave(ServerPlayer player) {
        RedirectContext ctx = REDIRECT_CTX.get();
        REDIRECT_CTX.remove();
        if (ctx == null || player == null) {
            return;
        }
        try {
            long nowGraveId = (player instanceof PlayerAdditions pa) ? pa.graves$lastGrave() : -1L;
            if (nowGraveId != -1L && nowGraveId != ctx.previousGraveId && ctx.checkResult.pos() != null) {
                BlockPos p = ctx.checkResult.pos();
                String dimId = ctx.targetLevel.dimension().identifier().toString();
                String dimLabel = formatDimensionZh(dimId);
                LOGGER.info(
                        "[GravesVoidLavaRespawn] Redirected {} grave for {} from {} ({}) to respawn {} ({}, {}, {})",
                        ctx.reason.name(),
                        player.getScoreboardName(),
                        ctx.deathLevel.dimension().identifier(),
                        ctx.deathPos.toShortString(),
                        dimId,
                        p.getX(),
                        p.getY(),
                        p.getZ()
                );
                player.sendSystemMessage(Component.literal(
                        "§e[墓碑保护] §f检测到 §c" + ctx.reason.labelZh()
                                + " §f死亡，已将你的墓碑安全放置在重生点附近：§a"
                                + p.getX() + ", " + p.getY() + ", " + p.getZ()
                                + " §7(" + dimLabel + ")"
                ));
            }
        } catch (Throwable t) {
            LOGGER.warn("[GravesVoidLavaRespawn] Error sending redirect notice: {}", t.toString());
        }
    }

    private static final class ResolvedTarget {
        final ServerLevel level;
        final GraveUtils.BlockCheckResult result;

        ResolvedTarget(ServerLevel level, GraveUtils.BlockCheckResult result) {
            this.level = level;
            this.result = result;
        }
    }

    private static ResolvedTarget resolveRespawnGravePosition(ServerPlayer player, ServerLevel deathLevel) {
        MinecraftServer server = deathLevel.getServer();
        ServerLevel overworld = server.overworld();
        BlockPos worldSpawn = clampY(overworld, player.adjustSpawnLocation(overworld, overworld.getRespawnData().pos()));

        ServerLevel respawnLevel = null;
        BlockPos respawnPos = null;
        try {
            // pass false so RespawnAnchor charges are NOT consumed during grave placement lookup
            TeleportTransition transition =
                    player.findRespawnPositionAndUseSpawnBlock(false, TeleportTransition.DO_NOTHING);
            if (transition != null && transition.newLevel() != null && transition.position() != null) {
                respawnLevel = transition.newLevel();
                respawnPos = clampY(respawnLevel, BlockPos.containing(transition.position()));
            }
        } catch (Throwable t) {
            LOGGER.warn("[GravesVoidLavaRespawn] Respawn lookup failed for {}, using overworld spawn: {}",
                    player.getScoreboardName(), t.toString());
        }

        if (respawnLevel == null || respawnPos == null) {
            respawnLevel = overworld;
            respawnPos = worldSpawn;
        }

        Config config = ConfigManager.getConfig();
        int searchRadius = 16;
        boolean replaceAny = false;
        if (config != null && config.placement != null) {
            searchRadius = Math.max(config.placement.maxPlacementDistance, 16);
            replaceAny = config.placement.replaceAnyBlock;
        }

        // Tier 1: Search around player's actual respawn point (bed / respawn anchor / world spawn)
        // Call the 6-arg overload directly to avoid re-entering our 5-arg Mixin hook.
        GraveUtils.BlockCheckResult tier1 = GraveUtils.findGravePosition(
                player.nameAndId(), player, respawnLevel, respawnPos, searchRadius, replaceAny);
        if (isUsableNonLavaResult(respawnLevel, tier1)) {
            return new ResolvedTarget(respawnLevel, tier1);
        }

        // Tier 2: Fallback to Overworld shared world spawn if personal respawn area was full/obstructed
        if (respawnLevel != overworld || !respawnPos.equals(worldSpawn)) {
            GraveUtils.BlockCheckResult tier2 = GraveUtils.findGravePosition(
                    player.nameAndId(), player, overworld, worldSpawn, 24, replaceAny);
            if (isUsableNonLavaResult(overworld, tier2)) {
                return new ResolvedTarget(overworld, tier2);
            }
        }

        // Tier 3: Guaranteed vertical air/replaceable scan at respawn (then world spawn) so items NEVER vanish
        BlockPos emergencyPos = findEmergencyAirAbove(respawnLevel, respawnPos);
        if (emergencyPos != null) {
            return new ResolvedTarget(
                    respawnLevel,
                    new GraveUtils.BlockCheckResult(emergencyPos, GraveUtils.BlockResult.ALLOW)
            );
        }
        BlockPos emergencySpawnPos = findEmergencyAirAbove(overworld, worldSpawn);
        if (emergencySpawnPos != null) {
            return new ResolvedTarget(
                    overworld,
                    new GraveUtils.BlockCheckResult(emergencySpawnPos, GraveUtils.BlockResult.ALLOW)
            );
        }
        return null;
    }

    private static boolean isUsableNonLavaResult(ServerLevel level, GraveUtils.BlockCheckResult res) {
        if (res == null || res.pos() == null || res.result() == null || !res.result().canCreate()) {
            return false;
        }
        BlockPos pos = res.pos();
        if (pos.getY() < level.getMinY() || pos.getY() >= level.getMaxY()) {
            return false;
        }
        return level.getBlockState(pos).getBlock() != Blocks.LAVA;
    }

    private static BlockPos findEmergencyAirAbove(ServerLevel level, BlockPos origin) {
        int minY = level.getMinY();
        int maxY = level.getMaxY();
        int startY = Math.max(minY, Math.min(maxY - 1, origin.getY()));
        int x = origin.getX();
        int z = origin.getZ();
        for (int y = startY; y < maxY; y++) {
            BlockPos cand = new BlockPos(x, y, z);
            BlockState state = level.getBlockState(cand);
            if (state.getBlock() != Blocks.LAVA && (state.isAir() || GraveUtils.canReplaceState(state, false))) {
                return cand;
            }
        }
        return null;
    }

    private static BlockPos clampY(ServerLevel level, BlockPos pos) {
        int minY = level.getMinY();
        int maxY = level.getMaxY() - 1;
        int y = pos.getY();
        if (y < minY) {
            return new BlockPos(pos.getX(), minY, pos.getZ());
        }
        if (y > maxY) {
            return new BlockPos(pos.getX(), maxY, pos.getZ());
        }
        return pos;
    }

    private static String formatDimensionZh(String dimId) {
        return switch (dimId) {
            case "minecraft:overworld" -> "主世界";
            case "minecraft:the_nether" -> "下界";
            case "minecraft:the_end" -> "末地";
            default -> dimId;
        };
    }
}
