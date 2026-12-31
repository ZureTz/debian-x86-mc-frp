package net.minecraft.core.registries;

import net.minecraft.core.DefaultedRegistry;
import net.minecraft.core.MappedRegistry;
import net.minecraft.world.level.block.Block;

public final class BuiltInRegistries {
    public static final DefaultedRegistry<Block> BLOCK = new MappedRegistry<>();

    private BuiltInRegistries() {}
}
