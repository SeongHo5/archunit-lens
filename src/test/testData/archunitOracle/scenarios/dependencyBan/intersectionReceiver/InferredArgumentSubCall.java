package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Factory;
import com.example.shared.SharedPort;

// The same receiver calls sub(), which InfraSubApi declares, so javac records InfraSubApi whatever the order.
public class InferredArgumentSubCall {
    void use(Object value) {
        Factory.id((SharedPort & InfraSubApi) value).sub();
    }
}
