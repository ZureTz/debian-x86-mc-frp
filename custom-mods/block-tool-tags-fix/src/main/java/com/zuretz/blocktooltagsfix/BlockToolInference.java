package com.zuretz.blocktooltagsfix;

import java.util.Locale;
import java.util.Set;
import net.minecraft.resources.Identifier;

/**
 * Pure, side-independent helper logic for:
 * 1) Parsing converted block IDs of the form {@code <wrapper_mod>:<source_namespace>/<source_path>}
 *    (used by Easy Anvils, Easy Magic, Visual Workbench, Diagonal Fences, Diagonal Walls, Diagonal Windows, etc.).
 * 2) Inferring safe fallback mineable tool categories for untagged modded blocks based on
 *    {@code requiresCorrectToolForDrops}, {@code destroySpeed}, block path hints, and MC 26.4 {@code BlockSoundSet} IDs.
 */
public final class BlockToolInference {
    public enum ToolCategory {
        PICKAXE,
        AXE,
        SHOVEL,
        HOE
    }

    private static final Set<String> WOOD_SOUNDS = Set.of(
            "wood",
            "bamboo_wood",
            "cherry_wood",
            "nether_wood",
            "stem",
            "ladder",
            "bamboo",
            "scaffolding",
            "chiseled_bookshelf",
            "shelf",
            "hanging_sign",
            "nether_wood_hanging_sign",
            "bamboo_wood_hanging_sign",
            "cherry_wood_hanging_sign",
            "mangrove_roots",
            "creaking_heart");

    private static final Set<String> SHOVEL_SOUNDS = Set.of(
            "gravel",
            "sand",
            "suspicious_sand",
            "suspicious_gravel",
            "soul_sand",
            "soul_soil",
            "mud",
            "muddy_mangrove_roots",
            "rooted_dirt",
            "snow",
            "powder_snow",
            "grass");

    private static final Set<String> HOE_SOUNDS = Set.of(
            "sponge",
            "wet_sponge",
            "wart_block",
            "shroomlight",
            "moss",
            "sculk",
            "sculk_catalyst",
            "sculk_sensor",
            "sculk_shrieker",
            "cherry_leaves",
            "azalea_leaves",
            "poplar_leaves");

    private static final Set<String> STONE_OR_METAL_SOUNDS = Set.of(
            "stone",
            "deepslate",
            "deepslate_bricks",
            "deepslate_tiles",
            "polished_deepslate",
            "metal",
            "iron",
            "copper",
            "copper_bulb",
            "copper_grate",
            "copper_golem_statue",
            "anvil",
            "lantern",
            "chain",
            "nether_bricks",
            "netherrack",
            "nether_ore",
            "nether_gold_ore",
            "netherite_block",
            "ancient_debris",
            "nylium",
            "basalt",
            "tuff",
            "tuff_bricks",
            "polished_tuff",
            "calcite",
            "dripstone_block",
            "pointed_dripstone",
            "bone_block",
            "amethyst_block",
            "amethyst_cluster",
            "small_amethyst_bud",
            "medium_amethyst_bud",
            "large_amethyst_bud",
            "gilded_blackstone",
            "lodestone",
            "heavy_core",
            "mud_bricks",
            "packed_mud",
            "resin_bricks",
            "coral_block",
            "spawner",
            "trial_spawner",
            "vault",
            "sulfur",
            "potent_sulfur",
            "sulfur_spike",
            "cinnabar",
            "chiseled_soulshale",
            "ice",
            "packed_ice",
            "blue_ice");

    private BlockToolInference() {
    }

    /**
     * Parses a converted block identifier of the form {@code <wrapper_ns>:<source_ns>/<source_path>}
     * into {@code <source_ns>:<source_path>}, or returns {@code null} if not in that form.
     */
    public static Identifier tryParseConvertedSourceId(Identifier blockId) {
        if (blockId == null || "minecraft".equals(blockId.getNamespace())) {
            return null;
        }
        String path = blockId.getPath();
        int slash = path.indexOf('/');
        if (slash <= 0 || slash + 1 >= path.length()) {
            return null;
        }
        String sourceNs = path.substring(0, slash);
        String sourcePath = path.substring(slash + 1);
        return Identifier.tryBuild(sourceNs, sourcePath);
    }

    /**
     * Infers a fallback mineable {@link ToolCategory} for a modded block that has NO mineable/* tag.
     *
     * Rules:
     * 1) Instant-break (0.0f) and unbreakable (< 0.0f) blocks are never tagged.
     * 2) If {@code requiresCorrectToolForDrops} is {@code true}, the block MUST receive a mineable tag
     *    (otherwise no tool in Minecraft can ever harvest it and breaking it destroys the block with zero drops).
     *    Defaults to {@link ToolCategory#PICKAXE} unless sound clearly indicates wood, shovel, or hoe.
     * 3) If {@code requiresCorrectToolForDrops} is {@code false}, only blocks with {@code destroySpeed >= 0.5f}
     *    and unambiguous wood or stone/metal material sounds (or explicit {@code wooden_*} block path on >= 0.5f lamps)
     *    receive an AXE or PICKAXE speedup tag — leaving Glass, Wool/Cushions, Candles, and fragile (< 0.5f)
     *    decorations untouched.
     */
    public static ToolCategory inferFallbackCategory(
            String blockPath,
            boolean requiresCorrectToolForDrops,
            float destroySpeed,
            String soundSetPath) {
        if (destroySpeed <= 0.0f || Float.isNaN(destroySpeed)) {
            return null;
        }
        String sound = soundSetPath == null ? "" : soundSetPath.toLowerCase(Locale.ROOT);
        String path = blockPath == null ? "" : blockPath.toLowerCase(Locale.ROOT);

        if (requiresCorrectToolForDrops) {
            if (WOOD_SOUNDS.contains(sound)) {
                return ToolCategory.AXE;
            }
            if (SHOVEL_SOUNDS.contains(sound)) {
                return ToolCategory.SHOVEL;
            }
            if (HOE_SOUNDS.contains(sound)) {
                return ToolCategory.HOE;
            }
            return ToolCategory.PICKAXE;
        }

        if (destroySpeed < 0.5f) {
            return null;
        }
        if ("glass".equals(sound) || "wool".equals(sound) || "candle".equals(sound)) {
            return null;
        }
        if (WOOD_SOUNDS.contains(sound) || path.startsWith("wooden_") || path.contains("_planks_") || path.contains("_wood_")) {
            return ToolCategory.AXE;
        }
        if (STONE_OR_METAL_SOUNDS.contains(sound)) {
            return ToolCategory.PICKAXE;
        }
        return null;
    }
}
