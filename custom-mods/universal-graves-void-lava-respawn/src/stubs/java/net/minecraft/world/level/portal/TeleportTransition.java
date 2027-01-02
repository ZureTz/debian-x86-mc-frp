package net.minecraft.world.level.portal;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

public final class TeleportTransition {
    public interface PostTeleportTransition {}

    public static final PostTeleportTransition DO_NOTHING = null;

    public ServerLevel newLevel() {
        throw new AssertionError("stub");
    }

    public Vec3 position() {
        throw new AssertionError("stub");
    }
}
