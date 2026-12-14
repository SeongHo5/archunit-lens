package com.example.access;

public class ItemsBox<T> {
    public final T[] items;

    @SafeVarargs
    public ItemsBox(T... items) {
        this.items = items;
    }
}
