package net.fabricmc.loader.api;

public interface FabricLoader {
    static FabricLoader getInstance() {
        return modId -> false;
    }

    boolean isModLoaded(String modId);
}
