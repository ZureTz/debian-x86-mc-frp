package net.minecraft.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;

public class Minecraft {
    public LocalPlayer player;
    public ClientLevel level;
    public MultiPlayerGameMode gameMode;

    public static Minecraft getInstance() {
        return null;
    }

    public ClientPacketListener getConnection() {
        return null;
    }
}
