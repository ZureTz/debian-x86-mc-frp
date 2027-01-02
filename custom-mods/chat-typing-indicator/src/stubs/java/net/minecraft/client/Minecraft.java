package net.minecraft.client;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
public class Minecraft {
    public Font font;
    public LocalPlayer player;
    public Gui gui;
    public static Minecraft getInstance() { throw new AssertionError("stub"); }
    public ClientPacketListener getConnection() { throw new AssertionError("stub"); }
}
