package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;

import java.util.function.Consumer;

// The same lambda calls subAll(), which InfraSubApi declares, so javac records InfraSubApi.
public class BoundVarargsReferenceSubCall {
    Consumer<String> use(Object value) {
        var both = (Api & InfraSubApi) value;
        return both::subAll;
    }
}
