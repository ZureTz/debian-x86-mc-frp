package net.minecraft.server.level;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.portal.TeleportTransition;

public class ServerPlayer {
    public ServerLevel level() {
        throw new AssertionError("stub");
    }

    public BlockPos blockPosition() {
        throw new AssertionError("stub");
    }

    public final double getY() {
        throw new AssertionError("stub");
    }

    public boolean isInLava() {
        throw new AssertionError("stub");
    }

    public String getScoreboardName() {
        throw new AssertionError("stub");
    }

    public NameAndId nameAndId() {
        throw new AssertionError("stub");
    }

    public BlockPos adjustSpawnLocation(ServerLevel level, BlockPos pos) {
        throw new AssertionError("stub");
    }

    public TeleportTransition findRespawnPositionAndUseSpawnBlock(
            boolean useCharge,
            TeleportTransition.PostTeleportTransition postTeleportTransition
    ) {
        throw new AssertionError("stub");
    }

    public void sendSystemMessage(Component component) {
        throw new AssertionError("stub");
    }
}
