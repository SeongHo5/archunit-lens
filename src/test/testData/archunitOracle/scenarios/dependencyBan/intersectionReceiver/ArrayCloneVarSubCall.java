package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// The intersection cast does not reach the variable, whose element type is InfraSubApi alone, so javac records the clone()
// of InfraSubApi[].
public class ArrayCloneVarSubCall {
    Object use(Object value) {
        Api both = (Api & InfraSubApi) value;
        var all = Factory.arr((InfraSubApi) value);
        return all.clone();
    }
}
