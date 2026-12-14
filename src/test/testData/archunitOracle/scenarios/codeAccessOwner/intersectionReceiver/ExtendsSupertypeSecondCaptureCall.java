package com.example.access;

// The same with the wildcard bound second in the declared order: javac records SubApi, the first declared bound.
public class ExtendsSupertypeSecondCaptureCall {
    void use(SubApiFirstBox<? extends Port> box) {
        box.get().call();
    }
}
