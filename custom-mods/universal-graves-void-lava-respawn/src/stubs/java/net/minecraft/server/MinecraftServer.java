package net.minecraft.server;

import net.minecraft.server.level.ServerLevel;

public abstract class MinecraftServer {
    public ServerLevel overworld() {
        throw new AssertionError("stub");
    }
}
