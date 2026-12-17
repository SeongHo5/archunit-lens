package com.example.domain;

import com.example.shared.MultiBox;

// The capture of ? keeps the declared bound SharedPort & InfraSubApi in its order, so javac casts to Api.
public class UnboundedCaptureCall {
    void use(MultiBox<?> box) {
        box.get().call();
    }
}
