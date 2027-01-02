package net.minecraft.world.damagesource;

import net.minecraft.resources.ResourceKey;

public interface DamageTypes {
    ResourceKey<DamageType> IN_FIRE = new ResourceKey<>();
    ResourceKey<DamageType> ON_FIRE = new ResourceKey<>();
    ResourceKey<DamageType> LAVA = new ResourceKey<>();
    ResourceKey<DamageType> FELL_OUT_OF_WORLD = new ResourceKey<>();
}
