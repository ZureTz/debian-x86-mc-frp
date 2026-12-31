package net.minecraft.world.level.block;

import java.util.Map;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

public class CrossCollisionBlock extends Block {
    public static final Map<Direction, BooleanProperty> PROPERTY_BY_DIRECTION = Map.of();
}
