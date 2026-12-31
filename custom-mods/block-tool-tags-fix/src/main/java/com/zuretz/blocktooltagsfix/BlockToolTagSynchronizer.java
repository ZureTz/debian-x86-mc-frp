package com.zuretz.blocktooltagsfix;

import com.zuretz.blocktooltagsfix.mixin.HolderReferenceAccessor;
import com.zuretz.blocktooltagsfix.mixin.NamedHolderSetAccessor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Dual-side (Server + Client) synchronizer invoked immediately at the end of
 * {@code MappedRegistry.refreshTagsInHolders()} on {@link BuiltInRegistries#BLOCK}.
 *
 * Fixes two critical Minecraft 26.4.1 modded multiplayer bugs:
 * 1) Block-converting mods (Easy Anvils, Easy Magic, Visual Workbench, Diagonal Fences, Diagonal Walls,
 *    Diagonal Windows) ship zero static JSON mineable tags and only mutate {@code Holder.Reference.tags}
 *    without updating {@code MappedRegistry}'s {@code HolderSet.Named} contents, omitting all converted
 *    blocks from {@code TagNetworkSerialization} on Dedicated Servers.
 * 2) On Clients with Roughly Enough Items (REI 26.4.x), REI's background local-recipe fallback calls
 *    {@code TagLoader.loadTagsForRegistry(..., BuiltInRegistries.BLOCK)} ~1s after login without firing
 *    {@code CommonLifecycleEvents.TAGS_LOADED}, wiping all runtime-copied tags on converted blocks back
 *    to empty and causing tools to mine at hand speed (and blocks with {@code requiresCorrectToolForDrops}
 *    like Enchanting Tables, Anvils, Stone Walls, and Iron Bars to vanish when broken).
 */
public final class BlockToolTagSynchronizer {
    private static final Logger LOGGER = LoggerFactory.getLogger("block_tool_tags_fix");
    private static final Object SYNC_LOCK = new Object();
    private static final ThreadLocal<Boolean> REENTRANT_GUARD = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final AtomicBoolean LOGGED_INITIAL_SUMMARY = new AtomicBoolean(false);

    private static final List<String> FUZS_CONVERSION_HANDLERS = List.of(
            "fuzs.easyanvils.common.handler.BlockConversionHandler",
            "fuzs.easymagic.common.handler.BlockConversionHandler",
            "fuzs.visualworkbench.common.handler.BlockConversionHandler");

    private BlockToolTagSynchronizer() {
    }

    public static void onRefreshTagsInHolders(MappedRegistry<?> rawRegistry) {
        if ((Object) rawRegistry != BuiltInRegistries.BLOCK) {
            return;
        }
        if (Boolean.TRUE.equals(REENTRANT_GUARD.get())) {
            return;
        }
        synchronized (SYNC_LOCK) {
            REENTRANT_GUARD.set(Boolean.TRUE);
            try {
                @SuppressWarnings("unchecked")
                MappedRegistry<Block> blockRegistry = (MappedRegistry<Block>) rawRegistry;
                synchronizeBlockTags(blockRegistry);
            } catch (Throwable t) {
                LOGGER.error("Unexpected error synchronizing modded block tool tags", t);
            } finally {
                REENTRANT_GUARD.set(Boolean.FALSE);
            }
        }
    }

