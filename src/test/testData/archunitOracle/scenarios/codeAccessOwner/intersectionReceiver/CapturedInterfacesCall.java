package com.example.access;

// Both bounds are interfaces. javac puts SubApi, which has the longer supertype path, first and records SubApi.
public class CapturedInterfacesCall {
    void use(ApiBox<? extends Port> box) {
        box.get().call();
    }
}
