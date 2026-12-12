package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;

// The variable takes the written type Api & InfraSubApi of the cast, so the erasure is Api, which declares call().
public class RedundantVarCall {
    void use(Object value) {
        var both = (Api & InfraSubApi) value;
        both.call();
    }
}
