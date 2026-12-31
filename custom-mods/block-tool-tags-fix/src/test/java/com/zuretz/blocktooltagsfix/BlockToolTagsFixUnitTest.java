package com.zuretz.blocktooltagsfix;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public final class BlockToolTagsFixUnitTest {
    public static void main(String[] args) {
        testConvertedSourceIdParsing();
        testFallbackToolCategoryInference();
        testEndToEndSynchronizerWithMultiHopAndNetworkSets();
        System.out.println("BlockToolTagsFixUnitTest: ALL TESTS PASSED!");
    }

    private static void testConvertedSourceIdParsing() {
        assertEquals(
                Identifier.fromNamespaceAndPath("minecraft", "enchanting_table"),
                BlockToolInference.tryParseConvertedSourceId(
                        Identifier.fromNamespaceAndPath("easymagic", "minecraft/enchanting_table")),
                "EasyMagic enchanting table ID");
        assertEquals(
                Identifier.fromNamespaceAndPath("minecraft", "anvil"),
                BlockToolInference.tryParseConvertedSourceId(
                        Identifier.fromNamespaceAndPath("easyanvils", "minecraft/anvil")),
                "EasyAnvils anvil ID");
        assertEquals(
                Identifier.fromNamespaceAndPath("beautify", "botanist_workbench"),
                BlockToolInference.tryParseConvertedSourceId(
                        Identifier.fromNamespaceAndPath("visualworkbench", "beautify/botanist_workbench")),
                "Modded converted ID");
        assertTrue(
                BlockToolInference.tryParseConvertedSourceId(
                        Identifier.fromNamespaceAndPath("minecraft", "stone")) == null,
                "Vanilla block must return null");
        assertTrue(
                BlockToolInference.tryParseConvertedSourceId(
                        Identifier.fromNamespaceAndPath("skniro_furniture", "oak_planks_oven")) == null,
                "Normal modded block without slash must return null");
    }

    private static void testFallbackToolCategoryInference() {
        assertEquals(
                BlockToolInference.ToolCategory.PICKAXE,
                BlockToolInference.inferFallbackCategory("mystery_machine", true, 3.5f, "glass"),
                "requiresCorrectToolForDrops=true must always receive a harvestable category");
        assertEquals(
                BlockToolInference.ToolCategory.AXE,
                BlockToolInference.inferFallbackCategory("hard_table", true, 2.5f, "wood"),
                "requiresCorrectToolForDrops=true + wood -> AXE");
        assertEquals(
                BlockToolInference.ToolCategory.AXE,
                BlockToolInference.inferFallbackCategory("oak_planks_oven", false, 2.0f, "wood"),
                "Skniro wooden furniture -> AXE");
        assertEquals(
                BlockToolInference.ToolCategory.AXE,
                BlockToolInference.inferFallbackCategory("wooden_lamp_green", false, 0.75f, "lantern"),
                "NightLights wooden_lamp -> AXE");
        assertEquals(
                BlockToolInference.ToolCategory.PICKAXE,
                BlockToolInference.inferFallbackCategory("modern_light_1", false, 0.75f, "lantern"),
                "NightLights metal/lantern lamp -> PICKAXE");
        assertTrue(
                BlockToolInference.inferFallbackCategory("oak_white_cushion", false, 0.8f, "wool") == null,
                "Wool cushions must remain untagged");
        assertTrue(
                BlockToolInference.inferFallbackCategory("glass_jar", false, 1.0f, "glass") == null,
                "Non-requiresTool glass must remain untagged");
        assertTrue(
                BlockToolInference.inferFallbackCategory("bookstack", false, 0.2f, "wood") == null,
                "Fragile <0.5f decorations must remain untagged");
    }

    private static void testEndToEndSynchronizerWithMultiHopAndNetworkSets() {
        MappedRegistry<Block> reg = (MappedRegistry<Block>) BuiltInRegistries.BLOCK;
        TagKey<Block> needsDiamond = new TagKey<>(Identifier.fromNamespaceAndPath("minecraft", "needs_diamond_tool"));

        Holder.Reference<Block> vanillaEnchantTable = register(reg, "minecraft", "enchanting_table", 5.0f, true, "stone");
        Holder.Reference<Block> easyMagicEnchantTable = register(reg, "easymagic", "minecraft/enchanting_table", 5.0f, true, "stone");
        Holder.Reference<Block> skniroMapleFence = register(reg, "skniro_furniture", "maple_fence", 2.0f, false, "wood");
        Holder.Reference<Block> diagonalMapleFence = register(reg, "diagonalfences", "skniro_furniture/maple_fence", 2.0f, false, "wood");
        Holder.Reference<Block> skniroWoolCushion = register(reg, "skniro_furniture", "oak_white_cushion", 0.8f, false, "wool");

        bindInitialTag(reg, BlockTags.MINEABLE_WITH_PICKAXE, List.of(vanillaEnchantTable));
        bindInitialTag(reg, needsDiamond, List.of(vanillaEnchantTable));
        bindInitialTag(reg, BlockTags.MINEABLE_WITH_AXE, List.of());
        bindInitialTag(reg, BlockTags.MINEABLE_WITH_SHOVEL, List.of());
        bindInitialTag(reg, BlockTags.MINEABLE_WITH_HOE, List.of());

        BlockToolTagSynchronizer.onRefreshTagsInHolders(reg);

        // 1. Converted enchanting table inherits exact tags in both Holder.Reference and HolderSet.Named
        Set<TagKey<Block>> srcTags = vanillaEnchantTable.tags().collect(Collectors.toSet());
        Set<TagKey<Block>> dstTags = easyMagicEnchantTable.tags().collect(Collectors.toSet());
        assertEquals(srcTags, dstTags, "Converted enchanting table tags must match source 100%");
        assertTrue(dstTags.contains(BlockTags.MINEABLE_WITH_PICKAXE), "Pickaxe tag bound on Holder.Reference");
        assertTrue(dstTags.contains(needsDiamond), "Tier tag bound on Holder.Reference");
        assertTrue(namedSetContains(reg.get(BlockTags.MINEABLE_WITH_PICKAXE).orElseThrow(), easyMagicEnchantTable),
                "HolderSet.Named(mineable/pickaxe) must contain converted enchanting table for network sync");

        // 2. Untagged modded fence repaired in Stage 1 AND propagated in Stage 2 to diagonal fence!
        assertTrue(skniroMapleFence.is(BlockTags.MINEABLE_WITH_AXE), "Untagged modded fence repaired with axe tag");
        assertTrue(diagonalMapleFence.is(BlockTags.MINEABLE_WITH_AXE), "Chained diagonal modded fence inherits axe tag");
        assertTrue(namedSetContains(reg.get(BlockTags.MINEABLE_WITH_AXE).orElseThrow(), diagonalMapleFence),
                "HolderSet.Named(mineable/axe) must contain chained diagonal fence");

        // 3. Wool cushion untouched
        assertEquals(0L, skniroWoolCushion.tags().count(), "Wool cushion must have 0 tool tags");
    }

    private static Holder.Reference<Block> register(
            MappedRegistry<Block> reg, String ns, String path, float speed, boolean reqTool, String sound) {
        Identifier id = Identifier.fromNamespaceAndPath(ns, path);
        Holder.Reference<Block> ref = new Holder.Reference<>(
                new ResourceKey<>(id), new Block(new BlockState(speed, reqTool, sound)));
        reg.putStubElement(id, ref);
        return ref;
    }

    private static void bindInitialTag(
            MappedRegistry<Block> reg, TagKey<Block> tag, List<Holder.Reference<Block>> refs) {
        List<Holder<Block>> holders = new ArrayList<>(refs);
        reg.putStubTag(tag, holders);
        for (Holder.Reference<Block> r : refs) {
            List<TagKey<Block>> next = new ArrayList<>(r.tags().toList());
            if (!next.contains(tag)) {
                next.add(tag);
            }
            try {
                var m = Holder.Reference.class.getDeclaredMethod("bindTags", java.util.Collection.class);
                m.setAccessible(true);
                m.invoke(r, next);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        }
    }

    private static boolean namedSetContains(HolderSet.Named<Block> set, Holder<Block> target) {
        for (Holder<Block> h : set) {
            if (h == target) {
                return true;
            }
        }
        return false;
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Assertion failed: " + msg);
        }
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(msg + " — expected <" + expected + "> but got <" + actual + ">");
        }
    }
}
