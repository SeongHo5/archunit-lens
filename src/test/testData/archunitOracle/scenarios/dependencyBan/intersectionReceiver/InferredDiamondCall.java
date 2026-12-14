package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.SharedPort;
import com.example.shared.ValueBox;

// The diamond infers T from the constructor argument in its written order, so javac casts the result of get() to Api.
public class InferredDiamondCall {
    void use(Object value) {
        new ValueBox<>((SharedPort & InfraSubApi) value).get().call();
    }
}
