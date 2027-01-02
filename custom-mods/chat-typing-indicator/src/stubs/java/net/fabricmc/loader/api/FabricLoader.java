package net.fabricmc.loader.api;
public interface FabricLoader {
    static FabricLoader getInstance() { throw new AssertionError("stub"); }
    boolean isModLoaded(String id);
}
