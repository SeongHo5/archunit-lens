package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Factory;
import com.example.shared.SharedPort;

// javac infers T from the argument and keeps its written order: the erasure SharedPort does not have call(), so javac
// casts to Api.
public class InferredArgumentCall {
    void use(Object value) {
        Factory.id((SharedPort & InfraSubApi) value).call();
    }
}
