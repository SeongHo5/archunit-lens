package com.example.shared;

public class ItemsBox<T> {
    public final T[] items;

    @SafeVarargs
    public ItemsBox(T... items) {
        this.items = items;
    }
}
