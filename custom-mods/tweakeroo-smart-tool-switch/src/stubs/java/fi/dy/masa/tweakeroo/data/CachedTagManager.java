package fi.dy.masa.tweakeroo.data;

import net.minecraft.world.level.block.state.BlockState;

public class CachedTagManager {
    public static boolean isNeedsShears(BlockState state) {
        return false;
    }

    public static boolean isNeedsSilkTouch(BlockState state) {
        return false;
    }

    public static boolean isSilkTouchOverride(BlockState state) {
        return false;
    }
}
