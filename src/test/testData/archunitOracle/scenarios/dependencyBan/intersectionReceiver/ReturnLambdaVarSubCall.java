package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// The same parameter calls sub(), which InfraSubApi declares, so javac records InfraSubApi.
public class ReturnLambdaVarSubCall {
    void use(Object value) {
        var both = (Api & InfraSubApi) value;
        Factory.later(both, () -> {
            return p -> p.sub();
        });
    }
}
