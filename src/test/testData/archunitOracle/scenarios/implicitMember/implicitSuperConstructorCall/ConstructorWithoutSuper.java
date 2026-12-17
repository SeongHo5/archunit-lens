package com.example.access;

// The constructor does not start with this(...) or super(...), so javac inserts super().
public class ConstructorWithoutSuper extends Base {
    private final int value;

    public ConstructorWithoutSuper(int value) {
        this.value = value;
    }
}
