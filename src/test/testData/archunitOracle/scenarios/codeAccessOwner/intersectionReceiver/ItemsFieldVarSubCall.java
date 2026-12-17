package com.example.access;

// The same receiver calls sub(), which only SubApi declares, so javac records SubApi.
public class ItemsFieldVarSubCall {
    void use(Object value) {
        var both = (Api & SubApi) value;
        var box = new ItemsBox<>(both);
        box.items[0].sub();
    }
}
