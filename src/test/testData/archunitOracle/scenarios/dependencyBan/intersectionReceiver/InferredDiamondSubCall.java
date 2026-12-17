package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.SharedPort;
import com.example.shared.ValueBox;

// The same receiver calls sub(), which InfraSubApi declares, so javac records InfraSubApi.
public class InferredDiamondSubCall {
    void use(Object value) {
        new ValueBox<>((SharedPort & InfraSubApi) value).get().sub();
    }
}
