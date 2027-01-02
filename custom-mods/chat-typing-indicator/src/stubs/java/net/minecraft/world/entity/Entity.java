package net.minecraft.world.entity;
import java.util.UUID;
import net.minecraft.world.level.Level;
public abstract class Entity {
    public UUID getUUID() { throw new AssertionError("stub"); }
    public Level level() { throw new AssertionError("stub"); }
}
