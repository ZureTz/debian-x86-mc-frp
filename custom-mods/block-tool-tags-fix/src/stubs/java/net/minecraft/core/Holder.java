package net.minecraft.core;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;

public interface Holder<T> {
    T value();

    class Reference<T> implements Holder<T> {
        private final ResourceKey<T> key;
        private final T value;
        private Set<TagKey<T>> tags = Set.of();

        public Reference(ResourceKey<T> key, T value) {
            this.key = key;
            this.value = value;
        }

        public ResourceKey<T> key() { return this.key; }
        @Override public T value() { return this.value; }
        public Stream<TagKey<T>> tags() { return this.tags.stream(); }
        public boolean is(TagKey<T> tag) { return this.tags.contains(tag); }

        void bindTags(Collection<TagKey<T>> tags) {
            this.tags = Set.copyOf(new LinkedHashSet<>(tags));
        }
    }
}
