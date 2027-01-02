package eu.pb4.graves.other;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.block.state.BlockState;

public class GraveUtils {
    public enum BlockResult {
        ALLOW,
        BLOCK,
        BLOCK_CLAIM,
        BLOCK_FLUID;

        public boolean canCreate() {
            throw new AssertionError("stub");
        }
    }

    public record BlockCheckResult(BlockPos pos, BlockResult result) {}

    public static BlockCheckResult findGravePosition(
            NameAndId nameAndId,
            ServerPlayer player,
            ServerLevel world,
            BlockPos blockPos,
            int maxDistance,
            boolean replaceAnyBlock
    ) {
        throw new AssertionError("stub");
    }

    public static boolean canReplaceState(BlockState state, boolean replaceAny) {
        throw new AssertionError("stub");
    }
}
