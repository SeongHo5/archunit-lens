package com.example.domain;

import com.example.infrastructure.InfraApi;
import com.example.shared.SharedPort;

// The first conjunct InfraApi declares call(), so javac records InfraApi.
public class IntersectionCastDeclaringFirstCall {
    void use(Object value) {
        ((InfraApi & SharedPort) value).call();
    }
}
