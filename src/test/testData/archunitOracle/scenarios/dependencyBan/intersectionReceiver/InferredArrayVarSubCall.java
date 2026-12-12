package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// The same receiver calls sub(), which InfraSubApi declares, so javac records InfraSubApi.
public class InferredArrayVarSubCall {
    void use(Object value) {
        var both = (Api & InfraSubApi) value;
        Factory.arr(both)[0].sub();
    }
}
