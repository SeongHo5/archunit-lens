package com.example.domain;

import com.example.shared.InfraFirstBox;

// The declared bound starts with InfraSubApi, which inherits call(), so javac records InfraSubApi.
public class InfraFirstCaptureCall {
    void use(InfraFirstBox<?> box) {
        box.get().call();
    }
}
