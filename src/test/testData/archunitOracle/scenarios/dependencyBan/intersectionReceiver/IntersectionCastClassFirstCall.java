package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.SharedBase;

// The class SharedBase comes first and does not have call(), so javac casts to Api.
public class IntersectionCastClassFirstCall {
    void use(Object value) {
        ((SharedBase & InfraSubApi) value).call();
    }
}
