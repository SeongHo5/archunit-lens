package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// The same parameter calls sub(), which InfraSubApi declares, so javac records InfraSubApi.
public class ReturnLambdaSubCall {
    void use(Object value) {
        Factory.later((Api & InfraSubApi) value, () -> {
            return p -> p.sub();
        });
    }
}
