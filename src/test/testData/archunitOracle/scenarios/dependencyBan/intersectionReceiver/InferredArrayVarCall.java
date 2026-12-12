package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// The variable keeps the written type Api & InfraSubApi, which javac infers as T, so the element erasure is Api.
public class InferredArrayVarCall {
    void use(Object value) {
        var both = (Api & InfraSubApi) value;
        Factory.arr(both)[0].call();
    }
}
