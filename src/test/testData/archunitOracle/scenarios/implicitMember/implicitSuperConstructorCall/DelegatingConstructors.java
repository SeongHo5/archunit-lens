package com.example.access;

// The first constructor delegates with this(...) and calls no superclass constructor; the second calls super().
public class DelegatingConstructors extends Base {
    public DelegatingConstructors() {
        this(1);
    }

    public DelegatingConstructors(int value) {
    }
}
