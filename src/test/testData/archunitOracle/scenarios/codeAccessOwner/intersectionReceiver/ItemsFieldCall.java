package com.example.access;

// The diamond infers T as the written Api & SubApi, so an element of the T[] field erases to Api, which declares call().
public class ItemsFieldCall {
    void use(Object value) {
        var box = new ItemsBox<>((Api & SubApi) value);
        box.items[0].call();
    }
}
