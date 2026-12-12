package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;

import java.util.Optional;

// Optional.of infers T as the written Api & InfraSubApi, so get() erases to Api, which declares call().
public class RedundantOptionalCall {
    void use(Object value) {
        Optional.of((Api & InfraSubApi) value).get().call();
    }
}
