package com.example.domain;

import com.example.shared.TriBox;

// Three declared bounds in their order: the erasure SharedPort does not have call(), so javac casts to Api.
public class ThreeBoundCaptureCall {
    void use(TriBox<?> box) {
        box.get().call();
    }
}
