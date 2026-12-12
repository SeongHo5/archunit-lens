package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.ValueBox;

// The diamond infers T as the written Api & InfraSubApi, so get() erases to Api, which declares call().
public class RedundantDiamondCall {
    void use(Object value) {
        new ValueBox<>((Api & InfraSubApi) value).get().call();
    }
}
