package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// The returned lambda takes T, the written Api & InfraSubApi of the cast, so its parameter erases to Api, which declares call().
public class ReturnLambdaCall {
    void use(Object value) {
        Factory.later((Api & InfraSubApi) value, () -> {
            return p -> p.call();
        });
    }
}
