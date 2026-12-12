package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// The intersection cast does not reach the array, whose element type is InfraSubApi alone, so javac records the clone()
// of InfraSubApi[].
public class ArrayCloneSubCall {
    Object use(Object value) {
        Api both = (Api & InfraSubApi) value;
        return Factory.arr((InfraSubApi) value).clone();
    }
}
