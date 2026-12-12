package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// The same receiver calls sub(), which InfraSubApi declares, so javac records InfraSubApi.
public class InferredArraySubCall {
    void use(Object value) {
        Factory.arr((Api & InfraSubApi) value)[0].sub();
    }
}
