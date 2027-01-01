package net.fabricmc.fabric.api.networking.v1;

import net.fabricmc.fabric.api.event.Event;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;

public final class ServerLoginConnectionEvents {
    public static final Event<Disconnect> DISCONNECT = null;

    @FunctionalInterface
    public interface Disconnect {
        void onLoginDisconnect(ServerLoginPacketListenerImpl handler, MinecraftServer server);
    }
}
