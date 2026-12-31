package com.zuretz.diagonalwindowscontinuity;

import fuzs.diagonalblocks.common.api.v2.block.type.DiagonalBlockTypes;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

public final class DiagonalGlassPaneCompat {
    private static final ConcurrentHashMap<BlockState, BlockState> APPEARANCE_CACHE = new ConcurrentHashMap<>();

    private DiagonalGlassPaneCompat() {
    }

    /**
     * Resolves a Diagonal Windows pane block back to its original non-diagonal block,
     * or returns {@code block} unchanged if it is not a converted window block.
     */
    public static Block toVanillaBlock(Block block) {
        if (block == null) {
            return null;
        }
        Block original = DiagonalBlockTypes.WINDOW.getBlockConversions().inverse().get(block);
        return original != null ? original : block;
    }

    /**
     * Maps a Diagonal Windows pane {@link BlockState} to the corresponding vanilla pane
     * {@link BlockState} (copying orthogonal connection and waterlogged properties) so
     * Continuity and any CTM resource pack match and connect it automatically.
     */
    public static BlockState toVanillaAppearance(BlockState state) {
        if (state == null) {
            return null;
        }
        BlockState cached = APPEARANCE_CACHE.get(state);
        if (cached != null) {
            return cached;
        }
        Block currentBlock = state.getBlock();
        Block vanillaBlock = toVanillaBlock(currentBlock);
        if (vanillaBlock == currentBlock) {
            return state;
        }
        BlockState mapped = vanillaBlock.withPropertiesOf(state);
        APPEARANCE_CACHE.putIfAbsent(state, mapped);
        return mapped;
    }

    /**
     * Culls touching faces between a vanilla pane/bar block and its Diagonal Windows counterpart
     * (e.g. legacy vanilla {@code minecraft:glass_pane} adjacent to {@code diagonalwindows:minecraft/glass_pane}),
     * matching vanilla {@code IronBarsBlock.skipRendering} rules.
     */
    public static boolean shouldSkipRenderingAcrossVariants(
            BlockState state, BlockState adjacentState, Direction direction) {
        if (state == null || adjacentState == null || direction == null) {
            return false;
        }
        Block blockA = state.getBlock();
        Block blockB = adjacentState.getBlock();
        if (blockA == blockB) {
            return false;
        }
        Block baseA = toVanillaBlock(blockA);
        Block baseB = toVanillaBlock(blockB);
        if (baseA != baseB) {
            return false;
        }
        boolean isHorizontal = direction.getAxis().isHorizontal();
        if (!isHorizontal) {
            return shouldSkipRenderingDecision(true, true, false, false, false);
        }
        BooleanProperty selfProp = CrossCollisionBlock.PROPERTY_BY_DIRECTION.get(direction);
        BooleanProperty adjProp = CrossCollisionBlock.PROPERTY_BY_DIRECTION.get(direction.getOpposite());
        if (selfProp == null || adjProp == null
                || !state.hasProperty(selfProp)
                || !adjacentState.hasProperty(adjProp)) {
            return false;
        }
        boolean selfConnected = state.getValue(selfProp);
        boolean adjConnected = adjacentState.getValue(adjProp);
        return shouldSkipRenderingDecision(true, true, true, selfConnected, adjConnected);
    }

    static boolean shouldSkipRenderingDecision(
            boolean distinctBlocks,
            boolean sameNormalizedBase,
            boolean isHorizontal,
            boolean selfConnected,
            boolean adjacentConnected) {
        if (!distinctBlocks || !sameNormalizedBase) {
            return false;
        }
        if (!isHorizontal) {
            return true;
        }
        return selfConnected && adjacentConnected;
    }
}
