package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// The intersection cast does not reach the receiver, whose type T is InfraSubApi alone, and the lambda calls subAll(),
// which InfraSubApi declares, so javac records InfraSubApi.
public class UnboundVarargsReferenceCastSubCall {
    void use(Object value) {
        Api both = (Api & InfraSubApi) value;
        Factory.each((InfraSubApi) value, InfraSubApi::subAll);
    }
}
