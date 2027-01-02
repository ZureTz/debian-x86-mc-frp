package net.minecraft.client.gui.screens;
import java.util.List;
import net.minecraft.client.gui.components.events.GuiEventListener;
public abstract class Screen {
    public int width;
    public int height;
    public List<? extends GuiEventListener> children() { throw new AssertionError("stub"); }
}
