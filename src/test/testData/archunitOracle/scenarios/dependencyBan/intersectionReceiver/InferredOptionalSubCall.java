package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.SharedPort;

import java.util.Optional;

// The same receiver calls sub(), which InfraSubApi declares, so javac records InfraSubApi.
public class InferredOptionalSubCall {
    void use(Object value) {
        Optional.of((SharedPort & InfraSubApi) value).get().sub();
    }
}
