package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.SharedPort;

// Written first, InfraSubApi is the erasure and inherits call(), so javac records InfraSubApi.
public class IntersectionCastInfraFirstCall {
    void use(Object value) {
        ((InfraSubApi & SharedPort) value).call();
    }
}