    private static void synchronizeBlockTags(MappedRegistry<Block> registry) {
        Optional<HolderSet.Named<Block>> pickaxeOpt = registry.get(BlockTags.MINEABLE_WITH_PICKAXE);
        if (pickaxeOpt.isEmpty() || !pickaxeOpt.get().isBound() || pickaxeOpt.get().size() == 0) {
            return;
        }

        List<Holder.Reference<Block>> allBlockRefs = registry.listElements().toList();
        if (allBlockRefs.isEmpty()) {
            return;
        }

        // 1. Discover all convertedBlock -> sourceBlock relationships
        Map<Block, Block> convertedToSource = discoverBlockConversions(registry, allBlockRefs);

        // 2. Snapshot current bound tags per Holder.Reference<Block>
        Map<Block, Holder.Reference<Block>> refByBlock = new IdentityHashMap<>(allBlockRefs.size());
        Map<Holder.Reference<Block>, LinkedHashSet<TagKey<Block>>> holderTags =
                new IdentityHashMap<>(allBlockRefs.size());
        for (Holder.Reference<Block> ref : allBlockRefs) {
            refByBlock.put(ref.value(), ref);
            LinkedHashSet<TagKey<Block>> set = new LinkedHashSet<>();
            ref.tags().forEach(set::add);
            holderTags.put(ref, set);
        }

        Map<TagKey<Block>, LinkedHashSet<Holder<Block>>> modifiedTagMembers = new HashMap<>();
        Set<TagKey<Block>> dirtyTags = new HashSet<>();
        Set<Holder.Reference<Block>> dirtyHolders = Collections.newSetFromMap(new IdentityHashMap<>());

        // 3. Stage 1: Repair untagged NON-converted modded blocks (e.g. Skniro's Furniture wood blocks,
        //    Night Lights lamps, or any modded block with requiresCorrectToolForDrops=true and no mineable tag).
        int repairedOriginalBlocks = 0;
        for (Holder.Reference<Block> ref : allBlockRefs) {
            Identifier id = ref.key().identifier();
            if ("minecraft".equals(id.getNamespace())) {
                continue;
            }
            Block block = ref.value();
            if (convertedToSource.containsKey(block)) {
                continue;
            }
            LinkedHashSet<TagKey<Block>> tags = holderTags.get(ref);
            if (hasAnyMiningToolTag(tags)) {
                continue;
            }

            BlockState state = block.defaultBlockState();
            float destroySpeed = safeDestroySpeed(state);
            if (destroySpeed <= 0.0f) {
                continue;
            }
            String soundPath = state.getSounds()
                    .map(k -> k.identifier().getPath())
                    .orElse("");
            BlockToolInference.ToolCategory category = BlockToolInference.inferFallbackCategory(
                    id.getPath(),
                    state.requiresCorrectToolForDrops(),
                    destroySpeed,
                    soundPath);
            if (category == null) {
                continue;
            }
            TagKey<Block> targetTag = toVanillaMineableTag(category);
            if (addHolderToTag(registry, modifiedTagMembers, dirtyTags, holderTags, dirtyHolders, ref, targetTag)) {
                repairedOriginalBlocks++;
            }
        }

        // 4. Stage 2: Propagate ALL tags from sourceBlock -> convertedBlock (iterated for multi-hop chains).
        //    Guarantees Objects.equals(sourceTags, convertedTags) == true so PuzzlesLib's
        //    BlockConversionHelper.copyBoundTags(from, to) succeeds cleanly on both patched and unpatched peers.
        Set<Block> updatedConvertedBlocks = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int pass = 0; pass < 4; pass++) {
            boolean anyPassChange = false;
            for (Map.Entry<Block, Block> entry : convertedToSource.entrySet()) {
                Block converted = entry.getKey();
                Block source = entry.getValue();
                if (converted == null || source == null || converted == source) {
                    continue;
                }
                Holder.Reference<Block> srcRef = refByBlock.get(source);
                Holder.Reference<Block> dstRef = refByBlock.get(converted);
                if (srcRef == null || dstRef == null) {
                    continue;
                }
                LinkedHashSet<TagKey<Block>> srcTags = holderTags.get(srcRef);
                LinkedHashSet<TagKey<Block>> dstTags = holderTags.get(dstRef);
                if (srcTags == null || dstTags == null) {
                    continue;
                }

                // Remove any stray tag on dst that is absent on src so TagSets match 100%
                if (!srcTags.containsAll(dstTags)) {
                    for (TagKey<Block> existing : List.copyOf(dstTags)) {
                        if (!srcTags.contains(existing)) {
                            removeHolderFromTag(
                                    registry, modifiedTagMembers, dirtyTags, holderTags, dirtyHolders, dstRef, existing);
                            anyPassChange = true;
                            updatedConvertedBlocks.add(converted);
                        }
                    }
                }

                for (TagKey<Block> tagKey : srcTags) {
                    if (!dstTags.contains(tagKey)) {
                        if (addHolderToTag(
                                registry, modifiedTagMembers, dirtyTags, holderTags, dirtyHolders, dstRef, tagKey)) {
                            anyPassChange = true;
                            updatedConvertedBlocks.add(converted);
                        }
                    }
                }
            }
            if (!anyPassChange) {
                break;
            }
        }

        if (dirtyTags.isEmpty() && dirtyHolders.isEmpty()) {
            return;
        }

