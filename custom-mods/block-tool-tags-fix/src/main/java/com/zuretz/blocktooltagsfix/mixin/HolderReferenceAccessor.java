package com.zuretz.blocktooltagsfix.mixin;

import java.util.Collection;
import net.minecraft.core.Holder;
import net.minecraft.tags.TagKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Holder.Reference.class)
public interface HolderReferenceAccessor<T> {
    @Invoker("bindTags")
    void blockToolTagsFix$bindTags(Collection<TagKey<T>> tags);
}
