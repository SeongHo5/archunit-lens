package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// T is the written Api & InfraSubApi of the cast, so the lambda parameter erases to Api, which declares call().
public class LambdaArgumentCall {
    void use(Object value) {
        Factory.each((Api & InfraSubApi) value, p -> p.call());
    }
}
