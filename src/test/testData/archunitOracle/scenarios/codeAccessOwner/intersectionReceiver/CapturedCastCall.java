package com.example.access;

// The first bound RootBase does not have call(), so javac casts the receiver to Api and records Api.
public class CapturedCastCall {
    void use(Box<? extends SubApi> box) {
        box.get().call();
    }
}
