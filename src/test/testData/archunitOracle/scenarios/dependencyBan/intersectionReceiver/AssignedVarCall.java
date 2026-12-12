package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;

// The assignment has the written type Api & InfraSubApi of the variable, so the erasure is Api, which declares call().
public class AssignedVarCall {
    void use(Object value) {
        var both = (Api & InfraSubApi) value;
        (both = both).call();
    }
}
