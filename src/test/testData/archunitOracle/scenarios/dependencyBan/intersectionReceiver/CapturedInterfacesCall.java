package com.example.domain;

import com.example.shared.ApiBox;
import com.example.shared.SharedPort;

// Both bounds are interfaces. javac puts the one with the longer supertype path first, SharedApi, which inherits
// call() from InfraApi, so javac records SharedApi.
public class CapturedInterfacesCall {
    void use(ApiBox<? extends SharedPort> box) {
        box.get().call();
    }
}
