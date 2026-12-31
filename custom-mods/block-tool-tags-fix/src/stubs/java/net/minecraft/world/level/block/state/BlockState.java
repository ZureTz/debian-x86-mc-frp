package net.minecraft.world.level.block.state;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.BlockGetter;

public class BlockState {
    private final float destroySpeed;
    private final boolean requiresCorrectToolForDrops;
    private final Optional<ResourceKey<?>> sounds;

    public BlockState(float destroySpeed, boolean requiresCorrectToolForDrops, String soundPath) {
        this.destroySpeed = destroySpeed;
        this.requiresCorrectToolForDrops = requiresCorrectToolForDrops;
        this.sounds = (soundPath == null || soundPath.isEmpty())
                ? Optional.empty()
                : Optional.of(new ResourceKey<>(Identifier.fromNamespaceAndPath("minecraft", soundPath)));
    }

    public float getDestroySpeed(BlockGetter level, BlockPos pos) {
        return this.destroySpeed;
    }

    public boolean requiresCorrectToolForDrops() {
        return this.requiresCorrectToolForDrops;
    }

    public Optional<ResourceKey<?>> getSounds() {
        return this.sounds;
    }
}
