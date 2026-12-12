package com.example.access;

// The declared bound is a subtype of the wildcard bound, so javac keeps the declared bound in its order.
public class ExtendsSupertypeCaptureCall {
    void use(MultiBox<? extends Port> box) {
        box.get().call();
    }
}
