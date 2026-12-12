package com.example.access;

// The same receiver calls sub(), which only SubApi declares, so javac records SubApi.
public class ItemsFieldSubCall {
    void use(Object value) {
        var box = new ItemsBox<>((Api & SubApi) value);
        box.items[0].sub();
    }
}
