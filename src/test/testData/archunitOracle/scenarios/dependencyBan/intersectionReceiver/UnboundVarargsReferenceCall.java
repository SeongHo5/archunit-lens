package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// javac compiles the varargs reference into a lambda whose receiver is the parameter of type T, inferred from the cast
// alone as the written Api & InfraSubApi; it calls callAll(), which Api declares, on Api.
public class UnboundVarargsReferenceCall {
    void use(Object value) {
        Factory.each((Api & InfraSubApi) value, InfraSubApi::callAll);
    }
}
