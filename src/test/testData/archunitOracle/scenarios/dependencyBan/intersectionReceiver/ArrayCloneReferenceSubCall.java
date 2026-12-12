package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

import java.util.function.Supplier;

// The intersection cast does not reach the array, whose element type is InfraSubApi alone, so the lambda calls the clone()
// of InfraSubApi[].
public class ArrayCloneReferenceSubCall {
    Supplier<Object> use(Object value) {
        Api both = (Api & InfraSubApi) value;
        var all = Factory.arr((InfraSubApi) value);
        return all::clone;
    }
}