        // 5. Commit updated HolderSet.Named contents (used by Dedicated Server TagNetworkSerialization)
        //    and updated Holder.Reference bound tags (used by Tool.getMiningSpeed & Tool.isCorrectForDrops).
        for (TagKey<Block> tagKey : dirtyTags) {
            Optional<HolderSet.Named<Block>> namedOpt = registry.get(tagKey);
            LinkedHashSet<Holder<Block>> members = modifiedTagMembers.get(tagKey);
            if (namedOpt.isPresent() && members != null) {
                bindNamedSet(namedOpt.get(), List.copyOf(members));
            }
        }
        for (Holder.Reference<Block> ref : dirtyHolders) {
            LinkedHashSet<TagKey<Block>> tags = holderTags.get(ref);
            if (tags != null) {
                bindHolderTags(ref, tags);
            }
        }

        if (LOGGED_INITIAL_SUMMARY.compareAndSet(false, true)) {
            LOGGER.info(
                    "Synchronized block tool tags: propagated tags to {} converted blocks, repaired {} untagged modded blocks ({} block tags updated).",
                    updatedConvertedBlocks.size(),
                    repairedOriginalBlocks,
                    dirtyTags.size());
        } else {
            LOGGER.debug(
                    "Re-synchronized block tool tags after tag reload: {} converted blocks, {} untagged modded blocks ({} tags).",
                    updatedConvertedBlocks.size(),
                    repairedOriginalBlocks,
                    dirtyTags.size());
        }
    }

    private static Map<Block, Block> discoverBlockConversions(
            MappedRegistry<Block> registry,
            List<Holder.Reference<Block>> allBlockRefs) {
        Map<Block, Block> convertedToSource = new IdentityHashMap<>();

        // A) Query Fuzs BlockConversionHandler BiMaps if loaded
        for (String clsName : FUZS_CONVERSION_HANDLERS) {
            try {
                Class<?> cls = Class.forName(clsName, false, BlockToolTagSynchronizer.class.getClassLoader());
                Method m = cls.getMethod("getBlockConversions");
                Object mapObj = m.invoke(null);
                if (mapObj instanceof Map<?, ?> map) {
                    for (Map.Entry<?, ?> e : map.entrySet()) {
                        if (e.getKey() instanceof Block src && e.getValue() instanceof Block dst && src != dst) {
                            convertedToSource.putIfAbsent(dst, src);
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        // B) Query DiagonalBlocks DiagonalBlockType.TYPES -> getBlockConversions() if loaded
        try {
            Class<?> dbtClass = Class.forName(
                    "fuzs.diagonalblocks.common.api.v2.block.type.DiagonalBlockType",
                    false,
                    BlockToolTagSynchronizer.class.getClassLoader());
            Field typesField = dbtClass.getField("TYPES");
            Method getConvMethod = dbtClass.getMethod("getBlockConversions");
            Object typesObj = typesField.get(null);
            if (typesObj instanceof Iterable<?> types) {
                for (Object type : types) {
                    Object mapObj = getConvMethod.invoke(type);
                    if (mapObj instanceof Map<?, ?> map) {
                        for (Map.Entry<?, ?> e : map.entrySet()) {
                            if (e.getKey() instanceof Block src && e.getValue() instanceof Block dst && src != dst) {
                                convertedToSource.putIfAbsent(dst, src);
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        // C) Universal <wrapper_ns>:<source_ns>/<source_path> ID pattern matching across all registered blocks
        for (Holder.Reference<Block> ref : allBlockRefs) {
            Block block = ref.value();
            if (convertedToSource.containsKey(block)) {
                continue;
            }
            Identifier sourceId = BlockToolInference.tryParseConvertedSourceId(ref.key().identifier());
            if (sourceId == null) {
                continue;
            }
            Optional<Holder.Reference<Block>> srcOpt = registry.get(sourceId);
            if (srcOpt.isPresent() && srcOpt.get().value() != block) {
                convertedToSource.put(block, srcOpt.get().value());
            }
        }

        return convertedToSource;
    }

    private static boolean hasAnyMiningToolTag(Set<TagKey<Block>> tags) {
        return tags.contains(BlockTags.MINEABLE_WITH_PICKAXE)
                || tags.contains(BlockTags.MINEABLE_WITH_AXE)
                || tags.contains(BlockTags.MINEABLE_WITH_SHOVEL)
                || tags.contains(BlockTags.MINEABLE_WITH_HOE)
                || tags.contains(BlockTags.SWORD_EFFICIENT)
                || tags.contains(BlockTags.SWORD_INSTANTLY_MINES);
    }

    private static TagKey<Block> toVanillaMineableTag(BlockToolInference.ToolCategory category) {
        return switch (category) {
            case PICKAXE -> BlockTags.MINEABLE_WITH_PICKAXE;
            case AXE -> BlockTags.MINEABLE_WITH_AXE;
            case SHOVEL -> BlockTags.MINEABLE_WITH_SHOVEL;
            case HOE -> BlockTags.MINEABLE_WITH_HOE;
        };
    }

    private static float safeDestroySpeed(BlockState state) {
        try {
            return state.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } catch (Throwable ignored) {
            return 0.0f;
        }
    }

    private static LinkedHashSet<Holder<Block>> getOrSnapshotTagMembers(
            HolderSet.Named<Block> namedSet,
            TagKey<Block> tagKey,
            Map<TagKey<Block>, LinkedHashSet<Holder<Block>>> modifiedTagMembers) {
        LinkedHashSet<Holder<Block>> existing = modifiedTagMembers.get(tagKey);
        if (existing != null) {
            return existing;
        }
        LinkedHashSet<Holder<Block>> snapshot = new LinkedHashSet<>(namedSet.size() + 16);
        for (Holder<Block> h : namedSet) {
            snapshot.add(h);
        }
        modifiedTagMembers.put(tagKey, snapshot);
        return snapshot;
    }

    private static boolean addHolderToTag(
            MappedRegistry<Block> registry,
            Map<TagKey<Block>, LinkedHashSet<Holder<Block>>> modifiedTagMembers,
            Set<TagKey<Block>> dirtyTags,
            Map<Holder.Reference<Block>, LinkedHashSet<TagKey<Block>>> holderTags,
            Set<Holder.Reference<Block>> dirtyHolders,
            Holder.Reference<Block> ref,
            TagKey<Block> tagKey) {
        Optional<HolderSet.Named<Block>> namedOpt = registry.get(tagKey);
        if (namedOpt.isEmpty() || !namedOpt.get().isBound()) {
            return false;
        }
        boolean changed = false;
        LinkedHashSet<TagKey<Block>> hTags = holderTags.get(ref);
        if (hTags != null && hTags.add(tagKey)) {
            dirtyHolders.add(ref);
            changed = true;
        }
        LinkedHashSet<Holder<Block>> members = getOrSnapshotTagMembers(namedOpt.get(), tagKey, modifiedTagMembers);
        if (members.add(ref)) {
            dirtyTags.add(tagKey);
            changed = true;
        }
        return changed;
    }

    private static void removeHolderFromTag(
            MappedRegistry<Block> registry,
            Map<TagKey<Block>, LinkedHashSet<Holder<Block>>> modifiedTagMembers,
            Set<TagKey<Block>> dirtyTags,
            Map<Holder.Reference<Block>, LinkedHashSet<TagKey<Block>>> holderTags,
            Set<Holder.Reference<Block>> dirtyHolders,
            Holder.Reference<Block> ref,
            TagKey<Block> tagKey) {
        LinkedHashSet<TagKey<Block>> hTags = holderTags.get(ref);
        if (hTags != null && hTags.remove(tagKey)) {
            dirtyHolders.add(ref);
        }
        Optional<HolderSet.Named<Block>> namedOpt = registry.get(tagKey);
        if (namedOpt.isPresent() && namedOpt.get().isBound()) {
            LinkedHashSet<Holder<Block>> members = getOrSnapshotTagMembers(namedOpt.get(), tagKey, modifiedTagMembers);
            if (members.remove(ref)) {
                dirtyTags.add(tagKey);
            }
        }
    }

    private static void bindNamedSet(HolderSet.Named<Block> namedSet, List<Holder<Block>> contents) {
        if ((Object) namedSet instanceof NamedHolderSetAccessor<?> accessor) {
            @SuppressWarnings("unchecked")
            NamedHolderSetAccessor<Block> typed = (NamedHolderSetAccessor<Block>) accessor;
            typed.blockToolTagsFix$bind(contents);
            return;
        }
        try {
            Method m = HolderSet.Named.class.getDeclaredMethod("bind", List.class);
            m.setAccessible(true);
            m.invoke(namedSet, contents);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("Failed to invoke HolderSet.Named.bind", e);
        }
    }

    private static void bindHolderTags(Holder.Reference<Block> ref, Collection<TagKey<Block>> tags) {
        if ((Object) ref instanceof HolderReferenceAccessor<?> accessor) {
            @SuppressWarnings("unchecked")
            HolderReferenceAccessor<Block> typed = (HolderReferenceAccessor<Block>) accessor;
            typed.blockToolTagsFix$bindTags(tags);
            return;
        }
        try {
            Method m = Holder.Reference.class.getDeclaredMethod("bindTags", Collection.class);
            m.setAccessible(true);
            m.invoke(ref, tags);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("Failed to invoke Holder.Reference.bindTags", e);
        }
    }
}
