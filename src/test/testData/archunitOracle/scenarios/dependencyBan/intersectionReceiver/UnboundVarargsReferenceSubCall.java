package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// The same lambda calls subAll(), which InfraSubApi declares, so javac records InfraSubApi.
public class UnboundVarargsReferenceSubCall {
    void use(Object value) {
        Factory.each((Api & InfraSubApi) value, InfraSubApi::subAll);
    }
}
