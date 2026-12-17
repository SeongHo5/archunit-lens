package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;

// The same variable calls sub(), which InfraSubApi declares, so javac records InfraSubApi.
public class RedundantVarSubCall {
    void use(Object value) {
        var both = (Api & InfraSubApi) value;
        both.sub();
    }
}
