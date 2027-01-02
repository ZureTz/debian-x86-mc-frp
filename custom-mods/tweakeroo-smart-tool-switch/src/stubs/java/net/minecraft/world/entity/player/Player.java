package net.minecraft.world.entity.player;

import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;

public class Player {
    public AbstractContainerMenu containerMenu;
    public InventoryMenu inventoryMenu;

    public Inventory getInventory() {
        return null;
    }

    public Abilities getAbilities() {
        return null;
    }

    public boolean isSpectator() {
        return false;
    }
}
