package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.SharedPort;

import java.util.Optional;

// Optional.of infers T from the argument in its written order, so get() erases to SharedPort and javac casts to Api.
public class InferredOptionalCall {
    void use(Object value) {
        Optional.of((SharedPort & InfraSubApi) value).get().call();
    }
}
