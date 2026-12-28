package net.fabricmc.loader.api;

import java.nio.file.Path;

public interface FabricLoader {
    static FabricLoader getInstance() {
        throw new AssertionError("compile-time stub");
    }

    Path getConfigDir();
}
