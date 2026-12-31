package com.zuretz.blocktooltagsfix.mixin;

import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(HolderSet.Named.class)
public interface NamedHolderSetAccessor<T> {
    @Invoker("bind")
    void blockToolTagsFix$bind(List<Holder<T>> contents);
}
