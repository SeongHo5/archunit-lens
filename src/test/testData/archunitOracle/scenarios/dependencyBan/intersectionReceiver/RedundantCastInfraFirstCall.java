package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;

// Written first, InfraSubApi is the erasure, so javac records InfraSubApi.
public class RedundantCastInfraFirstCall {
    void use(Object value) {
        ((InfraSubApi & Api) value).call();
    }
}
