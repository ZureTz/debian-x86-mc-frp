package net.minecraft.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;

public class MappedRegistry<T> implements DefaultedRegistry<T> {
    private final Map<Identifier, Holder.Reference<T>> byId = new LinkedHashMap<>();
    private final Map<TagKey<T>, HolderSet.Named<T>> tags = new LinkedHashMap<>();

    public Optional<Holder.Reference<T>> get(Identifier id) {
        return Optional.ofNullable(this.byId.get(id));
    }

    public Optional<HolderSet.Named<T>> get(TagKey<T> tag) {
        return Optional.ofNullable(this.tags.get(tag));
    }

    public Stream<Holder.Reference<T>> listElements() {
        return this.byId.values().stream();
    }

    public void putStubElement(Identifier id, Holder.Reference<T> ref) {
        this.byId.put(id, ref);
    }

    public void putStubTag(TagKey<T> key, List<Holder<T>> members) {
        this.tags.put(key, new HolderSet.Named<>(key, members));
    }
}
