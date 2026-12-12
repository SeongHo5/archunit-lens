package com.example.access;

// The declared bound starts with SubApi, which inherits call(), so javac records SubApi.
public class SubApiFirstCaptureCall {
    void use(SubApiFirstBox<?> box) {
        box.get().call();
    }
}
