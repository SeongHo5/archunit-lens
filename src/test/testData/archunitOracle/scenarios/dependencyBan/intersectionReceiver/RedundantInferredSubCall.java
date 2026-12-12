package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// The same receiver calls sub(), which InfraSubApi declares, so javac records InfraSubApi.
public class RedundantInferredSubCall {
    void use(Object value) {
        Factory.id((Api & InfraSubApi) value).sub();
    }
}
