package net.fabricmc.fabric.api.event;

import net.minecraft.resources.Identifier;

public abstract class Event<T> {
    public static final Identifier DEFAULT_PHASE = null;

    public abstract void register(T listener);

    public void register(Identifier phase, T listener) {
        throw new AssertionError("compile-time stub");
    }

    public void addPhaseOrdering(Identifier firstPhase, Identifier secondPhase) {
        throw new AssertionError("compile-time stub");
    }
}
