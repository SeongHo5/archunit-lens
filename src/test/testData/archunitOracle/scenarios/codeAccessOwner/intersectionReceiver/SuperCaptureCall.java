package com.example.access;

// The capture of ? super keeps the declared bound in its order too.
public class SuperCaptureCall {
    void use(MultiBox<? super Both> box) {
        box.get().call();
    }
}
