package net.minecraft.tags;

import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;

public final class BlockTags {
    public static final TagKey<Block> MINEABLE_WITH_AXE =
            new TagKey<>(Identifier.fromNamespaceAndPath("minecraft", "mineable/axe"));
    public static final TagKey<Block> MINEABLE_WITH_HOE =
            new TagKey<>(Identifier.fromNamespaceAndPath("minecraft", "mineable/hoe"));
    public static final TagKey<Block> MINEABLE_WITH_PICKAXE =
            new TagKey<>(Identifier.fromNamespaceAndPath("minecraft", "mineable/pickaxe"));
    public static final TagKey<Block> MINEABLE_WITH_SHOVEL =
            new TagKey<>(Identifier.fromNamespaceAndPath("minecraft", "mineable/shovel"));
    public static final TagKey<Block> SWORD_EFFICIENT =
            new TagKey<>(Identifier.fromNamespaceAndPath("minecraft", "sword_efficient"));
    public static final TagKey<Block> SWORD_INSTANTLY_MINES =
            new TagKey<>(Identifier.fromNamespaceAndPath("minecraft", "sword_instantly_mines"));

    private BlockTags() {}
}
