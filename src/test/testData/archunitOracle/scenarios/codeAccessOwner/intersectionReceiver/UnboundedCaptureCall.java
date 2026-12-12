package com.example.access;

// The capture of ? keeps the declared bound Port & SubApi in its order, so javac casts to Api.
public class UnboundedCaptureCall {
    void use(MultiBox<?> box) {
        box.get().call();
    }
}
