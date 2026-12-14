package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.SharedPort;

// javac keeps the written order of a cast: the erasure SharedPort does not have call(), so javac casts to Api.
public class IntersectionCastCall {
    void use(Object value) {
        ((SharedPort & InfraSubApi) value).call();
    }
}
