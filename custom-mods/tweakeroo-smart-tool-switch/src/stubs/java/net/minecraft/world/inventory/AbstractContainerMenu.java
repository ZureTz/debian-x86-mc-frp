package net.minecraft.world.inventory;

import net.minecraft.core.NonNullList;

public abstract class AbstractContainerMenu {
    public NonNullList<Slot> slots;

    public Slot getSlot(int index) {
        return null;
    }
}
