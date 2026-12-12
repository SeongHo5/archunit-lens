package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// T is the written Api & InfraSubApi of the variable, so the parameter of the returned lambda erases to Api, which declares call().
public class ReturnLambdaVarCall {
    void use(Object value) {
        var both = (Api & InfraSubApi) value;
        Factory.later(both, () -> {
            return p -> p.call();
        });
    }
}
