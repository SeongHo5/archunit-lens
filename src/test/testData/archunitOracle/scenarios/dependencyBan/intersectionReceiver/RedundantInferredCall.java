package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// javac infers T as the written Api & InfraSubApi, so the erasure is Api, which declares call().
public class RedundantInferredCall {
    void use(Object value) {
        Factory.id((Api & InfraSubApi) value).call();
    }
}
