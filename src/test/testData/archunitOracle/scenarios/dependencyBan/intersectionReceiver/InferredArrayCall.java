package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// javac infers T as the written Api & InfraSubApi, so the element erasure is Api, which declares call().
public class InferredArrayCall {
    void use(Object value) {
        Factory.arr((Api & InfraSubApi) value)[0].call();
    }
}
