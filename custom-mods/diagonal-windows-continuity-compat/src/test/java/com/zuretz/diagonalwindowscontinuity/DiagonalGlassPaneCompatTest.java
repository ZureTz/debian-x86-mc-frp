package com.zuretz.diagonalwindowscontinuity;

import com.zuretz.diagonalwindowscontinuity.mixin.DiagonalGlassPaneBlockMixin;
import com.zuretz.diagonalwindowscontinuity.mixin.IronBarsBlockMixin;
import fuzs.diagonalblocks.common.api.v2.block.DiagonalGlassPaneBlock;
import java.lang.reflect.Method;
import net.fabricmc.fabric.api.block.v1.FabricBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;

public final class DiagonalGlassPaneCompatTest {
    public static void main(String[] args) throws Exception {
        testCullingTruthTable();
        testNullSafety();
        testMixinSignaturesMatchTargets();
        System.out.println("DiagonalGlassPaneCompatTest: ALL PASSED");
    }

    private static void testCullingTruthTable() {
        // Same block must defer to vanilla fast path
        assertFalse(DiagonalGlassPaneCompat.shouldSkipRenderingDecision(false, true, false, true, true));
        assertFalse(DiagonalGlassPaneCompat.shouldSkipRenderingDecision(false, true, true, true, true));

        // Different normalized base blocks (e.g. white pane vs red pane, or glass vs iron bars) must never cull
        assertFalse(DiagonalGlassPaneCompat.shouldSkipRenderingDecision(true, false, false, true, true));
        assertFalse(DiagonalGlassPaneCompat.shouldSkipRenderingDecision(true, false, true, true, true));

        // Vertical stacking between vanilla and diagonal variants of the same block must cull
        assertTrue(DiagonalGlassPaneCompat.shouldSkipRenderingDecision(true, true, false, false, false));

        // Horizontal adjacency culls only when both arms connect toward each other
        assertTrue(DiagonalGlassPaneCompat.shouldSkipRenderingDecision(true, true, true, true, true));
        assertFalse(DiagonalGlassPaneCompat.shouldSkipRenderingDecision(true, true, true, true, false));
        assertFalse(DiagonalGlassPaneCompat.shouldSkipRenderingDecision(true, true, true, false, true));
        assertFalse(DiagonalGlassPaneCompat.shouldSkipRenderingDecision(true, true, true, false, false));
    }

    private static void testNullSafety() {
        if (DiagonalGlassPaneCompat.toVanillaBlock(null) != null) {
            throw new AssertionError("Expected null for null block");
        }
        if (DiagonalGlassPaneCompat.toVanillaAppearance(null) != null) {
            throw new AssertionError("Expected null for null state");
        }
        assertFalse(DiagonalGlassPaneCompat.shouldSkipRenderingAcrossVariants(null, null, Direction.NORTH));
    }

    private static void testMixinSignaturesMatchTargets() throws Exception {
        // Verify DiagonalGlassPaneBlockMixin implements FabricBlock and has exact getAppearance signature
        if (!FabricBlock.class.isAssignableFrom(DiagonalGlassPaneBlockMixin.class)) {
            throw new AssertionError("DiagonalGlassPaneBlockMixin must implement FabricBlock");
        }
        Method fabricGetAppearance = FabricBlock.class.getMethod(
                "getAppearance",
                BlockState.class,
                BlockAndLightGetter.class,
                BlockPos.class,
                Direction.class,
                BlockState.class,
                BlockPos.class);
        Method mixinGetAppearance = DiagonalGlassPaneBlockMixin.class.getMethod(
                "getAppearance",
                BlockState.class,
                BlockAndLightGetter.class,
                BlockPos.class,
                Direction.class,
                BlockState.class,
                BlockPos.class);
        if (mixinGetAppearance.getReturnType() != fabricGetAppearance.getReturnType()) {
            throw new AssertionError("getAppearance return type mismatch");
        }

        // Verify target DiagonalGlassPaneBlock does NOT already declare getAppearance (so no @Overwrite conflict)
        for (Method m : DiagonalGlassPaneBlock.class.getDeclaredMethods()) {
            if (m.getName().equals("getAppearance")) {
                throw new AssertionError("Unexpected existing getAppearance on DiagonalGlassPaneBlock");
            }
        }

        // Verify target IronBarsBlock.skipRendering exists with exact parameter types
        Method skipRendering = IronBarsBlock.class.getDeclaredMethod(
                "skipRendering", BlockState.class, BlockState.class, Direction.class);
        if (skipRendering.getReturnType() != boolean.class) {
            throw new AssertionError("IronBarsBlock.skipRendering return type mismatch");
        }

        // Verify IronBarsBlockMixin resolves cleanly
        IronBarsBlockMixin.class.getDeclaredMethods();

        // Verify MixinPlugin instantiates cleanly
        DiagonalContinuityMixinPlugin plugin = new DiagonalContinuityMixinPlugin();
        if (plugin.getRefMapperConfig() != null || plugin.getMixins() != null) {
            throw new AssertionError("Unexpected plugin defaults");
        }
    }

    private static void assertTrue(boolean v) {
        if (!v) {
            throw new AssertionError("Expected true");
        }
    }

    private static void assertFalse(boolean v) {
        if (v) {
            throw new AssertionError("Expected false");
        }
    }
}
