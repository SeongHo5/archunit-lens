package com.example.access;

// The diamond infers T as the written type Api & SubApi of the variable, so an element of the T[] field erases to Api.
public class ItemsFieldVarCall {
    void use(Object value) {
        var both = (Api & SubApi) value;
        var box = new ItemsBox<>(both);
        box.items[0].call();
    }
}
