package fuzs.diagonalblocks.common.api.v2.block.type;

import com.google.common.collect.BiMap;
import net.minecraft.world.level.block.Block;

public interface DiagonalBlockType {
    BiMap<Block, Block> getBlockConversions();
}
