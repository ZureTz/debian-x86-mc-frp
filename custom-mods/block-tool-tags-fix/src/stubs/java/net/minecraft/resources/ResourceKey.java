package net.minecraft.resources;

public class ResourceKey<T> {
    private final Identifier identifier;

    public ResourceKey(Identifier identifier) {
        this.identifier = identifier;
    }

    public Identifier identifier() {
        return this.identifier;
    }
}
