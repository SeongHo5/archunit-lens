package com.example.access;

// Three declared bounds in their order: the erasure Port does not have call(), so javac casts to Api.
public class ThreeBoundCaptureCall {
    void use(TriBox<?> box) {
        box.get().call();
    }
}
