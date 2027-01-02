package net.minecraft.world.item;

import net.minecraft.world.level.block.state.BlockState;

public class ItemStack {
    public static final ItemStack EMPTY = new ItemStack();

    public boolean isEmpty() {
        return false;
    }

    public Item getItem() {
        return null;
    }

    public boolean isCorrectToolForDrops(BlockState state) {
        return false;
    }

    public float getDestroySpeed(BlockState state) {
        return 1.0f;
    }

    public boolean isDamageableItem() {
        return false;
    }

    public int getMaxDamage() {
        return 0;
    }

    public int getDamageValue() {
        return 0;
    }
}
