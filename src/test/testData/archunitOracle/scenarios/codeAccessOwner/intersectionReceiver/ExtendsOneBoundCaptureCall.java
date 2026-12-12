package com.example.access;

// The declared bound SubApi is a subtype of the wildcard bound Api, so it is the bound, and javac records SubApi.
public class ExtendsOneBoundCaptureCall {
    void use(ApiBox<? extends Api> box) {
        box.get().call();
    }
}
