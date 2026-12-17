package com.example.access;

// The wildcard bound Both is a subtype of the declared bound, so it is the bound, and javac records Both.
public class ExtendsSubtypeCaptureCall {
    void use(MultiBox<? extends Both> box) {
        box.get().call();
    }
}
