package com.example.domain;

import com.example.shared.MultiBox;
import com.example.shared.SharedPort;

// The declared bound is a subtype of the wildcard bound, so javac keeps the declared bound in its order.
public class ExtendsSupertypeCaptureCall {
    void use(MultiBox<? extends SharedPort> box) {
        box.get().call();
    }
}
