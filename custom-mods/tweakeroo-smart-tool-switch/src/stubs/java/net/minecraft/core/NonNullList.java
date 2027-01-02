package net.minecraft.core;

import java.util.AbstractList;

public class NonNullList<E> extends AbstractList<E> {
    @Override
    public E get(int index) {
        return null;
    }

    @Override
    public int size() {
        return 0;
    }
}
